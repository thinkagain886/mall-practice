# 故障：SkyWalking Agent 下载慢/失败

现象：`scripts/download-skywalking-agent.ps1` 超时或 Permission denied。

处理：

1. 浏览器打开 https://skywalking.apache.org/downloads/ ，下载 **Java Agent 9.7.0**
2. 解压后把目录重命名/拷贝为仓库根下的 `skywalking-agent/`，保证存在：
   `skywalking-agent/skywalking-agent.jar`
3. 覆盖配置：
   `copy config\skywalking\agent.config skywalking-agent\config\agent.config`
4. `docker compose --profile observe up -d`
5. `.\scripts\start-all-traced.ps1` 或 IntelliJ 粘贴 `config/skywalking/idea-vmoptions.txt`

验证：打一笔经 **Gateway:9000** 的请求，UI Topology 出现 `mall-gateway` 为根。
