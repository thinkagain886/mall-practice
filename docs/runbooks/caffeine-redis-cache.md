# 商品缓存：Caffeine L1 + Redis L2

坐标：`com.github.ben-manes.caffeine:caffeine`（**groupId 带连字符** `ben-manes`，写漏会 404）。版本由 Spring Boot BOM 管理。

## 读路径

```
getGoodsDetail
  -> Caffeine L1（命中: goods L1 hit / goods.cache.l1.hit）
  -> Redis L2（命中则回填 L1: goods L2 hit）
  -> DB + Redisson 锁（防击穿；写 L2+L1）
```

秒杀**库存**不进 Caffeine（多实例强一致，只走 Redis Lua）。

## 为何 L1 要短 TTL

多实例各自有一份 Caffeine。Canal 删 Redis 后，本机靠：

1. `cache-delete-topic` **广播**消费 → `evict`
2. `local-ttl-seconds: 60` 兜底

## 失效

| 层 | 方式 |
|----|------|
| L1 | TTL 60s + MQ 广播 `evict` |
| L2 | Canal 删 Redis；空值 5min |

## 练习

```http
GET http://localhost:8082/goods/1
GET http://localhost:8082/goods/1
# 第二次日志: goods L1 hit

GET http://localhost:8082/fault/goods/l1-evict?goodsId=1
# 日志: goods L2 hit，并回填 L1

GET http://localhost:8082/fault/goods/cache-miss?goodsId=1
# L1+L2 都清，走 DB
```

Prometheus：`goods_cache_l1_hit_total` / `goods_cache_l2_hit_total` / `goods_cache_l1_size`

面试：热点读用进程内 Caffeine 抗 QPS，Redis 做集群共享 L2；库存/扣减不放 L1。
