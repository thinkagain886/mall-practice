package com.mall.test.mq;

/**
 * RocketMQ 练习消息体定义
 *
 * <p>全部使用 Java 21 Record，字段即文档。
 * <p>Topic 命名规范：{业务模块}-{消息类型}-topic，Tag 用于同 Topic 下消息过滤。
 */
public class MqLabMsgs {

    /** Topic / Tag 常量，集中管理避免魔法字符串 */
    public static final class Topics {
        /** 普通消息 Topic */
        public static final String NORMAL   = "mq-lab-normal-topic";
        /** 顺序消息 Topic */
        public static final String ORDER    = "mq-lab-order-topic";
        /** 延迟消息 Topic（RocketMQ 5.x 支持任意精度；4.x 用固定级别） */
        public static final String DELAY    = "mq-lab-delay-topic";
        /** 事务消息 Topic */
        public static final String TX       = "mq-lab-tx-topic";
        /** 广播消息 Topic */
        public static final String BROADCAST = "mq-lab-broadcast-topic";
        /** 死信队列 Topic（命名规则固定：%DLQ%+消费者组名） */
        public static final String DLQ      = "%DLQ%mq-lab-dlq-group";

        /** 普通消息 Tag：信息通知 */
        public static final String TAG_NOTIFY  = "NOTIFY";
        /** 普通消息 Tag：数据同步 */
        public static final String TAG_SYNC    = "SYNC";
        /** 顺序消息 Tag */
        public static final String TAG_ORDER   = "ORDER";
    }

    /**
     * 普通消息体
     *
     * @param msgId   业务消息ID（幂等Key）
     * @param content 消息内容
     * @param tag     Tag，用于消费者过滤（同 Topic 下区分消息类型）
     */
    public record NormalMsg(String msgId, String content, String tag) {}

    /**
     * 顺序消息体
     *
     * <p>shardingKey 决定消息路由到哪个 MessageQueue。
     * 相同 shardingKey 的消息路由到同一队列，保证局部有序。
     * 典型场景：同一 orderId 的消息按下单→支付→发货顺序消费。
     *
     * @param orderId    订单ID，作为 shardingKey
     * @param step       当前步骤（1=下单 2=支付 3=发货）
     * @param stepName   步骤名称
     */
    public record OrderMsg(String orderId, int step, String stepName) {}

    /**
     * 延迟消息体
     *
     * @param bizId      业务ID
     * @param content    内容
     * @param delayLevel 延迟级别（RocketMQ 4.x 固定 18 级：1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h）
     *                   RocketMQ 5.x 支持任意延迟，直接传 delayTimeMs
     */
    public record DelayMsg(String bizId, String content, int delayLevel) {}

    /**
     * 事务消息体
     *
     * <p>事务消息流程：
     * <ol>
     *   <li>发送半消息（Half Message）→ Broker 不投递给消费者</li>
     *   <li>执行本地事务（如扣库存写DB）</li>
     *   <li>本地事务成功 → COMMIT → Broker 投递给消费者</li>
     *   <li>本地事务失败 → ROLLBACK → Broker 丢弃</li>
     *   <li>未知/超时 → Broker 回查（checkLocalTransaction）</li>
     * </ol>
     *
     * @param txId    事务ID
     * @param payload 业务数据（JSON）
     * @param action  模拟动作：COMMIT / ROLLBACK / UNKNOWN
     */
    public record TxMsg(String txId, String payload, String action) {}

    /**
     * 广播消息体
     *
     * <p>广播模式（BROADCASTING）：同一 Topic 下所有消费者实例都能收到该消息。
     * 对比集群模式（CLUSTERING）：同一消费者组内只有一个实例消费。
     *
     * @param content    内容
     * @param targetAll  true=广播给所有实例
     */
    public record BroadcastMsg(String content, boolean targetAll) {}

    /**
     * 触发死信队列的消息体
     *
     * <p>死信产生路径：消费失败 → 重试（maxReconsumeTimes 次）→ 全部失败 → 进入死信队列 %DLQ%{consumerGroup}。
     * 死信队列里的消息需要人工处理或专门的死信消费者消费。
     *
     * @param content   内容
     * @param failTimes 模拟失败次数（超过重试次数触发死信）
     */
    public record DlqMsg(String content, int failTimes) {}
}
