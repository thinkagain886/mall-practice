package com.mall.test.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionState;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 事务消息本地事务监听器
 *
 * <p>完整流程说明（配合 TxRecordStore 可视化每一步）：
 *
 * <pre>
 * ┌─────────────────────────────────────────────────────────────────────────┐
 * │  Producer                   Broker                    Consumer          │
 * │     │                          │                          │             │
 * │     │── ① 发半消息（Half）────▶│                          │             │
 * │     │                          │  （Half 状态：消费者看不到）           │
 * │     │◀─ ② 半消息 ACK ──────────│                          │             │
 * │     │                          │                          │             │
 * │     │── ③ executeLocalTransaction（本地事务）              │             │
 * │     │     ├─ COMMIT  ─────────▶│── ⑤ 投递消息 ──────────▶│             │
 * │     │     ├─ ROLLBACK ─────────│── 丢弃                   │             │
 * │     │     └─ UNKNOWN ─────────▶│── 等待回查               │             │
 * │     │                          │                          │             │
 * │     │       （UNKNOWN / 宕机）  │                          │             │
 * │     │◀──── ④ Broker 主动回查 ──│                          │             │
 * │     │── checkLocalTransaction ▶│                          │             │
 * │     │     ├─ COMMIT  ─────────▶│── ⑤ 投递消息 ──────────▶│             │
 * │     │     └─ ROLLBACK ─────────│── 丢弃                   │             │
 * └─────────────────────────────────────────────────────────────────────────┘
 * </pre>
 *
 * <p>@RocketMQTransactionListener 绑定到 producerGroup=mall-test-producer，
 * 一个 producerGroup 只能有一个 Listener。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQTransactionListener
public class MqLabTransactionListener implements RocketMQLocalTransactionListener {

    private final TxRecordStore txStore;

    /**
     * 半消息 ACK 后，Broker 回调此方法执行本地事务。
     *
     * <p>这是事务的核心步骤：
     * <ul>
     *   <li>此时 Broker 已收到半消息，但消费者还看不到</li>
     *   <li>在这里执行真正的业务操作（扣库存、写订单、记账…）</li>
     *   <li>根据结果返回 COMMIT / ROLLBACK / UNKNOWN</li>
     * </ul>
     *
     * <p>生产上的做法：
     * <pre>
     *   try {
     *       orderService.createOrder(bizId);   // 写 DB
     *       txRecordRepo.commit(txId);          // 更新事务记录表
     *       return COMMIT;
     *   } catch (Exception e) {
     *       txRecordRepo.rollback(txId);
     *       return ROLLBACK;
     *   }
     * </pre>
     */
    @Override
    //生产根据业务加事务注解
//    @Transactional
    public RocketMQLocalTransactionState executeLocalTransaction(Message msg, Object arg) {
        String txId   = String.valueOf(msg.getHeaders().getOrDefault("tx-id",   "unknown"));
        String action = String.valueOf(msg.getHeaders().getOrDefault("tx-action","COMMIT"));

        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        log.info("[事务消息] ② 半消息 ACK，开始执行本地事务");
        log.info("[事务消息]    txId={}  action={}", txId, action);

        // 更新事务记录表（模拟写 DB）
        TxRecordStore.TxRecord record = txStore.get(txId);
        if (record != null) {
            record.addLog("② Broker 已确认半消息，executeLocalTransaction 被调用");
        }

        // 模拟本地事务执行（实际是：扣库存、写订单等）
        return switch (action.toUpperCase()) {

            case "COMMIT" -> {
                // 模拟本地事务成功（扣库存成功、写订单成功）
                log.info("[事务消息] ③ 本地事务执行成功 → COMMIT");
                log.info("[事务消息]    Broker 将把半消息变为正式消息，投递给消费者");
                txStore.commit(txId);
                yield RocketMQLocalTransactionState.COMMIT;
            }

            case "ROLLBACK" -> {
                // 模拟本地事务失败（库存不足、余额不够等）
                log.warn("[事务消息] ③ 本地事务执行失败 → ROLLBACK");
                log.warn("[事务消息]    Broker 将丢弃半消息，消费者永远不会收到此消息");
                txStore.rollback(txId);
                yield RocketMQLocalTransactionState.ROLLBACK;
            }

            case "UNKNOWN" -> {
                // 模拟本地事务结果未知（DB 超时、网络抖动等）
                log.warn("[事务消息] ③ 本地事务结果未知 → UNKNOWN");
                log.warn("[事务消息]    Broker 将在 60s 后发起回查（checkLocalTransaction）");
                txStore.unknown(txId);
                yield RocketMQLocalTransactionState.UNKNOWN;
            }

            default -> {
                log.error("[事务消息] ③ 未知 action={}，默认 ROLLBACK", action);
                txStore.rollback(txId);
                yield RocketMQLocalTransactionState.ROLLBACK;
            }
        };
    }

    /**
     * Broker 主动回查本地事务状态。
     *
     * <p>触发场景：
     * <ul>
     *   <li>executeLocalTransaction 返回了 UNKNOWN</li>
     *   <li>Producer 发完半消息后宕机，Broker 没收到 COMMIT/ROLLBACK</li>
     * </ul>
     *
     * <p>回查间隔：默认 60s，最多回查 15 次，超过仍 UNKNOWN 则 ROLLBACK。
     *
     * <p>生产上的做法：
     * <pre>
     *   // 查本地 DB 的事务记录表，判断该 txId 的业务是否已成功
     *   TxRecord record = txRecordRepo.findById(txId);
     *   if (record == null)                      return ROLLBACK; // 记录不存在，回滚
     *   if (record.status == COMMITTED)          return COMMIT;
     *   if (record.status == ROLLED_BACK)        return ROLLBACK;
     *   return UNKNOWN; // 仍在处理中，继续等
     * </pre>
     */
    @Override
    public RocketMQLocalTransactionState checkLocalTransaction(Message msg) {
        String txId = String.valueOf(msg.getHeaders().getOrDefault("tx-id", "unknown"));

        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        log.info("[事务回查] ④ Broker 主动回查本地事务");
        log.info("[事务回查]    txId={}", txId);

        // 查事务记录表（模拟查 DB）
        TxRecordStore.TxStatus status = txStore.onCheck(txId);

        return switch (status) {
            case COMMITTED   -> {
                log.info("[事务回查]    查到结果：已提交 → COMMIT ✅");
                yield RocketMQLocalTransactionState.COMMIT;
            }
            case ROLLED_BACK -> {
                log.warn("[事务回查]    查到结果：已回滚 → ROLLBACK ❌");
                yield RocketMQLocalTransactionState.ROLLBACK;
            }
            default          -> {
                log.warn("[事务回查]    仍未知 → UNKNOWN，Broker 下次继续回查 ⏳");
                yield RocketMQLocalTransactionState.UNKNOWN;
            }
        };
    }
}
