package com.mall.test.controller;

import com.mall.common.result.Result;
import com.mall.test.mq.MqLabProducer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.client.producer.SendResult;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * RocketMQ 练习 Controller
 *
 * <p>所有接口都通过 HTTP 触发，方便在练习台直接测试。
 * <p>配合 RocketMQ Dashboard（http://localhost:8180）观察消息轨迹。
 */
@Tag(name = "MQ练习", description = "RocketMQ 各种消息类型发送练习")
@RestController
@RequestMapping("/test/mq/lab")
@RequiredArgsConstructor
public class MqLabController {

    private final MqLabProducer producer;

    // ==================== 普通消息 ====================

    @Operation(summary = "【普通】同步发送（NOTIFY Tag）",
            description = "同步等待 Broker ACK，返回 msgId。可靠，适合重要消息。")
    @PostMapping("/normal/sync")
    public Result<Map<String, Object>> normalSync(
            @RequestParam(defaultValue = "NOTIFY") String tag,
            @RequestParam(defaultValue = "Hello RocketMQ") String content) {
        SendResult result = producer.sendSync(tag, content);
        return Result.ok(buildSendResult(result));
    }

    @Operation(summary = "【普通】异步发送（回调通知结果）",
            description = "立即返回，发送结果通过回调输出到日志。看控制台日志确认结果。")
    @PostMapping("/normal/async")
    public Result<String> normalAsync(
            @RequestParam(defaultValue = "NOTIFY") String tag,
            @RequestParam(defaultValue = "Async Hello") String content) {
        producer.sendAsync(tag, content);
        return Result.ok("异步发送已提交，结果见控制台日志");
    }

    @Operation(summary = "【普通】单向发送（Fire and Forget）",
            description = "不等 ACK，最快。适合日志埋点。无返回值。")
    @PostMapping("/normal/oneway")
    public Result<String> normalOneWay(
            @RequestParam(defaultValue = "OneWay Hello") String content) {
        producer.sendOneWay(content);
        return Result.ok("单向发送已发出（不保证到达）");
    }

    // ==================== 顺序消息 ====================

    @Operation(summary = "【顺序】发送订单流转（下单→支付→发货）",
            description = "同一 orderId 的消息路由到同一队列，消费者按发送顺序处理。\n" +
                    "连续调用3次（step=1,2,3），观察消费日志顺序是否严格有序。")
    @PostMapping("/orderly/send")
    public Result<Map<String, Object>> orderlySend(
            @RequestParam(defaultValue = "ORDER-001") String orderId,
            @RequestParam int step,
            @RequestParam(defaultValue = "") String stepName) {
        if (stepName.isBlank()) {
            stepName = switch (step) {
                case 1 -> "下单";
                case 2 -> "支付";
                case 3 -> "发货";
                default -> "步骤" + step;
            };
        }
        SendResult result = producer.sendOrderly(orderId, step, stepName);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("orderId", orderId);
        r.put("step", step);
        r.put("stepName", stepName);
        r.put("queueId", result.getMessageQueue().getQueueId());
        r.put("tip", "相同 orderId 会路由到同一 queueId，保证顺序");
        return Result.ok(r);
    }

