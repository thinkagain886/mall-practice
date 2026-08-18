# Mall-Practice 架构

## 调用链

Client -> Nginx:80 -> Gateway:9000 -> User/Goods/Order/Payment/Mock

秒杀：Gateway 鉴权 -> Order 校验链 -> seckillExecutor -> Feign 扣库存 Lua -> 落单 -> MQ 延迟关单

支付：create -> mock native -> simulate/notify -> 三层幂等 -> 事务消息 payment-success-topic -> Order 已支付

Canal：binlog -> cache-delete-topic -> 删 Redis

## 限流分层

1. Nginx `limit_req` 80r/s 只挡秒杀入口
2. Gateway Sentinel seckill_api QPS=50（按 X-User-Id）；规则见 `mall.gateway.sentinel.*`
3. Order Sentinel `seckill:order` QPS=50 + 异常比例熔断 + CPU 系统规则
4. Feign 超时 1s/3s + FallbackFactory 返回扣库存失败

网关设计（Nacos `lb://`、过滤器洋葱、灰度/摘流）：见 [GATEWAY_DESIGN.md](./GATEWAY_DESIGN.md)、[runbooks/gateway-gray-drain.md](./runbooks/gateway-gray-drain.md)。

## 幂等

- 秒杀限购：`seckill:bought:{goodsId}:{userId}`
- 支付回调：Redis 锁 + `UPDATE ... WHERE pay_status=0` + 已成功直接返回
- MQ：`mq:consumed:{topic}:{msgId}` TTL 24h

## 热配置

Nacos 中 `mall-order.yaml` 的 `promotion.rules`，`@RefreshScope` 刷新，不重启改满减参数。新策略类型仍需发版加类。

## 可观测

- **Prometheus/Grafana**：QPS、错误率、HTTP P99、JVM、业务 Counter（秒杀/缓存/线程池）
- **商品热点缓存**：Caffeine L1 + Redis L2，见 [runbooks/caffeine-redis-cache.md](./runbooks/caffeine-redis-cache.md)
- **SkyWalking**：从 **mall-gateway** 起挂 Agent，下游 user/goods/order/payment/mock 全挂；看拓扑与 Trace
- Nginx 无 Java Agent；详见 [SKYWALKING.md](./SKYWALKING.md)

## Redis key

见 `com.mall.common.constant.RedisKeys`
