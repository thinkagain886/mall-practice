# mall-practice

电商秒杀全链路演练场。中间件 Docker，Java 服务本机启动。

**第一次跑请看 [docs/GETTING_STARTED.md](docs/GETTING_STARTED.md)**（按天开 profile，不要一次全起）。

## 版本

Spring Boot 3.5.4 + Spring Cloud 2025.0.0 + Spring Cloud Alibaba 2025.0.0.0 + Java 21

## 启动中间件（不要一次全开）

```bash
docker compose --profile core up -d
docker compose --profile edge up -d
docker compose --profile mq up -d
docker compose --profile observe up -d
docker compose --profile canal up -d
```

## 启动应用顺序

mall-user -> mall-goods -> mall-third-mock -> mall-order -> mall-payment -> mall-gateway -> mall-canal

Nacos 未就绪时 `fail-fast: false`，但 Gateway 的 `lb://` 仍需要注册中心。

## 入口

- Nginx http://localhost/api/...
- Gateway 直连 http://localhost:9000/api/...
- 种子秒杀商品 goodsId=1，活动时间已开始

## SkyWalking（链路从 Gateway 起）

```powershell
docker compose --profile observe up -d
powershell -ExecutionPolicy Bypass -File .\scripts\download-skywalking-agent.ps1
powershell -ExecutionPolicy Bypass -File .\scripts\start-all-traced.ps1
```

UI：http://localhost:18090  
**P99 大盘看 Grafana；跨服务定位看 SkyWalking。** 详见 docs/SKYWALKING.md

## 文档

- docs/ARCHITECTURE.md
- docs/SKYWALKING.md
- docs/runbooks/README.md
- docs/验收清单.md
- docs/面试话术整理.md
