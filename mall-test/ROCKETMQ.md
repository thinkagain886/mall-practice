# RocketMQ 在 Spring Boot 中的集成指南

> 基于 `rocketmq-spring-boot-starter 2.3.2` + `Spring Boot 3.5.x`  
> 项目练习入口：`http://localhost:8090/swagger-ui.html` → MQ练习  
> RocketMQ Dashboard：`http://localhost:8180`

---

## 一、依赖与版本

```xml
<!-- pom.xml 版本管理（根 pom dependencyManagement） -->
<dependency>
    <groupId>org.apache.rocketmq</groupId>
    <artifactId>rocketmq-spring-boot-starter</artifactId>
    <version>2.3.2</version>
</dependency>
```

版本对应关系：

| rocketmq-spring | Spring Boot | RocketMQ Broker |
|-----------------|-------------|-----------------|
| 2.3.2           | 3.2.x / 3.3.x / 3.5.x | 4.9.x / 5.x |
| 2.3.0           | 3.1.x       | 4.9.x           |
| 2.2.3           | 2.7.x       | 4.9.x           |

> **注意**：`rocketmq-spring-boot-starter 2.3.x` 与 `Spring Cloud 2024/2025` 存在属性绑定时序问题，  
> `rocketmq.name-server` 和 `rocketmq.producer.group` 必须写在 `application.yml`（本地配置），  
> 不能只放在 Nacos 配置中心（详见本项目 mall-order 模块注释）。

---

## 二、核心配置参数详解

```yaml
# application.yml 顶级属性，注意不是 spring.rocketmq！
rocketmq:
  # NameServer 地址，多个用分号分隔：127.0.0.1:9876;127.0.0.2:9876
  name-server: 127.0.0.1:9876

  producer:
    # 生产者组名（同一业务用同一组名）
    # 事务消息：一个 producer group 只能对应一个 TransactionListener
    group: mall-test-producer

    # 同步发送超时时间（毫秒），默认 3000
    send-message-timeout: 3000

    # 同步发送失败重试次数，默认 2
    retry-times-when-send-failed: 2

    # 异步发送失败重试次数，默认 2
    retry-times-when-send-async-failed: 2

    # 消息最大大小（字节），默认 4MB = 4194304
    max-message-size: 4194304

    # 是否在内部存储发送失败的消息（需要本地 commitlog），默认 false
    retry-next-server: false

  consumer:
    # 批量拉取消息数，默认 32
    pull-batch-size: 32

    # 消费者拉消息超时（毫秒），默认 -1（不超时）
    pull-timeout: -1
```

---

## 三、Topic、Tag、ConsumerGroup 概念

### Topic（主题）

消息的逻辑分类单元，类似 Kafka 的 topic。

```
Topic = 消息的类别
  └── 生产者发送消息时指定 Topic
  └── 消费者订阅 Topic 接收消息
  └── 一个 Topic 默认有 4 个 MessageQueue（物理分片）
```

**命名建议**：`{业务模块}-{消息类型}-topic`，如 `order-payment-topic`

### Tag（标签）

在同一 Topic 内对消息进行二次分类，消费者可按 Tag 过滤，**在 Broker 侧过滤**（比消费者侧过滤节省带宽）。

```
Topic: mq-lab-normal-topic
  ├── Tag: NOTIFY  → 只有 mq-lab-notify-group 消费
  └── Tag: SYNC    → 只有 mq-lab-sync-group 消费
```

**发送时指定 Tag**：
```java
// destination 格式：topicName:tagName
rocketMQTemplate.syncSend("order-topic:PAYMENT", message);
```

**消费时过滤 Tag**：
```java
@RocketMQMessageListener(
    topic = "order-topic",
    selectorExpression = "PAYMENT"    // 只消费 PAYMENT Tag
    // selectorExpression = "PAYMENT||REFUND"  // 多 Tag 用 ||
    // selectorExpression = "*"                // 所有 Tag（默认）
)
```

### ConsumerGroup（消费者组）

同一消费者组内的多个实例**负载均衡消费**，每条消息只有一个实例处理。

