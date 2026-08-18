# 故障排查手册

Java 进程跑在 Windows 本机时，WSL 的 `top` **看不到**该进程。用 JDK 命令或 Arthas attach 本机 PID。

## 线程池打满

1. 调 `GET http://localhost:8083/fault/thread/pool-full?count=200`
2. 看日志 `seckill queue backlog` / `seckill pool rejected`
3. Prometheus：`thread_pool_queue_size{pool="seckill"}`
4. `jps -l` 找 PID；`jstack PID` 搜 `seckill-thread-`
5. Arthas：`thread -n 10`
6. 恢复：`GET /fault/recover/thread-pool`

## 死锁

1. `GET /fault/thread/deadlock`
2. Arthas：`thread -b`
3. 或 `jstack -l PID` 搜 `deadlock-t`

## CPU

1. `GET /fault/thread/cpu-high`
2. Windows：任务管理器找 `cpu-burn` 线程；或 Process Explorer
3. 若 JVM 在 WSL/Linux：`top -H -p PID` -> `printf '%x\n' TID` -> `jstack PID | grep nid`

## OOM

1. 启动加 `-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=dump/`
2. `GET /fault/oom/heap`
3. MAT / Arthas `heapdump` / `memory`

## 限流对照

压 `/api/order/seckill`：

- Nginx 429/503 + access.log `limit_req`
- Gateway body `code:429`
- Order Sentinel block 日志 `rate_limit`

网关 Nacos / 灰度 / 摘流：[gateway-gray-drain.md](./gateway-gray-drain.md)、[../GATEWAY_DESIGN.md](../GATEWAY_DESIGN.md)。

## Canal 删缓存

`UPDATE mall.goods SET name='x' WHERE id=1;` 后 Redis `goods:detail:1` 应消失。

## SkyWalking 链路不全

1. 确认 OAP：`docker compose --profile observe ps`
2. 确认每个 JVM 都有 `-javaagent` 且 `service_name` 不同
3. **Gateway 必须挂**；只挂 order 时拓扑没有入口根
4. 打一笔经 `9000/api/...` 的请求（不要只打 8083 直连，否则根不在 gateway）
5. UI Topology 等 10～30s 刷新
