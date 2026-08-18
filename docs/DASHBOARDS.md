# 中间件 / 控制台速查

本机浏览器打开（Java 服务在 IDEA，中间件在 Docker）。账号仅练习环境。

## 一键启动

```bash
# 注册配置
docker compose --profile core up -d mysql redis nacos

# 限流控制台
docker compose --profile edge up -d sentinel

# 页面入口
docker compose --profile web up -d nginx

# 可观测（含中间件 exporter）
docker compose --profile observe up -d prometheus grafana mysqld-exporter redis-exporter skywalking-oap skywalking-ui
# RocketMQ 指标另需 mq 已起：
# docker compose --profile mq up -d namesrv broker
# docker compose --profile observe up -d rocketmq-exporter
```

## Dashboard / UI

| 组件 | 地址 | 账号 | Compose profile |
|------|------|------|-----------------|
| **商城页面** | http://localhost/ | — | `web`（Nginx→8082） |
| **Nacos** | http://localhost:8848/nacos | `nacos` / `nacos` | `core` |
| **Sentinel** | http://localhost:8858 | `sentinel` / `sentinel` | `edge` |
| **SkyWalking** | http://localhost:18090 | 一般无需登录 | `observe` |
| **Prometheus** | http://localhost:9090 | — | `observe` |
| **Grafana** | http://localhost:3000 | `admin` / `admin123` | `observe`；看板 **Mall Practice**（应用）/ **Mall Infra**（MySQL Redis RocketMQ） |
| **Canal Admin** | http://localhost:8089 | `admin` / `123456` | `canal`；管 Docker canal-server |

## 业务入口（非 Dashboard）

| 用途 | 地址 |
|------|------|
| 网关 API | http://localhost:9000 （根路径无页面；健康检查 `/actuator/health`） |
| 经 Nginx 的 API | http://localhost/api/... |
| 直连 goods 静态页（无 Nginx） | http://localhost:8082/ |
| user / goods / order / payment | 8081 / 8082 / 8083 / 8084 |
| canal / third-mock | 8085 / 8090 |

## 中间件端口（无 Web UI 或少用）

| 组件 | 端口 | 备注 |
|------|------|------|
| MySQL | **3309**（映射，非 3306） | root / root123，库 `mall` |
| Redis | 6379 | 密码见各服务 yml / Nacos |
| RocketMQ NameServer | 9876 | profile `mq` |
| SkyWalking OAP | 11800 / 12800 | Agent 上报用，不是看 Trace 的 UI |
| Arthas Tunnel（可选） | 7777 | profile `observe` |
| mysqld-exporter | 9104 | Prometheus 抓 MySQL |
| redis-exporter | 9121 | Prometheus 抓 Redis |
| rocketmq-exporter | 5557 | Prometheus 抓 RocketMQ（需 profile `mq`） |

## Nacos 配置提醒

- DataId：`mall-xxx.yaml`（与 `spring.application.name` 对应）
- Group：本练习控制台多为 **`nacos`**（与客户端 `?group=nacos` 一致）
- 命名空间：默认 **public**（ID 为空）
- 样例文件：`config/nacos/`

## 相关文档

- 上手：`docs/GETTING_STARTED.md`
- Nacos：`docs/NACOS.md`
- 网关验收：`docs/GATEWAY_DESIGN.md`

- SkyWalking：`docs/SKYWALKING.md`