```
Topic: order-payment-topic（4个队列）
  └── ConsumerGroup: payment-notify-group（3个实例）
        ├── instance-1 → 消费队列 0、1
        ├── instance-2 → 消费队列 2
        └── instance-3 → 消费队列 3
```

**重要**：
- 不同业务场景必须用不同消费者组，否则会抢消息
- 消费者组名一旦投产不要改，改了会丢失消费进度
- 消费者实例数 > 队列数时，多余实例空闲（无队列分配）

---

## 四、五种消息类型

### 1. 普通消息（三种发送模式）

```java
// 同步发送：等待 ACK，可靠
SendResult result = rocketMQTemplate.syncSend("topic:TAG", message);

// 异步发送：回调通知，不阻塞主线程
rocketMQTemplate.asyncSend("topic:TAG", message, new SendCallback() {
    @Override public void onSuccess(SendResult result) { ... }
    @Override public void onException(Throwable e) { /* 补偿逻辑 */ }
});

// 单向发送：不等 ACK，最快，允许丢失
rocketMQTemplate.sendOneWay("topic", message);
```

**选型建议**：

| 模式 | 可靠性 | 吞吐量 | 适用场景 |
|------|--------|--------|---------|
| 同步 | 高     | 中     | 支付通知、订单状态 |
| 异步 | 中     | 高     | 用户行为日志、搜索同步 |
| 单向 | 低     | 最高   | 埋点、监控上报 |

### 2. 顺序消息

**局部有序**（推荐）：相同 `hashKey` 的消息路由到同一队列，队列内 FIFO。

```java
// 发送时指定 hashKey（如 orderId），相同 hashKey 进同一队列
rocketMQTemplate.syncSendOrderly("order-topic:ORDER", message, orderId);
```

```java
// 消费者必须设置 consumeMode = ORDERLY
@RocketMQMessageListener(
    topic = "order-topic",
    consumerGroup = "order-orderly-group",
    consumeMode = ConsumeMode.ORDERLY  // 核心！串行消费同一队列
)
public class OrderlyConsumer implements RocketMQListener<OrderMsg> { ... }
```

**注意**：
- ORDERLY 消费失败后会一直阻塞重试，不进死信，要谨慎处理异常
- 消费者实例扩缩容时顺序可能短暂打乱（重平衡期间）

### 3. 延迟消息

RocketMQ 4.x 支持 **18 个固定延迟级别**：

```
level: 1  2  3   4   5   6   7   8   9   10  11  12  13  14   15   16   17  18
delay: 1s 5s 10s 30s 1m  2m  3m  4m  5m  6m  7m  8m  9m  10m  20m  30m  1h  2h
```

```java
// syncSend 第4个参数为 delayLevel
rocketMQTemplate.syncSend("delay-topic", message, 3000, 4); // 延迟30秒
```

**典型场景**：下单30分钟未支付 → 自动取消订单

```java
// 下单时发延迟消息（level=4 = 30s，生产上用 level=14 = 10min 或 16 = 30min）
rocketMQTemplate.syncSend("order-cancel-topic", cancelMsg, 3000, 4);

// 消费者：收到时检查订单是否已支付，未支付则取消
@RocketMQMessageListener(topic = "order-cancel-topic", ...)
public void onMessage(OrderCancelMsg msg) {
    Order order = orderRepo.findById(msg.orderId());
    if (order.getStatus() == PENDING_PAYMENT) {
        orderService.cancel(msg.orderId());
    }
    // 已支付则忽略
}
```

### 4. 事务消息

解决"本地事务"和"发消息"之间的原子性问题（分布式事务的最终一致性方案）。

**流程图**：

```
Producer                        Broker                    Consumer
   │                               │                          │
   │── ① 发半消息（Half） ────────▶│                          │
   │◀─ ② 半消息 ACK ───────────────│                          │
   │                               │                          │
   │── ③ 执行本地事务（扣库存）     │                          │
   │                               │                          │
   │── ④a COMMIT ─────────────────▶│── ⑤ 投递给消费者 ──────▶│
   │── ④b ROLLBACK ───────────────▶│── 丢弃                   │
   │── ④c UNKNOWN ─────────────────│                          │
   │                               │                          │
   │              （60s 超时后）   │                          │
   │◀─ ⑥ Broker 主动回查 ──────────│                          │
   │── ⑦ 返回 COMMIT/ROLLBACK ────▶│                          │
```

