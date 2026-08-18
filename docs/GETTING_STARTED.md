# 如何循序渐进跑起来

原则：**中间件用 Docker（按 profile 开），Java 服务用 IDEA 本机启动。**  
不要一次 `compose up` 全开，也不要第一天就挂 SkyWalking。

## 0. 环境与端口

需要：

- JDK 21
- Maven 3.9+
- Docker Desktop 已启动
- 本机尽量空出：`3309 / 6379 / 8848 / 9000 / 8081-8085 / 8089 / 8090`（Docker MySQL 映射 **3309**，避免和本机 mysqld 的 3306 冲突）

先编译一次：

```powershell
cd E:\Working\WorkProject\IntelliJ_IDEA\mall-practice
mvn -DskipTests compile
```

### 本地已有镜像怎么复用

`docker compose` **按镜像名:tag 匹配**，tag 一致就会直接用本地层，不会重新下。

本仓库用的 tag：

| profile | 镜像 |
|---------|------|
| core | `mysql:8.0` `redis:7.4.2` `nacos/nacos-server:v2.4.3` |
| edge | `bladex/sentinel-dashboard:1.8.8` |
| mq | `apache/rocketmq:5.3.1` |
| observe | `prom/prometheus:v2.54.1` `grafana/grafana:11.2.2` `apache/skywalking-oap-server:9.7.0` `apache/skywalking-ui:9.7.0` |
| canal | `canal/canal-server:v1.1.7`；Admin 用 `docker.1ms.run/canal/canal-admin:v1.1.7`（Hub 太慢） |

查看本机已有：

```powershell
docker images
```

- 已有 **同名同 tag**：直接 `compose up`，会复用。
- 只有 `mysql:8.0` / `redis:7` 这类近邻 tag：**不要改 compose 去凑**（binlog、密码、初始化脚本可能对不上）。让 compose 再拉指定 tag，磁盘上仍共享很多层。
- 本机 **3306/6379 已被别的容器占用**：先停冲突容器，或改本仓库端口映射（同时改各服务 `application.yml`）。

账号（写死在 compose / yml，仅练习用）：

- MySQL：`root / root123`，库 `mall`
- Redis：密码 `redis123`
- Nacos：默认 `nacos / nacos`，控制台 http://localhost:8848/nacos
- Grafana：`admin / admin123`

---

## 第 1 天：core + User + Goods（能登录、能看商品）

### 1.1 只起核心中间件

```powershell
docker compose --profile core up -d mysql redis
docker compose --profile core ps
```

等到 MySQL healthy。首次空卷会执行 `sql/init.sql`（有秒杀商品 `goodsId=1`）。Nacos 有镜像后再 `up -d nacos`。

若 3309 起不来：`docker logs <mysql容器>`。数据卷坏了再考虑 `docker compose --profile core down`（**不要轻易 `-v`**，会清空库）。

### 1.2 IDEA 启动两个服务

各模块主类：

- `com.mall.user.UserApplication`（8081）
- `com.mall.goods.GoodsApplication`（8082）

Working directory 用模块目录或仓库根均可。默认 **`NACOS_ENABLED=true`**（要连本机已启动的 Nacos）。不想用 Nacos 时设 `NACOS_ENABLED=false`。

浏览器打开商城：`http://localhost:8082/`。未登录会进登录页；登录后默认商品列表。第 1 天入口选「直连」。

验证：

```http
GET http://localhost:8081/actuator/health
GET http://localhost:8082/actuator/health
GET http://localhost:8082/goods/1
X-Internal-Token: mall-practice-internal-token
GET http://localhost:8082/goods/1
X-Internal-Token: mall-practice-internal-token
```

（内部票默认开启；也可设 `MALL_INTERNAL_TOKEN_ENABLED=false` 再直连。）

第二次详情应打日志 **`goods L1 hit`**（Caffeine）。再调：

```http
GET http://localhost:8082/fault/goods/l1-evict?goodsId=1
```

应看到 **`goods L2 hit`**。

**学什么：** Redis 密码、Caffeine+Redis 分层、空值防穿透、Actuator。

---

## 第 2 天：Gateway（统一入口、AT + RT）

**默认已开 Nacos**（`NACOS_ENABLED` 默认 `true`）：网关走 `lb://mall-*`，**不要**勾选 Active profiles=`local`。  
**关掉 Nacos：** 各服务 `NACOS_ENABLED=false`，网关再加 Active profiles=`local` 直连 808x。详见 [NACOS.md](./NACOS.md)。

```powershell
docker compose --profile web up -d nginx
# 可选：docker compose --profile core up -d nacos
# 可选：docker compose --profile edge up -d sentinel
```

IDEA：`GatewayApplication`（9000），User / Goods 保持运行。

下游默认校验 `X-Internal-Token`（网关注入）。第 1 天若仍要直连 `8082/goods/1`，加请求头  
`X-Internal-Token: mall-practice-internal-token`，或临时 `MALL_INTERNAL_TOKEN_ENABLED=false`。

浏览器走生产入口：**http://localhost/** （80 → 静态页 8082，`/api` → 网关 9000，同源无 CORS）。

登录发 **短 Access Token（15 分钟 JWT）** + **长 Refresh Token（7 天，Redis）**。业务请求只带 AT；AT 过期网关 401，商城页会 **静默** `POST /api/user/refresh` 再重试，不跳登录。没有 RT 才会进登录页。登出/再登录会作废旧 RT。

或 `test/api-test.http` 仍可直打 9000。

