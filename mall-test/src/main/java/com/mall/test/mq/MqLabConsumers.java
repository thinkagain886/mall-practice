package com.mall.test.mq;

import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.annotation.SelectorType;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * RocketMQ 练习消费者集合
 *
 * <p>每个内部类是一个独立的消费者，对应一种消费场景。
 * <p>@RocketMQMessageListener 核心参数说明：
 * <pre>
 *   topic          — 订阅的 Topic 名
 *   consumerGroup  — 消费者组名（同组内负载均衡，每条消息只有一个实例消费）
 *   selectorType   — 过滤类型：TAG（默认）或 SQL92
 *   selectorExpression — Tag 表达式（"*"=全部；"NOTIFY"=只消费NOTIFY；"NOTIFY||SYNC"=两者）
 *   consumeMode    — CONCURRENTLY（并发，默认）或 ORDERLY（顺序，按队列串行）
 *   messageModel   — CLUSTERING（集群，默认）或 BROADCASTING（广播）
 *   maxReconsumeTimes — 最大重试次数，超过后进死信队列（默认-1，即16次）
 * </pre>
 */
public class MqLabConsumers {

    // ================================================================
    // 1. 普通消费者 — NOTIFY Tag
    //    集群模式（CLUSTERING）：同一消费者组内，每条消息只有一个实例消费
    //    消费失败会自动重试（最多 maxReconsumeTimes 次），超过进死信
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.NORMAL,
            consumerGroup = "mq-lab-notify-group",
            selectorType = SelectorType.TAG,
            selectorExpression = MqLabMsgs.Topics.TAG_NOTIFY,  // 只消费 NOTIFY Tag 的消息
            consumeMode = ConsumeMode.CONCURRENTLY,             // 并发消费（多线程）
            messageModel = MessageModel.CLUSTERING              // 集群模式（默认）
    )
    public static class NormalNotifyConsumer implements RocketMQListener<MqLabMsgs.NormalMsg> {
        @Override
        public void onMessage(MqLabMsgs.NormalMsg msg) {
            log.info("[普通消费-NOTIFY] msgId={} content={}", msg.msgId(), msg.content());
            // 消费成功：方法正常返回即视为成功
            // 消费失败：抛出异常 → 触发重试 → 超次数进死信
        }
    }

    // ================================================================
    // 2. 普通消费者 — SYNC Tag（与上面共用 Topic，用 Tag 区分）
    //    演示：同一 Topic 下通过 Tag 将消息路由到不同消费者
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.NORMAL,
            consumerGroup = "mq-lab-sync-group",
            selectorExpression = MqLabMsgs.Topics.TAG_SYNC  // 只消费 SYNC Tag
    )
    public static class NormalSyncConsumer implements RocketMQListener<MqLabMsgs.NormalMsg> {
        @Override
        public void onMessage(MqLabMsgs.NormalMsg msg) {
            log.info("[普通消费-SYNC] msgId={} content={}", msg.msgId(), msg.content());
        }
    }

    // ================================================================
    // 3. 顺序消费者 — consumeMode = ORDERLY
    //    ORDERLY 模式下，同一队列内的消息串行消费，保证顺序
    //    注意：onMessage 内不能抛异常，否则会一直阻塞重试（不进死信）
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.ORDER,
            consumerGroup = "mq-lab-order-group",
            selectorExpression = MqLabMsgs.Topics.TAG_ORDER,
            consumeMode = ConsumeMode.ORDERLY  // 顺序消费，核心配置
    )
    public static class OrderlyConsumer implements RocketMQListener<MqLabMsgs.OrderMsg> {
        @Override
        public void onMessage(MqLabMsgs.OrderMsg msg) {
            log.info("[顺序消费] orderId={} step={} stepName={} → 按顺序处理",
                    msg.orderId(), msg.step(), msg.stepName());
            // ORDERLY 模式：相同 orderId 的消息在同一队列串行到达
            // 不要 try-catch 吞掉异常，让 RocketMQ 重试保证顺序
        }
    }

    // ================================================================
    // 4. 延迟消息消费者
    //    和普通消费者无区别，延迟由 Broker 控制，消费者只管处理到达的消息
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.DELAY,
            consumerGroup = "mq-lab-delay-group"
    )
    public static class DelayConsumer implements RocketMQListener<MqLabMsgs.DelayMsg> {
        @Override
        public void onMessage(MqLabMsgs.DelayMsg msg) {
            log.info("[延迟消费] bizId={} content={} delayLevel={} → 延迟到达，现在处理",
                    msg.bizId(), msg.content(), msg.delayLevel());
        }
    }

    // ================================================================
    // 5. 事务消息消费者
    //    只有 Broker COMMIT 后才能收到，ROLLBACK 的消息永远收不到
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.TX,
            consumerGroup = "mq-lab-tx-group"
    )
    public static class TxConsumer implements RocketMQListener<MqLabMsgs.TxMsg> {
        @Override
        public void onMessage(MqLabMsgs.TxMsg msg) {
            log.info("[事务消费] txId={} payload={} action={} → 本地事务已COMMIT，消息到达",
                    msg.txId(), msg.payload(), msg.action());
            // 收到即表示本地事务已成功提交，安全执行下游逻辑
        }
    }

    // ================================================================
    // 6. 广播消费者 — messageModel = BROADCASTING
    //    广播模式：同一 Topic 下所有消费者实例都会收到该消息
    //    对比集群模式：集群模式同一消费者组内只有一个实例消费
    //    注意：广播模式不支持重试和死信
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.BROADCAST,
            consumerGroup = "mq-lab-broadcast-group",
            messageModel = MessageModel.BROADCASTING  // 广播模式，核心配置
    )
    public static class BroadcastConsumer implements RocketMQListener<MqLabMsgs.BroadcastMsg> {
        @Override
        public void onMessage(MqLabMsgs.BroadcastMsg msg) {
            log.info("[广播消费] content={} targetAll={} → 每个实例都收到此消息",
                    msg.content(), msg.targetAll());
            // 场景：推送配置变更、刷本地缓存、通知所有节点下线预热
        }
    }

    // ================================================================
    // 7. 会触发死信的消费者 — maxReconsumeTimes = 2
    //    模拟消费失败，超过重试次数后消息进入死信队列
    //    死信 Topic 命名：%DLQ%{consumerGroup}，即 %DLQ%mq-lab-dlq-group
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.NORMAL,
            consumerGroup = "mq-lab-dlq-group",
            selectorExpression = "DLQ_TEST",
            maxReconsumeTimes = 2  // 重试2次后进死信（默认-1即16次）
    )
    public static class DlqTriggerConsumer implements RocketMQListener<MqLabMsgs.DlqMsg> {

        // 记录每条消息的消费次数（实际项目用 Redis 或 DB 记录）
        private final java.util.concurrent.ConcurrentHashMap<String, Integer> counter =
                new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public void onMessage(MqLabMsgs.DlqMsg msg) {
            // 注意：这里无法直接拿到重试次数，只能用业务层自己记
            // 真实场景从消息 header 的 RECONSUME_TIMES 获取
            log.warn("[死信测试-消费失败] content={} failTimes={} → 抛出异常触发重试",
                    msg.content(), msg.failTimes());
            // 抛出异常 → RocketMQ 触发重试 → 超过 maxReconsumeTimes → 进 %DLQ%mq-lab-dlq-group
            throw new RuntimeException("模拟消费失败，触发重试和死信");
        }
    }

    // ================================================================
    // 8. 死信队列消费者 — 专门消费死信 Topic
    //    生产上：记录死信到 DB、人工审核、告警、人工重投
    // ================================================================

    @Slf4j
    @Component
    @RocketMQMessageListener(
            topic = MqLabMsgs.Topics.DLQ,              // %DLQ%mq-lab-dlq-group
            consumerGroup = "mq-lab-dlq-handler-group"
    )
    public static class DlqHandlerConsumer implements RocketMQListener<String> {
        @Override
        public void onMessage(String rawMsg) {
            // 死信消费者通常用 String 接收，因为原始格式可能各异
            log.error("[死信队列] 收到死信消息，需人工处理！rawMsg={}", rawMsg);
            // 生产上：
            // 1. 写入死信记录表（dead_letter_log）
            // 2. 发告警（钉钉/邮件）
            // 3. 提供人工重投接口
        }
    }
}