```java
// 生产者：发事务消息
rocketMQTemplate.sendMessageInTransaction("tx-topic", message, arg);

// 事务监听器（一个 producer group 只能有一个）
@RocketMQTransactionListener
public class MyTransactionListener implements RocketMQLocalTransactionListener {

    @Override
    public RocketMQLocalTransactionState executeLocalTransaction(Message msg, Object arg) {
        try {
            // 执行本地事务（如扣库存、写订单）
            orderService.createOrder(...);
            return RocketMQLocalTransactionState.COMMIT;    // 成功 → 投递消息
        } catch (Exception e) {
            return RocketMQLocalTransactionState.ROLLBACK;  // 失败 → 丢弃消息
        }
    }

    @Override
    public RocketMQLocalTransactionState checkLocalTransaction(Message msg) {
        // Broker 回查：查本地 DB 事务记录
        String txId = msg.getHeaders().get(RocketMQHeaders.KEYS).toString();
        return txRecordRepo.isCommitted(txId)
            ? RocketMQLocalTransactionState.COMMIT
            : RocketMQLocalTransactionState.ROLLBACK;
    }
}
```

### 5. 广播消息

```java
// 发送侧无区别，广播是消费者侧配置
@RocketMQMessageListener(
    topic = "config-refresh-topic",
    consumerGroup = "config-refresh-group",
    messageModel = MessageModel.BROADCASTING  // 广播模式
)
```

**集群 vs 广播对比**：

| | 集群（CLUSTERING） | 广播（BROADCASTING） |
|---|---|---|
| 消费者 | 同组内负载均衡，只有一个实例消费 | 同组内所有实例都消费 |
| 重试 | 支持 | **不支持** |
| 死信 | 支持 | **不支持** |
| 适用 | 订单处理、支付通知 | 配置刷新、本地缓存清理 |

---

## 五、消息确认（ACK）机制

RocketMQ 消费确认有两种方式：

### 自动 ACK（默认）

`onMessage` 方法**正常返回** → 自动 ACK（消息消费成功）  
`onMessage` 方法**抛出异常** → 触发重试

```java
@Override
public void onMessage(OrderMsg msg) {
    processOrder(msg);  // 成功：正常返回 = 自动 ACK
    // 失败：throw new RuntimeException() = 触发重试
}
```

### 手动 ACK（实现 RocketMQPushConsumerLifecycleListener）

```java
@RocketMQMessageListener(topic = "my-topic", consumerGroup = "my-group")
public class MyConsumer implements RocketMQListener<String>,
        RocketMQPushConsumerLifecycleListener {

    @Override
    public void prepareStart(DefaultMQPushConsumer consumer) {
        // 手动设置消费线程数、拉取间隔等
        consumer.setConsumeThreadMin(1);
        consumer.setConsumeThreadMax(10);
    }

    @Override
    public void onMessage(String msg) {
        // 正常返回 = ACK，抛异常 = NACK（触发重试）
    }
}
```

---

## 六、重试与死信队列

### 重试机制

消费失败（抛异常）后，RocketMQ 按如下间隔重试：

```
第1次重试：10s 后
第2次重试：30s 后
第3次重试：1min 后
第4次重试：2min 后
...（间隔递增）
第16次重试：2h 后（最多16次，可通过 maxReconsumeTimes 调整）
```

**配置**：
```java
@RocketMQMessageListener(
    maxReconsumeTimes = 3  // 最多重试3次，超过进死信
    // -1 表示使用默认（16次）
)
```

### 死信队列（DLQ）

超过最大重试次数后，消息进入死信队列，Topic 固定为 `%DLQ%{consumerGroupName}`。

