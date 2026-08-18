# JVM 调优说明

推荐直接用脚本（已带 Agent + HeapDump）：

```powershell
.\scripts\download-skywalking-agent.ps1
.\scripts\start-with-skywalking.ps1 -Module mall-order
```

订单服务手写示例（本机）：

```
java -Xms512m -Xmx1g -XX:+UseG1GC -XX:MaxGCPauseMillis=200 ^
  -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=dump/mall-order-oom.hprof ^
  -Xlog:gc*:file=logs/mall-order-gc.log:time,tags,level ^
  -javaagent:skywalking-agent/skywalking-agent.jar ^
  -Dskywalking.agent.service_name=mall-order ^
  -Dskywalking.collector.backend_service=127.0.0.1:11800 ^
  -jar mall-order.jar
```

- 堆：练习 OOM dump，不要盲目加大
- G1：低停顿，秒杀延迟敏感
- 诊断：HeapDump + GC 日志必须开
- 虚拟线程不要用来替代 seckill 有界池
- **链路入口服务 mall-gateway 也必须带同一套 javaagent**，否则拓扑没有根节点