    @Operation(summary = "【顺序】批量发送一个订单的完整流转",
            description = "一键发送 step 1/2/3，观察消费者日志是否按序输出")
    @PostMapping("/orderly/full-flow")
    public Result<String> orderlyFullFlow(
            @RequestParam(required = false) String orderId) {
        if (orderId == null || orderId.isBlank()) {
            orderId = "ORDER-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        }
        producer.sendOrderly(orderId, 1, "下单");
        producer.sendOrderly(orderId, 2, "支付");
        producer.sendOrderly(orderId, 3, "发货");
        return Result.ok("已发送订单[" + orderId + "]的 3 个步骤消息，查看日志确认顺序");
    }

    // ==================== 延迟消息 ====================

    @Operation(summary = "【延迟】发送延迟消息",
            description = "delayLevel 1~18 对应：1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h\n" +
                    "建议先用 level=1（1秒），观察消费日志出现时间")
    @PostMapping("/delay/send")
    public Result<Map<String, Object>> delaySend(
            @RequestParam(defaultValue = "1") int delayLevel,
            @RequestParam(defaultValue = "延迟消息内容") String content) {
        String bizId = UUID.randomUUID().toString().substring(0, 8);
        SendResult result = producer.sendDelay(bizId, content, delayLevel);
        String[] delays = {"", "1s","5s","10s","30s","1m","2m","3m","4m","5m","6m","7m","8m","9m","10m","20m","30m","1h","2h"};
        Map<String, Object> r = buildSendResult(result);
        r.put("delayLevel", delayLevel);
        r.put("actualDelay", delayLevel <= 18 ? delays[delayLevel] : "unknown");
        r.put("tip", "发送后等待对应时间，消费日志才会出现");
        return Result.ok(r);
    }

    // ==================== 事务消息 ====================

    @Operation(summary = "【事务】发送事务消息",
            description = "action=COMMIT → 本地事务成功，消费者收到消息\n" +
                    "action=ROLLBACK → 本地事务失败，消费者收不到\n" +
                    "action=UNKNOWN → 模拟超时，触发 Broker 回查（30s~60s后回查，最终COMMIT）")
    @PostMapping("/tx/send")
    public Result<Map<String, Object>> txSend(
            @RequestParam(defaultValue = "COMMIT") String action,
            @RequestParam(defaultValue = "事务消息内容") String payload) {
        String txId = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        SendResult result = producer.sendTransaction(txId, payload, action);
        Map<String, Object> r = buildSendResult(result);
        r.put("txId", txId);
        r.put("action", action);
        r.put("tip", switch (action.toUpperCase()) {
            case "COMMIT" -> "本地事务成功，消费者应该马上收到消息";
            case "ROLLBACK" -> "本地事务失败，消费者不会收到消息";
            case "UNKNOWN" -> "事务未知，Broker 会在 60s 内发起回查，最终 COMMIT";
            default -> "";
        });
        return Result.ok(r);
    }

    // ==================== 广播消息 ====================

    @Operation(summary = "【广播】发送广播消息",
            description = "广播模式：同一消费者组内所有实例都收到。\n" +
                    "单机测试看不出效果，多实例部署才能体现区别。")
    @PostMapping("/broadcast/send")
    public Result<Map<String, Object>> broadcastSend(
            @RequestParam(defaultValue = "刷新本地配置缓存") String content) {
        SendResult result = producer.sendBroadcast(content);
        Map<String, Object> r = buildSendResult(result);
        r.put("tip", "广播模式：所有消费者实例都会收到此消息（集群模式只有一个）");
        return Result.ok(r);
    }

    // ==================== 死信队列 ====================

    @Operation(summary = "【死信】触发死信队列",
            description = "消费者会故意抛异常，超过 maxReconsumeTimes(2次) 后消息进入死信队列。\n" +
                    "死信 Topic：%DLQ%mq-lab-dlq-group，在 RocketMQ Dashboard 可见。")
    @PostMapping("/dlq/send")
    public Result<Map<String, Object>> dlqSend(
            @RequestParam(defaultValue = "死信测试消息") String content) {
        SendResult result = producer.sendDlq(content, 3);
        Map<String, Object> r = buildSendResult(result);
        r.put("dlqTopic", "%DLQ%mq-lab-dlq-group");
        r.put("tip", "消费失败2次后进死信，死信消费者会打印 ERROR 日志");
        return Result.ok(r);
    }

    // ==================== 概念查询 ====================

    @Operation(summary = "【概念】查看 Topic/Tag/ConsumerGroup 说明",
            description = "返回本练习模块所有 Topic、Tag、ConsumerGroup 配置及说明")
    @GetMapping("/concepts")
    public Result<Map<String, Object>> concepts() {
        Map<String, Object> r = new LinkedHashMap<>();

        r.put("Topics", Map.of(
            "mq-lab-normal-topic",    "普通消息：同步/异步/单向发送练习",
            "mq-lab-order-topic",     "顺序消息：按 orderId 保证局部有序",
            "mq-lab-delay-topic",     "延迟消息：固定18个延迟级别",
            "mq-lab-tx-topic",        "事务消息：半消息+本地事务+回查",
            "mq-lab-broadcast-topic", "广播消息：所有消费者实例都收到",
            "%DLQ%mq-lab-dlq-group",  "死信队列：超过重试次数后自动路由"
        ));

        r.put("Tags", Map.of(
            "NOTIFY",   "通知类消息，由 mq-lab-notify-group 消费",
            "SYNC",     "数据同步消息，由 mq-lab-sync-group 消费",
            "ORDER",    "订单流转消息，顺序消费",
            "DLQ_TEST", "死信测试消息，消费失败后进死信",
            "*",        "通配符，消费所有 Tag（不指定时默认）"
        ));

        r.put("ConsumerGroups", Map.of(
            "mq-lab-notify-group",       "消费 NOTIFY Tag，集群/并发",
            "mq-lab-sync-group",         "消费 SYNC Tag，集群/并发",
            "mq-lab-order-group",        "消费顺序消息，集群/顺序",
            "mq-lab-delay-group",        "消费延迟消息，集群/并发",
            "mq-lab-tx-group",           "消费事务消息，集群/并发",
            "mq-lab-broadcast-group",    "消费广播消息，广播/并发",
            "mq-lab-dlq-group",          "触发死信（故意失败），集群/并发",
            "mq-lab-dlq-handler-group",  "处理死信，集群/并发"
        ));

        r.put("MessageModel对比", Map.of(
            "CLUSTERING",   "集群模式（默认）：同组内多实例负载均衡，每条消息只消费一次",
            "BROADCASTING", "广播模式：同组内所有实例都消费，不支持重试和死信"
        ));

        r.put("ConsumeMode对比", Map.of(
            "CONCURRENTLY", "并发模式（默认）：多线程并发消费，高吞吐，不保证顺序",
            "ORDERLY",      "顺序模式：同一队列内串行消费，保证局部有序，失败会阻塞"
        ));

        return Result.ok(r);
    }

    private Map<String, Object> buildSendResult(SendResult result) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("brokerMsgId", result.getMsgId());
        r.put("sendStatus", result.getSendStatus());
        r.put("queueId", result.getMessageQueue().getQueueId());
        r.put("queueOffset", result.getQueueOffset());
        return r;
    }
}
