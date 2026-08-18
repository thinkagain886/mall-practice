# Mock 故障场景

| 接口 | 用途 |
|------|------|
| POST /mock/wxpay/transactions/native | 10%失败 5%慢3s |
| POST /mock/wxpay/simulate/notify | 回调业务 notifyUrl |
| GET /mock/logistics/slow | 2-8s 慢调用 |
| GET /mock/fault/slow-response?seconds=5 | 指定慢 |
| GET /mock/fault/random-error?rate=0.5 | 指定错误率 |
| GET /fault/goods/detail-error?rate=0.3（goods:8082） | 商品详情约 30% HTTP 500；rate=0 关闭 |
| GET /fault/thread/pool-full（order:8083） | 打满秒杀池 |
| GET /fault/thread/deadlock | 死锁 |
| GET /fault/oom/heap | 堆 OOM |