```java
// 死信消费者：订阅 %DLQ% Topic 做人工处理
@RocketMQMessageListener(
    topic = "%DLQ%my-consumer-group",  // 固定格式
    consumerGroup = "my-dlq-handler-group"
)
public class DlqHandlerConsumer implements RocketMQListener<String> {
    @Override
    public void onMessage(String rawMsg) {
        // 1. 记录到 DB 死信表
        // 2. 发告警（钉钉/邮件）
        // 3. 提供人工重投接口
        log.error("[死信] 需人工处理: {}", rawMsg);
    }
}
```

---

## 七、消息过滤：Tag vs SQL92

### Tag 过滤（推荐）

在 Broker 侧过滤，节省带宽，性能好。

```java
// 单 Tag
selectorExpression = "PAYMENT"
// 多 Tag（OR 关系）
selectorExpression = "PAYMENT||REFUND"
// 全部
selectorExpression = "*"
```

### SQL92 过滤

支持复杂表达式，但需 Broker 开启 `enablePropertyFilter=true`。

```java
@RocketMQMessageListener(
    selectorType = SelectorType.SQL92,
    selectorExpression = "amount > 100 AND region = 'CN'"
)
```

---

## 八、集成常见问题

### Q1：`No bean named 'rocketMQTemplate'`

根本原因：`rocketmq.name-server` 读不到，`@ConditionalOnProperty` 不满足。  
解决：确保 `rocketmq.name-server` 在 `application.yml`（本地配置），而非只在 Nacos。

### Q2：一个 producer group 只能有一个 TransactionListener

`@RocketMQTransactionListener` 与 producer group 绑定，一个 group 只能注册一个。  
如果有多种事务消息，用不同的 producer group，或统一在一个 Listener 里路由处理。

### Q3：ORDERLY 消费失败后消息卡住

顺序消费失败会一直阻塞同一队列，直到成功为止，**不会进死信**。  
如果业务不重要，可以在 ORDERLY 的 `onMessage` 里 try-catch 掉，让消息跳过。

### Q4：消费者组名已被占用（订阅关系不一致）

同一消费者组内所有实例的 Topic、Tag 订阅必须一致，否则 Broker 报订阅关系冲突。

### Q5：消息幂等

消息可能因重试被消费多次，业务侧必须做幂等处理。常见方案：

```java
// 用 Redis SETNX 做幂等
Boolean ok = redis.setIfAbsent("mq:consumed:" + msgId, "1", Duration.ofHours(24));
if (!ok) {
    log.warn("重复消息，跳过: {}", msgId);
    return;
}
// 执行业务逻辑
```

---

## 九、本练习模块 API 一览

| 接口 | 方法 | 描述 |
|------|------|------|
| `/test/mq/lab/normal/sync`    | POST | 同步发送普通消息 |
| `/test/mq/lab/normal/async`   | POST | 异步发送普通消息 |
| `/test/mq/lab/normal/oneway`  | POST | 单向发送普通消息 |
| `/test/mq/lab/orderly/send`   | POST | 发送顺序消息（单步）|
| `/test/mq/lab/orderly/full-flow` | POST | 发送完整订单流转（3步）|
| `/test/mq/lab/delay/send`     | POST | 发送延迟消息 |
| `/test/mq/lab/tx/send`        | POST | 发送事务消息 |
| `/test/mq/lab/broadcast/send` | POST | 发送广播消息 |
| `/test/mq/lab/dlq/send`       | POST | 触发死信队列 |
| `/test/mq/lab/concepts`       | GET  | 查看 Topic/Tag/Group 说明 |

---

## 十、推荐练习顺序

1. **普通消息**：先同步，再异步，再单向，对比日志差异  
2. **Tag 过滤**：发 NOTIFY 和 SYNC 两种 Tag，观察各自消费者只收到自己的消息  
3. **顺序消息**：调用 `/orderly/full-flow`，观察消费日志是否严格 step=1→2→3  
4. **延迟消息**：发 delayLevel=1（1s），等1秒看消费日志出现  
5. **事务消息**：分别发 COMMIT / ROLLBACK / UNKNOWN，观察消费者是否收到消息  
6. **死信队列**：发死信测试消息，等几秒看 ERROR 日志（死信消费者打印）  
7. **广播消息**：单机看不出效果，了解配置即可
