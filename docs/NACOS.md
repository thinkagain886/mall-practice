# Nacos 怎么配（Mall-Practice）

Nacos 已起：http://localhost:8848/nacos （`nacos` / `nacos`）

**默认已打开：** 各服务 `NACOS_ENABLED` 默认 `true`。  
本地 `application.yml` **只保留连 Nacos**；MySQL/Redis/路由等在控制台 DataId（见 [config/nacos/](../config/nacos/README.md)）。  
**启动前必须先把对应 yaml 贴进 Nacos**，否则没有数据源/路由。  
关 Nacos：`NACOS_ENABLED=false` + profile `local`。

分两块：

1. **注册发现**：默认开，网关 `lb://`  
2. **配置中心**：默认开，拉 `mall-xxx.yaml`（库、Redis、业务全在里面）

---

## 一、IDEA 每个服务怎么开 Nacos

默认不用再配环境变量（已是 `true`）。若要显式写：

```text
NACOS_ENABLED=true;NACOS_ADDR=127.0.0.1:8848
```

关掉时：

```text
NACOS_ENABLED=false
```

| 启动类 | 端口 | 额外说明 |
|--------|------|----------|
| UserApplication | 8081 | 默认连 Nacos |
| GoodsApplication | 8082 | 灰度第二实例：`SERVER_PORT=18082` + `NACOS_INSTANCE_VERSION=gray` |
| OrderApplication | 8083 | 可读控制台 `mall-order.yaml` |
| PaymentApplication | 8084 | 同上 |
| ThirdMockApplication | 8090 | 同上 |
| GatewayApplication | 9000 | **不要**勾选 `local`；无 Nacos 时才 `NACOS_ENABLED=false` + profile=`local` |
| CanalApplication | 8085 | 可选 |

启动顺序建议：user → goods → order → payment → mock → **最后 gateway**。

控制台 **服务管理 → 服务列表** 应看到：`mall-user`、`mall-goods`、`mall-order`、`mall-payment`、`mall-third-mock`、`mall-gateway`。

---

## 二、本地 vs Nacos 分家

本地只留「能连上 Nacos」；库/Redis/路由等全文在 [config/nacos/](../config/nacos/README.md)。

```yaml
# 本地 application.yml 骨架（各服务已写好）
server.port: 808x
spring.application.name: mall-xxx
spring.config.import: optional:nacos:${spring.application.name}.yaml
spring.cloud.nacos.discovery/config.enabled: ${NACOS_ENABLED:true}
spring.cloud.nacos.*.server-addr: ${NACOS_ADDR:127.0.0.1:8848}
```

离线：`NACOS_ENABLED=false` + profile `local`（`application-local.yml` 里有直连库/Redis/路由）。

---

## 三、Nacos 控制台要建的配置（粘贴样例）

路径：配置管理 → 配置列表 → **+**

本地 `application.yml` **不会作废**（端口/库/Redis 仍在本地）；Nacos 只覆盖热更字段。样例目录：[config/nacos/](../config/nacos/README.md)。

| DataId | Group | 文件样例 |
|--------|-------|----------|
| `mall-order.yaml` | `DEFAULT_GROUP` | [mall-order.yaml](../config/nacos/mall-order.yaml) |
| `mall-payment.yaml` | `DEFAULT_GROUP` | [mall-payment.yaml](../config/nacos/mall-payment.yaml) |
| `mall-user.yaml` | `DEFAULT_GROUP` | [mall-user.yaml](../config/nacos/mall-user.yaml) |
| `mall-goods.yaml` | `DEFAULT_GROUP` | [mall-goods.yaml](../config/nacos/mall-goods.yaml) |
| `mall-gateway.yaml` | `DEFAULT_GROUP` | [mall-gateway.yaml](../config/nacos/mall-gateway.yaml) |
| `mall-third-mock.yaml` | `DEFAULT_GROUP` | [mall-third-mock.yaml](../config/nacos/mall-third-mock.yaml) |

创建时：命名空间 public、格式 YAML、打开样例全文粘贴 → 发布。最少建 `mall-order.yaml` 即可练折扣热更。

改 `mall-order.yaml` 里 `reduce` 后点发布，Order **不用重启** 再下一单看折扣。

---

## 四、灰度相关环境变量（可选）

| 变量 | 用在 | 含义 |
|------|------|------|
| `NACOS_INSTANCE_VERSION=release` | 正式实例 | 默认 |
| `NACOS_INSTANCE_VERSION=gray` | 金丝雀实例 | metadata.version=gray |
| `MALL_GRAY_USER_IDS=123456789` | **仅网关** | 这些 userId 走 gray |
| `MALL_GRAY_ENABLED=true` | 网关 | 默认开 |

演练步骤：[runbooks/gateway-gray-drain.md](./runbooks/gateway-gray-drain.md)

---

## 五、一键对照：开 / 关

| 目标 | 做法 |
|------|------|
| 全开发现 | 所有服务 + 网关 `NACOS_ENABLED=true`，网关去掉 `local` |
| 关发现回直连 | `NACOS_ENABLED=false`，网关 Active profiles=`local` |
| 只练热配置 | Order `NACOS_ENABLED=true` + 控制台 `mall-order.yaml`（网关仍可 local） |

---

## 六、常见问题

1. **网关 503 / Unable to find instance**  
   下游没注册，或网关还在用 `local`，或名字不是 `mall-goods` 等。

2. **控制台没有服务**  
   服务没设 `NACOS_ENABLED=true`，或 Nacos 容器没起。

3. **改了 yaml 不生效**  
   DataId 必须是 `mall-order.yaml`（带后缀）；Group 默认；Order 已 `import optional:nacos:...`。
