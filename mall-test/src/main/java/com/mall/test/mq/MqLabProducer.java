package com.mall.test.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * RocketMQ 练习生产者
 *
 * <p>覆盖四种发送模式：
 * <ol>
 *   <li>同步发送（syncSend）    — 等待 Broker ACK，可靠，适合重要消息</li>
 *   <li>异步发送（asyncSend）   — 发完回调，适合高吞吐但不阻塞主流程</li>
 *   <li>单向发送（sendOneWay）  — 不等 ACK，最快，适合日志埋点</li>
 *   <li>顺序发送（syncSendOrderly）— 按 shardingKey 路由到同一队列</li>
 *   <li>延迟发送（delay）       — 通过 delayLevel 控制延迟投递时间</li>
 *   <li>事务发送（sendMessageInTransaction）— 半消息 + 本地事务 + 回查</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MqLabProducer {

    private final RocketMQTemplate rocketMQTemplate;

    // ==================== 普通消息 ====================

    /**
     * 同步发送普通消息
     *
     * <p>发送流程：Producer → Broker → 等待 ACK → 返回 SendResult。
     * 发送超时或 Broker 挂掉会抛异常，调用方需处理。
     * 适合：订单支付通知、重要业务事件（可靠性优先）。
     *
     * @param tag     消息 Tag，消费者可按 Tag 过滤（同 Topic 区分消息类型）
     * @param content 消息内容
     * @return SendResult（包含 msgId、队列信息、发送状态）
     */
    public SendResult sendSync(String tag, String content) {
        String msgId = UUID.randomUUID().toString();
        MqLabMsgs.NormalMsg msg = new MqLabMsgs.NormalMsg(msgId, content, tag);

        // destination 格式：topicName:tagName（用冒号连接 tag）
        String destination = MqLabMsgs.Topics.NORMAL + ":" + tag;
        SendResult result = rocketMQTemplate.syncSend(destination,
                MessageBuilder.withPayload(msg)
                        // 设置 Key，方便 RocketMQ Dashboard 按 Key 查消息
                        .setHeader(RocketMQHeaders.KEYS, msgId)
                        .build());
        log.info("[同步发送] destination={} msgId={} status={}", destination, msgId, result.getSendStatus());
        return result;
    }

    /**
     * 异步发送普通消息
     *
     * <p>发送后立即返回，发送结果通过回调通知。主线程不阻塞。
     * 适合：用户行为日志、非核心通知（吞吐量优先）。
     */
    public void sendAsync(String tag, String content) {
        String msgId = UUID.randomUUID().toString();
        MqLabMsgs.NormalMsg msg = new MqLabMsgs.NormalMsg(msgId, content, tag);
        String destination = MqLabMsgs.Topics.NORMAL + ":" + tag;

        rocketMQTemplate.asyncSend(destination,
                MessageBuilder.withPayload(msg)
                        .setHeader(RocketMQHeaders.KEYS, msgId)
                        .build(),
                new SendCallback() {
                    @Override
                    public void onSuccess(SendResult result) {
                        log.info("[异步发送-成功] msgId={} brokerMsgId={}", msgId, result.getMsgId());
                    }
                    @Override
                    public void onException(Throwable e) {
                        log.error("[异步发送-失败] msgId={} error={}", msgId, e.getMessage());
                        // 生产上这里要做补偿：写 DB 重试表 或 告警
                    }
                });
        log.info("[异步发送-已提交] msgId={}", msgId);
    }

    /**
     * 单向发送（Fire and Forget）
     *
     * <p>不等 Broker ACK，发完即走，最低延迟但不可靠。
     * 适合：日志埋点、监控上报（允许少量丢失）。
     */
    public void sendOneWay(String content) {
        String msgId = UUID.randomUUID().toString();
        MqLabMsgs.NormalMsg msg = new MqLabMsgs.NormalMsg(msgId, content, MqLabMsgs.Topics.TAG_NOTIFY);
        rocketMQTemplate.sendOneWay(MqLabMsgs.Topics.NORMAL, msg);
        log.info("[单向发送] msgId={}", msgId);
    }

    // ==================== 顺序消息 ====================

    /**
     * 发送顺序消息
     *
     * <p>顺序保证原理：
     * RocketMQ 一个 Topic 有多个 MessageQueue（默认4个），
     * syncSendOrderly 根据 hashKey 取模选择固定队列，
     * 同一 hashKey 的消息始终进同一队列，队列内 FIFO，保证顺序。
     *
     * <p>注意：只保证同一 hashKey 的局部有序，不保证全局有序。
     * 若要全局有序，Topic 只建1个队列（吞吐量受限，慎用）。
     *
     * @param orderId  订单ID，作为 hashKey（同一订单消息路由到同一队列）
     * @param step     步骤序号
     * @param stepName 步骤名称
     */
    public SendResult sendOrderly(String orderId, int step, String stepName) {
        MqLabMsgs.OrderMsg msg = new MqLabMsgs.OrderMsg(orderId, step, stepName);
        // hashKey = orderId，保证同一订单的消息路由到同一队列
        SendResult result = rocketMQTemplate.syncSendOrderly(
                MqLabMsgs.Topics.ORDER + ":" + MqLabMsgs.Topics.TAG_ORDER,
                MessageBuilder.withPayload(msg).build(),
                orderId   // hashKey
        );
        log.info("[顺序发送] orderId={} step={}/{} queue={}", orderId, step, stepName,
                result.getMessageQueue().getQueueId());
        return result;
    }

    // ==================== 延迟消息 ====================

    /**
     * 发送延迟消息
     *
     * <p>RocketMQ 4.x 支持 18 个固定延迟级别（delayLevel 1~18）：
     * <pre>
     *   1=1s  2=5s  3=10s  4=30s  5=1m   6=2m   7=3m   8=4m
     *   9=5m  10=6m 11=7m  12=8m  13=9m  14=10m 15=20m 16=30m
     *   17=1h 18=2h
     * </pre>
     * RocketMQ 5.x 支持任意精度延迟（传 deliveryTimestamp）。
     *
     * <p>典型场景：下单后30分钟未支付自动取消（level=4，30s）。
     *
     * @param bizId      业务ID
     * @param content    内容
     * @param delayLevel 延迟级别（1~18）
     */
    public SendResult sendDelay(String bizId, String content, int delayLevel) {
        MqLabMsgs.DelayMsg msg = new MqLabMsgs.DelayMsg(bizId, content, delayLevel);
        // syncSend 第三个参数 timeout(ms)，第四个参数 delayLevel
        SendResult result = rocketMQTemplate.syncSend(
                MqLabMsgs.Topics.DELAY,
                MessageBuilder.withPayload(msg)
                        .setHeader(RocketMQHeaders.KEYS, bizId)
                        .build(),
                3000,        // 发送超时 3s
                delayLevel   // 延迟级别
        );
        log.info("[延迟发送] bizId={} delayLevel={} status={}", bizId, delayLevel, result.getSendStatus());
        return result;
    }

    // ==================== 事务消息 ====================

    /**
     * 发送事务消息（半消息入口）
     *
     * <p>调用方先调用 txStore.create() 写好事务记录，
     * 再调用本方法发半消息，TransactionListener 会读 header 里的 txId 和 action 做后续处理。
     *
     * @param txId    事务 ID（必须与 txStore 里的记录一致）
     * @param payload 业务数据（JSON 或任意字符串）
     * @param action  模拟动作：COMMIT / ROLLBACK / UNKNOWN
     */
    public SendResult sendTransaction(String txId, String payload, String action) {
        MqLabMsgs.TxMsg msg = new MqLabMsgs.TxMsg(txId, payload, action);

        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        log.info("[事务消息] ① 发送半消息（Half Message）");
        log.info("[事务消息]    txId={}  action={}  topic={}", txId, action, MqLabMsgs.Topics.TX);

        Message<MqLabMsgs.TxMsg> message = MessageBuilder.withPayload(msg)
                .setHeader(RocketMQHeaders.KEYS, txId)   // 方便 Dashboard 按 Key 查消息
                .setHeader("tx-id",     txId)            // TransactionListener 读取
                .setHeader("tx-action", action)          // 决定 COMMIT / ROLLBACK / UNKNOWN
                .build();

        // arg 参数同样传给 executeLocalTransaction，双保险
        SendResult result = rocketMQTemplate.sendMessageInTransaction(
                MqLabMsgs.Topics.TX, message, action);

        log.info("[事务消息]    半消息发送完成，status={}，等待 executeLocalTransaction 回调", result.getSendStatus());
        return result;
    }

    // ==================== 广播消息 ====================

    /**
     * 发送广播消息
     *
     * <p>消息本身与普通消息一样，广播/集群是消费者侧的配置（messageModel）。
     * 这里只负责发送，消费模式在消费者 @RocketMQMessageListener 中设置。
     */
    public SendResult sendBroadcast(String content) {
        MqLabMsgs.BroadcastMsg msg = new MqLabMsgs.BroadcastMsg(content, true);
        SendResult result = rocketMQTemplate.syncSend(MqLabMsgs.Topics.BROADCAST,
                MessageBuilder.withPayload(msg).build());
        log.info("[广播消息] content={} status={}", content, result.getSendStatus());
        return result;
    }

    /**
     * 发送会触发死信的消息
     *
     * <p>消费者会模拟失败，超过 maxReconsumeTimes 后消息进入死信队列。
     *
     * @param content   内容
     * @param failTimes 模拟失败次数
     */
    public SendResult sendDlq(String content, int failTimes) {
        MqLabMsgs.DlqMsg msg = new MqLabMsgs.DlqMsg(content, failTimes);
        // 发到普通 Topic，消费者消费失败后自动路由到 %DLQ% Topic
        SendResult result = rocketMQTemplate.syncSend(MqLabMsgs.Topics.NORMAL + ":DLQ_TEST",
                MessageBuilder.withPayload(msg).build());
        log.info("[死信测试-已发送] content={} failTimes={}", content, failTimes);
        return result;
    }
}
