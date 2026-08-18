# Gateway 设计实践（Nacos + Sentinel + 灰度）

本仓网关练习的定稿说明。与网上「全量笔记」的差异见文末。

## 职责切分

| 能力 | 位置 | 本仓做法 |
|------|------|----------|
| 粗 IP 限流 | Nginx | `limit_req` |
| 入口 API 组 / 用户 QPS | 网关 Sentinel | `seckill_api` / `goods_api` / `user_api`，QPS 见 `mall.gateway.sentinel.*` |
| 业务流控 + 异常比熔断 | Order Sentinel | `seckill:order` |
| 超时 | Gateway httpclient 1s/3s + Feign 1s/3s | 对齐 |
| 重试 | 仅 user/goods 路由 **GET** | 秒杀/支付禁止 |
| 链路 / 日志 | SkyWalking `%tid` + 访问日志 costMs | 不自造业务 TraceId |
| 扩容摘流 | Nacos 心跳下线 + `lb://` | RoundRobin / 灰度 LB |
| 灰度 | metadata `version=gray` + `X-Gray-Flag` | `GrayRoundRobinLoadBalancer` |
| 防绕过 | `X-Internal-Token` | 网关注入，下游校验 |

**不做：** 同时开 `RequestRateLimiter`；网关再挂 Resilience4j 主熔断；Filter 里手写 `SphU.entry`。

## Filter 洋葱（Order）

```
-100 GlobalAuthFilter          JWT → X-User-Id
 -95 InternalTokenGlobalFilter 注入 X-Internal-Token
 -90 GrayMarkGlobalFilter      白名单用户 → X-Gray-Flag=gray
     Route Predicate + StripPrefix
     Retry（仅 GET user/goods）
     Signature（支付路由，默认关）
     Sentinel Gateway 适配器（框架）
     LoadBalancer 选实例
 doFinally 访问日志 path/status/costMs
```

## Nacos：`lb://` 与本地回退

完整逐步配置（IDEA 环境变量、控制台 DataId、各服务 yml 片段）：见 [NACOS.md](./NACOS.md)。

1. 起 Nacos：`docker compose --profile core up -d nacos`
2. 控制台粘贴 [config/nacos/mall-gateway.yaml](../config/nacos/mall-gateway.yaml)（**含 routes**，否则网关无路由）
3. 默认 `NACOS_ENABLED=true`，网关 **不要** profile `local`
4. **无 Nacos**：`NACOS_ENABLED=false` + profile `local`（直连路由在 application-local.yml）

### 验证轮询

1. `mall-goods` 起两个实例：8082 与 `server.port=18082`，均 `NACOS_ENABLED=true`，`NACOS_INSTANCE_VERSION=release`
2. 经网关多次 `GET /api/goods/list`（带 AT）
3. 两实例日志交替出现请求（或 Nacos 控制台看实例）

### 验证摘流

1. IDEA Stop 其中一个 goods 实例
2. 数秒后 Nacos 实例消失 / 不健康
3. 流量只打存活实例（自动摘流 = 注册列表去掉实例）

原理：Nacos 维护实例列表 → Gateway `lb://` → `ReactorLoadBalancer` 选实例 → 下线后列表更新 → 不再选中。

## Sentinel：网关 vs Order

| | 网关 | Order |
|--|------|-------|
| 资源 | API 组路径前缀 | `seckill:order` |
| 流控 | QPS（可配）+ 秒杀按 `X-User-Id` | QPS=50 |
| 熔断 | 不主做；下游超时/5xx 体现在 Trace | 异常比例 0.5 + CPU 0.8 |
| 降级 | HTTP 429 `Result` | Feign FallbackFactory / blockHandler |
| Dashboard | `SENTINEL_DASHBOARD=127.0.0.1:8858`（`edge` profile） | 同左 |

改网关 QPS：改 yml `mall.gateway.sentinel.seckill-qps` 等后重启；或 Dashboard 热改（练习对照）。

压测入口：`http://localhost:9000/api/order/seckill` → 先网关 429，再 Order busy。

## 灰度发布演练

**摘流 ≠ 灰度。** 摘流=实例从注册中心消失；灰度=带标流量进 `version=gray` 实例。

