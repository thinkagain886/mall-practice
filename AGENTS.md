# Mall-Practice

电商秒杀全链路演练场。Java 服务跑本机 JVM，中间件 Docker Compose（按 profile 启动）。

## 钉死版本

- Java 21 / Spring Boot 3.5.4 / Spring Cloud 2025.0.0 / Spring Cloud Alibaba 2025.0.0.0

## 当前切片

实现中：全切片一次性落地后，按 docs/runbooks 做故障演练。

## 端口

控制台 URL / 账号速查：**[docs/DASHBOARDS.md](docs/DASHBOARDS.md)**（Nacos / Sentinel / SkyWalking / Prometheus / Grafana）。

| 组件 | 端口 |
|------|------|
| MySQL (Docker→宿主机) | 3309 |
| Redis | 6379 |
| Nginx | 80 |
| Gateway | 9000 |
| user/goods/order/payment | 8081-8084 |
| canal actuator | 8085 |
| third-mock | 8090 |
| Nacos | 8848 |
| Sentinel Dashboard | 8858 |
| SkyWalking UI | 18090 |
| SkyWalking OAP | 11800 / 12800 |
| Prometheus | 9090 |
| Grafana | 3000 |

## SkyWalking

链路根：`mall-gateway`；下游 user/goods/order/payment/mock 均需 Agent。  
脚本：`scripts/download-skywalking-agent.ps1`、`scripts/start-all-traced.ps1`。  
日志：`[%tid]`（与 UI 同源）；自定义池用 `TraceContextThreadPoolExecutor`。不上 TLog。  
P99 盯盘用 Prometheus/Grafana；Trace 用 SkyWalking。详见 `docs/SKYWALKING.md`。

网关 Nacos / Sentinel / 灰度：`docs/GATEWAY_DESIGN.md`。

## Redis key

见 `com.mall.common.constant.RedisKeys`。

## 对话模板

执行切片 N，对照 docs/ARCHITECTURE.md，不要提前写切片 N+1 的业务。
