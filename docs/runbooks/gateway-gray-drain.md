# 演练：网关灰度与摘流

前置：Nacos 已起，相关 JVM `NACOS_ENABLED=true`，网关不要用 `local` profile。

## A. 摘流（发布下线）

1. Nacos 控制台确认 `mall-goods` 有实例
2. IDEA Stop 该实例
3. 等待心跳超时（约数秒～十几秒）
4. 控制台实例消失；经网关的商品请求仍 200（若还有其它实例）或失败（仅一实例时）

结论：**摘流 = 注册中心去掉实例，LB 不再选择。**

## B. 轮询（扩容）

1. 实例 A：`server.port=8082`，`NACOS_INSTANCE_VERSION=release`
2. 实例 B：`server.port=18082`，同样 release，再启一个 GoodsApplication
3. 登录后循环请求 `GET http://localhost:9000/api/goods/list`
4. 两实例日志应交替命中（默认 RoundRobin / 灰度关闭后的框架行为；灰度开启时 release 组内同样轮询）

## C. 灰度试探

1. 保留 release 实例（8082）
2. 再启 gray：`server.port=18082`，`NACOS_INSTANCE_VERSION=gray`
3. 查登录用户 id（`GET /api/user/info` 或库表），设网关环境变量：  
   `MALL_GRAY_USER_IDS=<userId>`
4. **重启网关**使白名单生效
5. 该用户请求只进 gray；其它用户进 release
6. 停 gray → 白名单用户在 `fallback-to-release=true` 时回落 release

结论：**灰度 = 流量标 + 实例 metadata，不是摘流本身。** 标准发布节奏：先摘旧流量（或保留双轨）→ 起 gray 小流量 → 观察 Trace/日志 → 全量 release。