1. `POST /api/user/register`
2. `POST /api/user/login` 拿到 `accessToken` / `refreshToken`
3. `GET /api/goods/seckill/1` + `Authorization: Bearer <accessToken>`
4. 故意坏 AT → 网关 **401**；用 RT 调 `/api/user/refresh` 应拿到新 AT

**学什么：** 全局鉴权 Filter、内部票、（可选）Nacos 轮询；灰度见 [runbooks/gateway-gray-drain.md](./runbooks/gateway-gray-drain.md)。

---

## 第 3 天：Order + Mock（秒杀主路径）

先 **可以不启 RocketMQ**：下单时发 MQ 失败会打 warn，订单仍可能落库。要练延迟关单再开 mq。

IDEA：

- `com.mall.mock.ThirdMockApplication`（8090）
- `com.mall.order.OrderApplication`（8083）

登录后：

```http
POST http://localhost:9000/api/order/seckill
Authorization: Bearer {{token}}
{"goodsId":1}
```

**学什么：** 校验链、线程池 `seckill-thread-`、Feign 扣库存 Lua、Sentinel。

故障（直连 order，无需 token）：

```http
GET http://localhost:8083/fault/thread/pool-full?count=200
GET http://localhost:8083/actuator/prometheus
```

搜 `thread_pool_queue_size`。再用 `jps -l` + `jstack <pid>` 找 `seckill-thread-`。

---

## 第 4 天：RocketMQ + Payment（支付闭环）

```powershell
docker compose --profile mq up -d
```

NameServer `9876` 起来后 **重启 mall-order / payment**，并把 Goods 的 `MALL_MQ_ENABLED=true`（或 yml 里 `mall.mq.enabled=true`）后重启，否则 Canal 删缓存时本机 Caffeine L1 不会失效。

IDEA：`com.mall.payment.PaymentApplication`（8084）。

流程：秒杀拿到 `orderNo` → `POST /api/pay/create` → 把返回的 `payNo` 填进 mock 回调：

```http
POST http://localhost:8090/mock/wxpay/simulate/notify?payNo=REPLACE&notifyUrl=http://127.0.0.1:8084/pay/notify/wx
```

再查订单 `status` 应变为已支付。

**学什么：** 回调三层幂等、补偿任务、MQ 幂等 key。

---

## 第 5 天：限流对照 + 热配置

压测只打一个入口：`http://localhost:9000/api/order/seckill`。

对照两层：

| 层 | 现象 |
|----|------|
| Gateway Sentinel | body `code:429`（API 组 / 用户 QPS，见 `mall.gateway.sentinel`） |
| Order Sentinel | 日志 / 业务码繁忙；异常比熔断 + Feign 降级 |

Nacos 里建 `mall-order.yaml`，改 `promotion.rules[0].params.reduce`，**不重启** order，再下一单看折扣（`@RefreshScope`）。

网关 Nacos/`lb://`/灰度完整说明：[GATEWAY_DESIGN.md](./GATEWAY_DESIGN.md)。

---

## 第 6 天：Canal 删缓存

官方 **canal-server** 直出 RocketMQ（`serverMode=rocketmq`，Topic `canal-binlog`）。练习页：`http://localhost:8090/canal-lab.html`（mall-test）。Canal Admin：`http://localhost:8089`（admin / 123456）。

```powershell
docker compose --profile core --profile mq --profile canal up -d
```

不必启动 `CanalApplication`。先种 Redis 缓存，再 `UPDATE goods/user`，几秒后 Key 应被 mall-test 消费者删除。

详见 [mall-test/CANAL.md](../mall-test/CANAL.md)。

---

## 第 7 天：观测 + JVM（最后加）

```powershell
docker compose --profile observe up -d
powershell -ExecutionPolicy Bypass -File .\scripts\download-skywalking-agent.ps1
```

- Prometheus http://localhost:9090
- Grafana http://localhost:3000
- SkyWalking http://localhost:18090（OAP 11800）

日志 pattern 已含 **`[%tid]`**（与 UI Trace 同源）+ 业务 **`[%X{traceId}]`**。未挂 Agent 时 tid 为 `N/A`。

Java **要看拓扑时必须挂 Agent**（不要用无 Agent 的旧进程）：

- 脚本：`.\scripts\start-all-traced.ps1` 或 `.\scripts\start-with-skywalking.ps1 -Module mall-gateway`
- 或 IDEA VM options：`config/skywalking/idea-vmoptions.txt`

流量走 **http://localhost/** 或 Gateway `9000`，拓扑根才是 `mall-gateway`。详见 [SKYWALKING.md](./SKYWALKING.md)。

**P99 看 Grafana；慢在哪一跳看 SkyWalking Trace；日志 grep 用 tid。不上 TLog。**

OOM/死锁：`docs/runbooks/README.md`。Java 在 Windows 上时，WSL `top` 看不到该进程。

---

## 推荐每天 IDEA 启动清单

| 阶段 | Docker profile | IDEA 主类 |
|------|----------------|-----------|
| 1 | `core` | user, goods |
| 2 | + `edge` | + gateway |
| 3 | 同上 | + mock, order |
| 4 | + `mq` | + payment，重启 order |
| 6 | + `canal` | + canal |
| 7 | + `observe` | 带 Agent 重启入口服务 |

停某组：`docker compose --profile observe stop`（不要 `down -v`）。

完整勾选见 [验收清单.md](./验收清单.md)，以「能注入故障 + 能看见」为准，不以接口 200 为准。
