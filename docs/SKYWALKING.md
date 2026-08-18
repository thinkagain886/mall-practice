# SkyWalking 接入说明（Mall-Practice）

## 策略（本仓库采用）

| 项 | 做法 |
|----|------|
| 链路 / 拓扑 | **SkyWalking Java Agent**（跨服务靠 `sw8` 自动透传） |
| 日志里的 TraceId | logback **`%tid`**（与 UI 同源）；旁路保留业务 **`%X{traceId}`**（`X-Trace-Id`） |
| 自定义线程池 | `TraceContextThreadPoolExecutor` + toolkit `RunnableWrapper` |
| **不上 TLog** | 避免双套自动增强 |

未挂 Agent 时：`%tid` 为 `N/A`，服务仍可正常启动；业务 `X-Trace-Id` 照常可用。

## 目标拓扑

```
Client → Nginx(无 Java Agent) → mall-gateway(Agent, 链路根)
                                      ├→ mall-user
                                      ├→ mall-goods
                                      ├→ mall-order → mall-goods (Feign)
                                      └→ mall-payment → mall-third-mock
```

- **入口根 Span：mall-gateway**（必须挂 Agent）
- **下游服务都要挂**，否则拓扑断、看不到 Feign/HTTP 下游
- Nginx 不挂 Java Agent；看 Nginx 用 access 日志 `$request_time`

## 指标 vs 链路（别混用）

| 诉求 | 工具 |
|------|------|
| 服务/接口 P99 曲线、SLO、Grafana 告警 | **Prometheus**（Micrometer histogram） |
| 一次请求慢在哪一跳、服务拓扑 | **SkyWalking** Trace / Topology |
| 日志 grep 同一次请求 | 控制台 / 以后 ES：搜 **`[%tid]`** |
| 秒杀成功数、线程池队列、缓存命中 | **Prometheus 业务指标** |

## 一键步骤

```powershell
# 1. 观测中间件（OAP 11800 + UI 18090）
docker compose --profile observe up -d skywalking-oap skywalking-ui

# 2. 下载 Agent（约几十 MB，与 OAP 9.7.0 对齐）
powershell -ExecutionPolicy Bypass -File .\scripts\download-skywalking-agent.ps1

# 3. 按顺序开窗口启动（gateway 最后）
powershell -ExecutionPolicy Bypass -File .\scripts\start-all-traced.ps1

# 或单个服务
.\scripts\start-with-skywalking.ps1 -Module mall-gateway
```

UI：http://localhost:18090  

验证：

1. 经 **http://localhost/** 或 Gateway `9000` 登录 → 打业务接口  
2. 控制台日志应出现 `[TID:xxx.yyy.zzz]` 形式的 `%tid`（未挂 Agent 则为 `TID: N/A`）  
3. SkyWalking **Topology** 应看到 `mall-gateway → …`

## IntelliJ

见 [config/skywalking/idea-vmoptions.txt](../config/skywalking/idea-vmoptions.txt)，每个要观测的模块 Run Configuration → VM options 贴对应三行。

**日常练习（第 1～2 天）可不挂 Agent**；要看拓扑/日志 tid 时再贴。

## 代码里相关位置

- `mall-common/src/main/resources/logback-spring.xml`：`%tid` + `%X{traceId}`
- `mall-common/.../TraceContextThreadPoolExecutor`：秒杀池跨线程
- `mall-common/.../TraceIdFilter`：业务 `X-Trace-Id` → MDC
- toolkit 依赖：`apm-toolkit-logback-1.x`、`apm-toolkit-trace`（**9.6.0**，与 Agent **9.7.0** 搭配）

## Agent 目录

`skywalking-agent/` 由脚本下载，已加入 `.gitignore`，勿提交。
覆盖配置：`config/skywalking/agent.config` → 下载后复制到 agent 的 `config/agent.config`。
