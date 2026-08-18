# Canal 练习（官方 Server 直出 RocketMQ）

页面：http://localhost:8090/canal-lab.html

生产更常见：**Canal Server 自己当 MQ 生产者**，业务只订 Topic。  
本练习已改成这条链路，**不必启动 CanalApplication**。

```
mall-test UPDATE goods/user
  → MySQL binlog
  → Docker canal-server（serverMode=rocketmq）
  → Topic canal-binlog（flat JSON）
  → mall-test mall-test-canal-lab-group DEL Redis
```

订表：`mall.goods`、`mall.user`（`instance.properties` 里写成 `mall.goods,mall.user`，**不要** `mall\\.goods`，Docker env 会把转义加倍，位点走了但 Topic 没消息）。  
缓存：`goods:detail:{id}`、`user:info:{id}`（goods 还会顺带映射 `seckill:stock:{id}`）。

---

## Docker 部署 canal-server

必须带上 mysql + RocketMQ（compose 里 canal-server 依赖它们）：

```powershell
docker compose --profile core --profile mq --profile canal up -d
```

只开 `--profile canal` 时，mysql / namesrv / broker 也会起来（已写入 canal profile）。

配置挂载：`config/canal/canal.properties`、`config/canal/example/instance.properties`（镜像默认仍是 `tcp` + Topic `example`，只靠 env 位点会走、消息可能发不出去）。

Broker 对外 IP 用 `host.docker.internal`，让 **容器内 canal-server** 和 **宿主机 mall-test** 都能连 Broker。改 conf 后重建：

```powershell
docker compose --profile mq --profile canal up -d --force-recreate canal-server
```

检查：

```powershell
docker ps --filter "name=canal"
docker exec mall-practice-canal-server-1 sh -c "grep serverMode /home/admin/canal-server/conf/canal.properties"
docker exec mall-practice-canal-server-1 sh -c "tail -40 /home/admin/canal-server/logs/example/example.log"
```

`canal.properties` 应为 `canal.serverMode = rocketMQ`；example 日志有连上 MySQL dump。RocketMQ 应出现 Topic `canal-binlog`。

---

## Canal Admin（管理 canal-server）

控制台：http://localhost:8089  账号 **admin / 123456**（前端要求密码至少 6 位，不能用 admin）

和 Server 的关系：已打开 **`canal.admin.manager=canal-admin:8089`**，且 **`canal.auto.scan=true`**。单机模式下后台「停止 Instance / 修改配置」**只写 `canal_manager` 库**，canal-server 每 5 秒来拉一次：`status=0` 就停 dump，配置 md5 变了就 reload。本地 `config/canal/*.properties` 会被拉下来的内容覆盖。

节点 ip=`canal-server`。订表/Topic 以 **Instance 管理 → example** 为准。

**不要点「停止 Server」**：那是停整个 Canal 进程（binlog dump / MQ 全停）。Docker 容器还在，但监听没了；后台再点「启动」经常起不来，要用：

```powershell
docker compose --profile canal up -d --force-recreate canal-server
```

**停 Instance**：点 Instance 列表的停止即可，等几秒，日志应有 `stop CannalInstance`。不要点 Server 那一排的停止。

**改订表**：Instance `example` 改 `filter.regex` →「修改」，等约 5 秒看日志 `init table filter`。不必停 Server。不要看仓库里的 `instance.properties`（manager 以库为准）。练习页消费者仍写死 `goods`/`user`：Canal 若没滤掉，MQ 里还有 goods 时页面照样会删缓存。

Server 配置页不要保存官方模板（`serverMode=tcp`、`127.0.0.1:9876`），会盖掉 rocketMQ。

```powershell
docker compose --profile canal up -d canal-admin canal-server
```

库表由 `canal-db-init` 导入 `sql/canal_manager.sql`（已有 MySQL 数据卷时不会跑 `init.sql`，所以单独导一次）。

```powershell
docker compose --profile canal up -d canal-db-init canal-admin canal-server
```


---

## 本机进程

只起 **TestApplication（8090）**。mall-canal 默认 `canal.tcp-client.enabled=false`，与官方 MQ 模式不再抢 TCP。

---

## 操作

1. goods：种缓存 → 只改库 → 看 `goods:detail:1` 消失  
2. user：种缓存 → 只改库（version+1）→ 看 `user:info:10001` 消失  
3. `GET /test/canal/lab/events` 应有官方 JSON 解析后的 table/type

---

## 和「TCP + 自研 mall-canal」的区别

| | 现在（官方 MQ） | 以前（TCP） |
|--|-----------------|-------------|
| 谁发 MQ | canal-server 黑盒 | mall-canal 自己 convertAndSend |
| 消息体 | Canal flat JSON | `CacheDeleteMsg` |
| 要不要 8085 | 练习不需要 | 必须 |

消息格式不是业务 Record，mall-test 用 `CanalFlatMessage` 解析。
