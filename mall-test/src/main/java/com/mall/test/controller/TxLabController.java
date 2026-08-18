package com.mall.test.controller;

import com.mall.common.result.Result;
import com.mall.test.mq.MqLabConsumers;
import com.mall.test.mq.MqLabProducer;
import com.mall.test.mq.TxRecordStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendResult;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 事务消息练习 Controller
 *
 * <p>完整模拟事务消息的每一步，通过 HTTP 接口触发并查询状态：
 * <ol>
 *   <li>发半消息 → 自动触发 executeLocalTransaction</li>
 *   <li>查询事务记录表，看 status / logs 了解每步流程</li>
 *   <li>UNKNOWN 场景：发完后手动修改 action，等 Broker 回查时看到结果变化</li>
 * </ol>
 */
@Tag(name = "事务消息练习", description = "半消息 / 本地事务 / 提交回滚 / 回查 全流程模拟")
@Slf4j
@RestController
@RequestMapping("/test/mq/tx")
@RequiredArgsConstructor
public class TxLabController {

    private final MqLabProducer producer;
    private final TxRecordStore txStore;

    // ============================================================
    // 发送事务消息
    // ============================================================

    @Operation(
        summary = "发送事务消息",
        description = """
            完整流程：
            1. 自动生成 txId，写入事务记录表（状态=INIT）
            2. 发送半消息到 Broker（消费者看不到）
            3. Broker ACK 后调用 executeLocalTransaction
            4. 根据 action 决定 COMMIT / ROLLBACK / UNKNOWN
            
            action 说明：
            - COMMIT   → 本地事务成功，消费者收到消息
            - ROLLBACK → 本地事务失败，消息被丢弃
            - UNKNOWN  → 模拟事务结果未知，等 Broker 回查（约60s）
            
            发送后调用 GET /test/mq/tx/record/{txId} 查看流程日志
            """
    )
    @PostMapping("/send")
    public Result<Map<String, Object>> send(
            @RequestParam(defaultValue = "COMMIT")       String action,
            @RequestParam(defaultValue = "ORDER_CREATE") String bizType,
            @RequestParam(required = false)              String bizId,
            @RequestParam(defaultValue = "扣库存+写订单") String payload) {

        if (bizId == null || bizId.isBlank()) {
            bizId = "BIZ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        }
        String txId = "TX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        // ① 先在本地事务记录表写入记录（状态=INIT）
        // 生产上这一步写 DB，之后 checkLocalTransaction 查的就是这条记录
        TxRecordStore.TxRecord record = txStore.create(txId, bizType, bizId, action);

        // ② 发半消息（发完后 Broker 回调 executeLocalTransaction）
        SendResult result = producer.sendTransaction(txId, payload, action);

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("txId",        txId);
        r.put("bizType",     bizType);
        r.put("bizId",       bizId);
        r.put("action",      action);
        r.put("halfMsgId",   result.getMsgId());
        r.put("sendStatus",  result.getSendStatus());
        r.put("nextStep",    "GET /test/mq/tx/record/" + txId + " 查看流程日志");
        r.put("tip", switch (action.toUpperCase()) {
            case "COMMIT"   -> "本地事务成功 → 消费者将收到消息，查看控制台日志 [事务消费]";
            case "ROLLBACK" -> "本地事务失败 → 消息被丢弃，消费者不会收到";
            case "UNKNOWN"  -> "事务结果未知 → Broker 约60s后回查，期间可调用 /change-action 修改结果模拟补救";
            default         -> "";
        });
        return Result.ok(r);
    }

    // ============================================================
    // 查询事务记录（可视化流程日志）
    // ============================================================

    @Operation(
        summary = "查询单条事务记录",
        description = "查看事务的完整流程日志：INIT → executeLocalTransaction → COMMIT/ROLLBACK/回查"
    )
    @GetMapping("/record/{txId}")
    public Result<Map<String, Object>> getRecord(@PathVariable String txId) {
        TxRecordStore.TxRecord r = txStore.get(txId);
        if (r == null) {
            return Result.fail(404, "事务记录不存在: " + txId);
        }
        return Result.ok(toMap(r));
    }

    @Operation(summary = "查询所有事务记录")
    @GetMapping("/records")
    public Result<Object> getAllRecords() {
        var all = txStore.getAll().values().stream()
                .map(this::toMap)
                .collect(Collectors.toList());
        return Result.ok(all);
    }

    // ============================================================
    // 手动修改 action（模拟业务补救场景）
    //
    // 场景：发送时 action=UNKNOWN（模拟 DB 超时），
    //       业务修复后调用此接口把 action 改为 COMMIT，
    //       下次 Broker 回查时 checkLocalTransaction 会返回 COMMIT
    // ============================================================

    @Operation(
        summary = "手动修改事务 action（模拟业务补救）",
        description = """
            典型场景：
            1. 先发送 action=UNKNOWN 的事务消息
            2. 等 Broker 开始回查（约60s），查 /record/{txId} 看到 checkCount 增加
            3. 调用此接口把 action 改为 COMMIT
            4. 下次 Broker 回查时，checkLocalTransaction 返回 COMMIT，消息被投递
            
            这模拟了生产上「业务处理超时，之后补写 DB 记录」的补救流程
            """
    )
    @PostMapping("/change-action")
    public Result<Map<String, Object>> changeAction(
            @RequestParam String txId,
            @RequestParam String newAction) {

        boolean ok = txStore.changeAction(txId, newAction);
        if (!ok) {
            return Result.fail(404, "事务记录不存在: " + txId);
        }
        TxRecordStore.TxRecord r = txStore.get(txId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("txId",      txId);
        result.put("newAction", newAction);
        result.put("status",    r.status);
        result.put("tip",       "action 已修改，等 Broker 下次回查时生效。查看 GET /test/mq/tx/record/" + txId);
        return Result.ok(result);
    }

    // ============================================================
    // 演示场景（一键触发三种结果）
    // ============================================================

    @Operation(
        summary = "一键演示三种事务结果",
        description = "同时发 COMMIT / ROLLBACK / UNKNOWN 三条事务消息，对比消费者的消费情况"
    )
    @PostMapping("/demo/all")
    public Result<Object> demoAll() {
        var results = new java.util.ArrayList<Map<String, Object>>();

        for (String action : new String[]{"COMMIT", "ROLLBACK", "UNKNOWN"}) {
            String txId = "DEMO-" + action.charAt(0) + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
            String bizId = "BIZ-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

            txStore.create(txId, "DEMO", bizId, action);
            SendResult sr = producer.sendTransaction(txId, "演示-" + action, action);

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("txId",      txId);
            r.put("action",    action);
            r.put("halfMsgId", sr.getMsgId());
            r.put("recordUrl", "/test/mq/tx/record/" + txId);
            results.add(r);
        }

        return Result.ok(Map.of(
            "transactions", results,
            "tip",          "查看控制台日志观察三种结果差异：COMMIT的消息消费者会收到，ROLLBACK的不会"
        ));
    }

    @Operation(summary = "清空所有事务记录")
    @DeleteMapping("/records")
    public Result<String> clearRecords() {
        txStore.clear();
        return Result.ok("已清空");
    }

    // ============================================================
    // 事务消息消费者（也放在这里，方便对照）
    // ============================================================

    @Operation(
        summary = "查看事务消费者信息",
        description = "事务消费者在 MqLabConsumers.TxConsumer 里，订阅 mq-lab-tx-topic"
    )
    @GetMapping("/consumer-info")
    public Result<Map<String, Object>> consumerInfo() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("topic",         "mq-lab-tx-topic");
        r.put("consumerGroup", "mq-lab-tx-group");
        r.put("说明",          "只有 COMMIT 的消息才能到达消费者，ROLLBACK 的消费者永远收不到");
        r.put("消费者类",      MqLabConsumers.TxConsumer.class.getName());
        return Result.ok(r);
    }

    // ============================================================
    private Map<String, Object> toMap(TxRecordStore.TxRecord r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("txId",       r.txId);
        m.put("bizType",    r.bizType);
        m.put("bizId",      r.bizId);
        m.put("status",     r.status);
        m.put("action",     r.action);
        m.put("checkCount", r.checkCount);
        m.put("createTime", r.createTime);
        m.put("updateTime", r.updateTime);
        m.put("flowLogs",   r.logs);   // 流程日志，最直观
        return m;
    }
}
