# 复制到 Nacos 控制台（必须先贴再启服务）

## 模型：本地只连 Nacos，业务全在 Nacos

| 本地 `application.yml` | Nacos `mall-xxx.yaml` |
|------------------------|------------------------|
| `spring.application.name`、端口、连 Nacos | MySQL、Redis、MQ、路由、JWT、限流、促销… |
| `application-local.yml` | 仅 `NACOS_ENABLED=false` + profile=`local` 时用 |

**启动前**把 `config/nacos/` 下每个文件贴到控制台（DataId=文件名，Group=`nacos`，格式 YAML）。  
（本机练习控制台 Group 用的是 `nacos`，与网关 `?group=nacos` 对齐。）  
没贴就启服务 → 没有数据源/路由，会起不来或 404。  
**注意：** Nacos 用嵌入式库；若 `docker compose up` 重建了容器且未挂 `nacos-data` 卷，配置会清空，需重新贴。

---

## DataId 清单（全文复制对应文件）

| DataId | 文件 |
|--------|------|
| `mall-user.yaml` | [mall-user.yaml](./mall-user.yaml) |
| `mall-goods.yaml` | [mall-goods.yaml](./mall-goods.yaml) |
| `mall-order.yaml` | [mall-order.yaml](./mall-order.yaml) |
| `mall-payment.yaml` | [mall-payment.yaml](./mall-payment.yaml) |
| `mall-gateway.yaml` | [mall-gateway.yaml](./mall-gateway.yaml) |
| `mall-third-mock.yaml` | [mall-third-mock.yaml](./mall-third-mock.yaml) |
| `mall-canal.yaml` | [mall-canal.yaml](./mall-canal.yaml) |

操作：http://localhost:8848/nacos → 配置管理 → + → 粘贴 → 发布。

---

## 注意

1. **密码在 Nacos 明文**：练习 OK；生产用加密/密钥托管。  
2. 第二实例换端口：IDEA 设 `SERVER_PORT=18082`（覆盖 Nacos 里的 `server.port`）。  
3. 离线：`NACOS_ENABLED=false` + Active profiles=`local`。  
4. 改库地址/限流：改 Nacos 发布；多数项需**重启**对应服务（`promotion` 可热更）。
