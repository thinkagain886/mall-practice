package com.mall.test.mq;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 模拟事务记录表（内存版）
 *
 * <p>生产环境中这张表存在 DB 里，Broker 回查时通过它判断本地事务是否已提交。
 *
 * <pre>
 * 表结构（对应字段）：
 *   txId       — 事务 ID（全局唯一）
 *   bizType    — 业务类型（如 ORDER_CREATE / DEDUCT_STOCK）
 *   bizId      — 业务主键（如 orderId）
 *   status     — INIT / COMMITTED / ROLLED_BACK
 *   action     — 用户指定的结果（COMMIT / ROLLBACK / UNKNOWN）
 *   createTime — 创建时间
 *   updateTime — 最后更新时间
 *   checkCount — 被 Broker 回查的次数
 *   logs       — 事务流转日志（观测用）
 * </pre>
 */
@Slf4j
@Component
public class TxRecordStore {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    public enum TxStatus { INIT, COMMITTED, ROLLED_BACK }

    /** 事务记录 */
    public static class TxRecord {
        public String txId;
        public String bizType;
        public String bizId;
        public TxStatus status;
        /** 用户期望的最终结果：COMMIT / ROLLBACK / UNKNOWN */
        public String action;
        public String createTime;
        public String updateTime;
        public int checkCount;
        public List<String> logs = new ArrayList<>();

        public void addLog(String msg) {
            logs.add(LocalDateTime.now().format(FMT) + "  " + msg);
        }
    }

    private final Map<String, TxRecord> store = new ConcurrentHashMap<>();

    /**
     * 发送半消息时写入记录，状态 = INIT
     *
     * <p>此时本地事务尚未执行，消息在 Broker 侧处于 Half 状态，消费者看不到。
     */
    public TxRecord create(String txId, String bizType, String bizId, String action) {
        TxRecord r = new TxRecord();
        r.txId       = txId;
        r.bizType    = bizType;
        r.bizId      = bizId;
        r.status     = TxStatus.INIT;
        r.action     = action;
        r.createTime = LocalDateTime.now().format(FMT);
        r.updateTime = r.createTime;
        r.addLog("① 半消息已发出（Half Message），Broker 暂不投递给消费者");
        r.addLog("   action=" + action + "，等待 executeLocalTransaction 执行");
        store.put(txId, r);
        log.info("[TxRecord] 创建事务记录 txId={} bizType={} bizId={} action={}", txId, bizType, bizId, action);
        return r;
    }

    /** 本地事务执行成功 → COMMITTED */
    public void commit(String txId) {
        update(txId, TxStatus.COMMITTED,
                "③ 本地事务执行成功 → COMMIT → Broker 将投递消息给消费者 ✅");
    }

    /** 本地事务执行失败 → ROLLED_BACK */
    public void rollback(String txId) {
        update(txId, TxStatus.ROLLED_BACK,
                "③ 本地事务执行失败 → ROLLBACK → Broker 丢弃半消息 ❌");
    }

    /** 记录 UNKNOWN 状态（本地事务结果未知，等 Broker 回查） */
    public void unknown(String txId) {
        TxRecord r = store.get(txId);
        if (r == null) return;
        r.updateTime = LocalDateTime.now().format(FMT);
        r.addLog("③ 本地事务结果未知（UNKNOWN）→ 等待 Broker 回查 ⏳");
        log.warn("[TxRecord] UNKNOWN txId={}", txId);
    }

    /** Broker 回查时调用，checkCount++ */
    public TxStatus onCheck(String txId) {
        TxRecord r = store.get(txId);
        if (r == null) {
            log.warn("[TxRecord] 回查找不到记录 txId={}", txId);
            return TxStatus.ROLLED_BACK; // 找不到记录，默认回滚
        }
        r.checkCount++;
        r.updateTime = LocalDateTime.now().format(FMT);
        r.addLog("④ Broker 回查（第 " + r.checkCount + " 次）→ 当前状态=" + r.status + " action=" + r.action);
        log.info("[TxRecord] 回查 txId={} checkCount={} status={} action={}", txId, r.checkCount, r.status, r.action);

        // 根据 action 决定回查结果
        // 生产上：查 DB SELECT status FROM tx_record WHERE tx_id=?
        if ("COMMIT".equalsIgnoreCase(r.action)) {
            commit(txId);
            r.addLog("   回查结果：本地事务已提交 → COMMIT ✅");
            return TxStatus.COMMITTED;
        } else if ("ROLLBACK".equalsIgnoreCase(r.action)) {
            rollback(txId);
            r.addLog("   回查结果：本地事务已回滚 → ROLLBACK ❌");
            return TxStatus.ROLLED_BACK;
        } else {
            // UNKNOWN：继续等，Broker 会再次回查（最多 15 次）
            r.addLog("   回查结果：仍未知，下次再查 ⏳（最多回查 15 次）");
            return TxStatus.INIT; // 返回 INIT 让 Broker 继续等
        }
    }

    /** 手动修改 action（用于模拟"UNKNOWN 后补救"的场景） */
    public boolean changeAction(String txId, String newAction) {
        TxRecord r = store.get(txId);
        if (r == null) return false;
        String old = r.action;
        r.action = newAction;
        r.updateTime = LocalDateTime.now().format(FMT);
        r.addLog("⚙️  手动修改 action: " + old + " → " + newAction + "（模拟业务补救）");
        log.info("[TxRecord] 手动修改 txId={} action: {} → {}", txId, old, newAction);
        return true;
    }

    public TxRecord get(String txId) { return store.get(txId); }

    public Map<String, TxRecord> getAll() { return store; }

    public void clear() { store.clear(); }

    private void update(String txId, TxStatus status, String logMsg) {
        TxRecord r = store.get(txId);
        if (r == null) return;
        r.status     = status;
        r.updateTime = LocalDateTime.now().format(FMT);
        r.addLog(logMsg);
        log.info("[TxRecord] 更新 txId={} status={}", txId, status);
    }
}