1. 停旧实例（摘流）或保留 release
2. 新实例：`NACOS_ENABLED=true`，`NACOS_INSTANCE_VERSION=gray`，换端口
3. 网关：`MALL_GRAY_USER_IDS=<你的 userId>`（登录后 JWT 解析出的雪花 id）
4. 白名单用户请求头会被打 `X-Gray-Flag=gray`，LB 只选 gray 实例
5. 普通用户只打 release；无 gray 实例时默认 `fallback-to-release=true`

关闭灰度 LB：`MALL_GRAY_ENABLED=false`（退回框架默认轮询，仍受 Nacos 列表影响）。

## 内部票

- 网关默认注入 `X-Internal-Token`
- 下游 `InternalTokenFilter` 校验；静态页 /actuator 放行
- Order→Goods Feign、Payment→Mock RestClient 会自动带票
- 直连 `8082/goods/1` 无票 → 403（练习防绕过）。第 1 天可设 `MALL_INTERNAL_TOKEN_ENABLED=false`，或请求头带上同一 token
- 关闭：`MALL_INTERNAL_TOKEN_ENABLED=false`（网关与下游一致）

## 支付签名 Filter（可选）

`MALL_GATEWAY_SIGNATURE_ENABLED=true` 时，`/api/pay/**` 校验头 `X-Sign = MD5(path + secret)`（仅演示路由级 GatewayFilter）。

## 与常见笔记的差异

1. 限流用 **Sentinel 网关适配**，不用 Redis `RequestRateLimiter` 双开
2. 链路用 **SkyWalking Agent**，不用自造 UUID TraceId
3. 熔断主战场在 **Order Sentinel**，网关侧超时 + 429，不叠 Resilience4j
4. 默认 `lb://`，用 **profile=local** 回退直连，而不是永远写死 localhost

## 验收清单

前置：Nacos / Redis / MySQL 已起；控制台 Group=`nacos` 已贴 `mall-gateway.yaml`；Gateway **不要** profile `local`；页面用 **http://localhost/**（Nginx:80），API 也可用 `http://localhost:9000/api/...`。

| # | 验什么 | 怎么做 | 通过标准 |
|---|--------|--------|----------|
| 1 | Nacos 配置拉到 | 看 Gateway 启动日志 | `Load config[dataId=mall-gateway.yaml, group=nacos] success` |
| 2 | 网关活着 | `GET http://localhost:9000/actuator/health` | `UP`（根路径 `/` 404 正常，没有静态页） |
| 3 | 页面入口 | 浏览器 `http://localhost/` | 商城页（Nginx→8082）；接口走 `/api` |
| 4 | 鉴权 | 无 Token `GET /api/goods/...`；登录后再带 `Authorization: Bearer` | 先 401，后 200 |
| 5 | 内部票 | 直连 `http://localhost:8082/goods/1`（无 `X-Internal-Token`） | 403；经网关则 200 |
| 6 | 轮询 | goods 8082 + 18082 都 `NACOS_INSTANCE_VERSION=release`，循环 `GET /api/goods/list` | 两实例日志交替 |
| 7 | 摘流 | Stop 其中一个 goods | 数秒后 Nacos 实例消失，流量只打存活实例 |
| 8 | 灰度 | 一实例 gray（18082 + `NACOS_INSTANCE_VERSION=gray`），Nacos `gray.user-ids` 填登录 userId，**重启网关** | 该用户只进 gray；其它用户进 release |
| 9 | Sentinel | `docker compose --profile edge up -d sentinel`；登录后压 `POST /api/order/seckill` | 先网关 **429**；Dashboard http://localhost:8858 出现 `mall-gateway` |
| 10 | 注册 | Nacos 服务列表 | 有 `mall-gateway` 及下游 |

灰度/摘流逐步操作：[runbooks/gateway-gray-drain.md](./runbooks/gateway-gray-drain.md)。

## 相关代码

- [GlobalAuthFilter](../mall-gateway/src/main/java/com/mall/gateway/filter/GlobalAuthFilter.java)
- [SentinelGatewayConfig](../mall-gateway/src/main/java/com/mall/gateway/sentinel/SentinelGatewayConfig.java)
- [GrayRoundRobinLoadBalancer](../mall-gateway/src/main/java/com/mall/gateway/lb/GrayRoundRobinLoadBalancer.java)
- [InternalTokenFilter](../mall-common/src/main/java/com/mall/common/config/InternalTokenFilter.java)
