# JVM 故障排查实战（mall-test）

用 HTTP 主动制造 4 类典型故障，再用 JDK 命令 + Arthas 定位。  
进程：`mall-test`（端口 **8090**）。练习页：http://localhost:8090/jvm-lab.html  
Swagger：http://localhost:8090/swagger-ui.html → JVM故障-*

> 本模块与 `mall-order` 的 `/fault/**`（秒杀线程池）是两套入口。这里专门练 JVM / Arthas。

---

## 0. 准备

### 0.1 环境差异总览（Windows 本机 vs Docker 容器 vs Linux）

mall-practice 的部署方式：**Java 服务跑在 Windows 本机 JVM，中间件跑在 Docker 容器**。  
所以排查时涉及三个"世界"，命令和工具各不相同：

| 维度 | Windows 本机 JVM | Docker 容器内进程 | Linux 本机 JVM |
|------|-----------------|-----------------|----------------|
| 查 Java PID | `jps -l`（PowerShell）| `docker exec {容器} jps -l` | `jps -l` |
| CPU 热点线程 | 任务管理器 / Process Explorer / Arthas `thread -n` | `docker exec {容器} top` + nid 转换 或容器内 Arthas | `top -H -p {pid}` |
| 附着 Arthas | 直接 `java -jar arthas-boot.jar` 选进程 | 需**进入容器**再 attach，或用 Arthas Tunnel | 同 attach 方式 |
| `jstack` | PowerShell `jstack {pid}` + `findstr` | `docker exec {容器} jstack {pid}` | `jstack {pid}` + `grep` |
| `jmap` dump | PowerShell 直接用 | 容器里生成后 `docker cp` 出来 | 直接用 |
| 容器看不到宿主进程 | — | Docker 容器只能看到自己的进程，`jps` 看不到宿主 JVM | — |

> **本项目重点**：mall-test 等 Java 服务在 **Windows 本机**，MySQL / Redis / RocketMQ 在 **Docker**。  
> 容器里没有 mall-test 的 JVM，所以直接在 PowerShell 用 JDK 命令即可，不需要进容器。

---

### 0.2 查 Java 进程 PID 列表

#### 方法一：`jps`（最常用，JDK 自带）

```powershell
# Windows PowerShell / Linux bash 均可
jps -l
# 输出示例：
# 12345 com.mall.test.TestApplication        ← 要操作的进程
# 23456 org.apache.catalina.startup.Bootstrap
# 34567 sun.tools.jps.Jps                    ← jps 自己
```

`jps` 常用参数：

| 参数 | 含义 |
|------|------|
| `-l` | 显示完整主类名 / jar 路径（推荐） |
| `-v` | 显示 JVM 启动参数（如 `-Xmx`）|
| `-m` | 显示 main 方法入参 |
| `-lv` | 两者合并（最全） |

> **注意**：`jps` 只看**当前用户**启动的 Java 进程。IDEA 以管理员身份启动时，普通终端看不到，需用管理员 PowerShell。

#### 方法二：`jcmd`（更健壮，可替代 jps）

```powershell
# 列出所有 Java 进程及主类
jcmd
# 输出：
# 12345 com.mall.test.TestApplication
# 23456 org.apache.catalina.startup.Bootstrap

# 看某个进程的详情（支持各种子命令）
jcmd 12345 VM.version
jcmd 12345 VM.flags          # 实际生效的 JVM 参数
jcmd 12345 VM.system_properties
```

#### 方法三：Windows 系统命令（jps 不可用时备用）

```powershell
# PowerShell：列出所有 java.exe 进程
Get-Process java | Select-Object Id, CPU, WorkingSet, MainWindowTitle

# 或用 wmic（经典命令行）
wmic process where "name='java.exe'" get ProcessId,CommandLine

# tasklist（只看 PID，不知道是哪个 Java 应用时先用这个缩小范围）
tasklist | findstr java
```

#### 方法四：通过接口拿 PID（mall-test 专属）

```bash
# 接口直接返回当前进程号，不需要切终端
curl http://localhost:8090/test/jvm/info
# 返回里有 "pid": 12345
```

#### Docker 容器内的 Java 进程

```powershell
# 先列出运行中的容器
docker ps

# 进入容器查 Java 进程
docker exec -it {容器名或ID} jps -l

# 如果容器里没有 jps（精简镜像），用 ps
docker exec {容器名} ps aux | grep java

# 示例：查 RocketMQ Broker
docker exec broker jps -l
```

---

### 0.3 启动 mall-test

IDEA 跑 `com.mall.test.TestApplication`，或：

```bash
mvn -pl mall-test -am spring-boot:run -DskipTests
```

### 0.4 附着 Arthas

#### 本机 Java 进程（mall-test 场景）

```powershell
# 下载一次即可（或直接用 IDEA Arthas 插件）
curl -O https://arthas.aliyun.com/arthas-boot.jar

# 交互式选择：列出所有 Java 进程，输入序号附着
java -jar arthas-boot.jar

# 直接指定 PID（先 jps -l 拿到）
java -jar arthas-boot.jar 12345
```

进去后先跑 `dashboard`，确认 CPU / 堆 / 线程在动。退出：`stop`（卸载 agent）或 `quit`（断开，agent 仍在）。

#### Docker 容器内的 Java 进程

容器里的 JVM 与宿主机隔离，**宿主机的 Arthas 无法直接 attach 容器进程**。两种方式：

**方式 A：进容器内 attach（推荐练习用）**

```powershell
# 1. 进入容器
docker exec -it {容器名} bash

# 2. 容器内下载并运行 Arthas
curl -O https://arthas.aliyun.com/arthas-boot.jar
java -jar arthas-boot.jar
# 列表里选目标进程
```

**方式 B：Arthas Tunnel Server（多容器集中管控）**

本项目 `docker-compose.yml` 的 `observe` profile 已配置 Arthas Tunnel（端口 7777）。  
各容器启动 Arthas agent 时带参数 `--tunnel-server ws://宿主机IP:7777/ws`，  
然后在浏览器 `http://localhost:7777` 统一管理所有容器的 Arthas 会话。  
本机调试 mall-test 不需要 Tunnel，Tunnel 是给多容器远程排查用的。

---

### 0.5 常用 JDK 对照

| 目的 | Windows PowerShell | Linux / 容器内 | Arthas |
|------|-------------------|---------------|--------|
| 查 Java PID 列表 | `jps -l` 或 `jcmd` | `jps -l` | 启动时自动列出 |
| 线程栈 dump | `jstack {pid}` + `findstr` | `jstack {pid}` + `grep` | `thread` / `thread {tid}` |
| CPU 热点线程 | 任务管理器 / Process Explorer | `top -H -p {pid}` 转 nid | `thread -n 3`（跨平台最方便） |
| 死锁 | `jstack -l {pid}` 搜 deadlock | 同左 | `thread -b` |
| GC 趋势 | `jstat -gcutil {pid} 1000` | 同左 | `dashboard` / `memory` |
| 堆快照 | `jcmd {pid} GC.heap_dump heap.hprof` | 同左；容器内再 `docker cp` 出来 | `heapdump heap.hprof` |
| 类直方图 | `jcmd {pid} GC.class_histogram` | 同左 | `heapdump` 后用 MAT |
| JVM 启动参数 | `jcmd {pid} VM.flags` | 同左 | `jvm` 命令 |

---

## 场景1：CPU 飙高（死循环 / 热点计算）

**现象**：进程 CPU 打满，接口本身可能仍能响应（故障在后台线程）。

### 触发

```bash
# LOOP：空转，CPU 立刻满；线程名 lab-cpu-loop-*
curl -X POST "http://localhost:8090/test/jvm/cpu/start?mode=LOOP&threads=2"

# CALC：反复判素数，更像正则回溯 / 加解密热点；线程名 lab-cpu-calc-*
curl -X POST "http://localhost:8090/test/jvm/cpu/start?mode=CALC&threads=2"
```

停止：`curl -X POST http://localhost:8090/test/jvm/cpu/stop`

### 排查

```bash
# Arthas：CPU 占用最高的 3 个线程（含堆栈摘要）
thread -n 3

# 记下 tid，看完整栈，应停在 CpuLabService 的 while / isPrime
thread {tid}

# JDK
jstack {pid} | findstr /C:"lab-cpu"
```

Linux 对照（本机 Windows 可跳过）：

```bash
top -H -p {pid}          # 线程 TID（十进制）
printf '%x\n' {tid}      # 转 nid 十六进制
jstack {pid} | grep -A 20 nid=0x{hex}
```

**结论**：栈顶落在 `CpuLabService` 的死循环或 `isPrime`，线程名 `lab-cpu-*`。

---

## 场景2：内存泄漏 → OOM

**现象**：堆 used 持续涨，Full GC 后老年代不降，最后 `OutOfMemoryError: Java heap space`。

泄漏点：`JvmLabState.LEAK_STORE`（static `List<byte[]>`，GC 回收不了）。

### 触发

```bash
# 一次性塞 20 × 512KB
curl -X POST "http://localhost:8090/test/jvm/memory/leak?blockKB=512&blocks=20"

# 后台持续泄漏（每 200ms 再塞 256KB），可直到 OOM
curl -X POST "http://localhost:8090/test/jvm/memory/start?blockKB=256&intervalMs=200"

# 看堆
curl http://localhost:8090/test/jvm/memory/status

# 清空 + 提示 GC（演练「泄漏消失后 O 区应下降」）
curl -X POST http://localhost:8090/test/jvm/memory/clear
```

想更快 OOM：IDEA VM options 加 `-Xmx256m -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=./dump/`

### 排查

```bash
# 每秒一行 GC：盯 O（老年代 %）、FGC、FGCT
jstat -gcutil {pid} 1000
# 泄漏特征：O 持续升；FGC 变多但 O 降不下来

# Arthas
dashboard          # 堆/GC 实时
memory             # 各代用量
heapdump heap.hprof
```

```bash
# 堆转储（生产优先 jcmd，对进程更友好）
jcmd {pid} GC.heap_dump heap.hprof
# 或
jmap -dump:format=b,file=heap.hprof {pid}

# 不 dump 先看谁占堆
jcmd {pid} GC.class_histogram | more
# 应看到大量 byte[] / 被 ArrayList 持有
```

MAT：打开 hprof → Leak Suspects → Dominator Tree，根到 `com.mall.test.jvm.JvmLabState.LEAK_STORE`。

**结论**：static 集合持有大 `byte[]`，Full GC 无效。

---

## 场景3：线程池耗尽 / 死锁

线程池刻意很小：`core=3, max=3, queue=5, AbortPolicy`，线程名 `lab-block-*`。  
任务数 > 8 会 `RejectedExecutionException`（接口假死的变体：新任务进不去）。

### 3A 打满线程池

```bash
curl -X POST "http://localhost:8090/test/jvm/thread/exhaust?taskCount=20&holdSeconds=30"
curl http://localhost:8090/test/jvm/thread/status
```

排查（在 holdSeconds 内做）：

```bash
# Arthas：lab-block-* 多为 TIMED_WAITING（CountDownLatch.await）
thread
thread -n 5

jstack {pid} | findstr /C:"lab-block"
```

**结论**：active=3、queue=5，多出来的任务被拒绝；栈在 `ThreadLabService.exhaustPool` 的 latch 等待。

Prometheus（重启 mall-test 后）：

```text
thread_pool_queue_size{pool="lab-block",application="mall-test"}
thread_pool_active{pool="lab-block"}
thread_pool_rejected{pool="lab-block"}
thread_pool_completed{pool="lab-block"}
```

Grafana **Mall Practice → thread pool (queue / active / rejected)** 会看到三条线：`queue`、`active`、`rejected`。看板 JSON 改过，需重启 Grafana：`docker compose --profile observe restart grafana`。

### 3B 死锁

```bash
curl -X POST http://localhost:8090/test/jvm/thread/deadlock
```

`lab-deadlock-A` 持 `lockA` 等 `lockB`；`lab-deadlock-B` 相反。

```bash
# Arthas 一键找死锁
thread -b

jstack -l {pid}
# 应出现 Found one Java-level deadlock
```

**死锁无法用接口解开，只能重启 mall-test。** 不要反复点，否则会叠加多对死锁线程。

---

## 场景4：慢接口 / 三层调用链

调用链：`SlowLabController.call` → `processA` → `processB` → `processC`。  
默认 C 里 `Thread.sleep`（模拟第三方 RPC）。可改 `slowLayer=A|B|C`。

### 触发

另开一个终端**反复**打，同时 Arthas 挂上命令：

```bash
# 慢在 C（默认）
curl "http://localhost:8090/test/jvm/slow/call?slowLayer=C&slowMs=800"

# 慢在 B（模拟 DB）
curl "http://localhost:8090/test/jvm/slow/call?slowLayer=B&slowMs=800"

# 正则灾难性回溯：CPU 高、无 sleep。n 建议 20~25，再大可能卡死该请求线程
curl "http://localhost:8090/test/jvm/slow/regex?n=22"
```

### 排查（Arthas）

```bash
# 1. 调用链每层耗时，只打 cost>100ms 的
trace com.mall.test.jvm.service.SlowLabService processA '#cost>100'

# 期望：processA 总耗时 ≈ processC（或你指定的那一层）

# 2. 入参 / 返回值（-x 展开层数）
watch com.mall.test.jvm.service.SlowLabService processC '{params,returnObj,#cost}' -x 2

# 3. 时间隧道：录下每次调用，再重放
tt -t com.mall.test.jvm.service.SlowLabService processA
tt -l
tt -i 1000 -p          # 1000 换成 tt -l 里的 index

# 4. 每 5 秒统计 QPS / 成功率 / 平均与最大耗时
monitor com.mall.test.jvm.service.SlowLabService processA -c 5

# 5. 谁调用了 processC（调用栈）
stack com.mall.test.jvm.service.SlowLabService processC
```

正则场景：`thread -n 3` 会看到请求线程卡在 `Matcher` / `processRegex`，同时 `trace` 显示该方法 cost 很大。

**结论**：trace 把「接口慢」收敛到具体一层；watch/tt 用来核对入参，避免猜。

---

## Arthas 扩展（四个场景之外）

| 命令 | 干什么 |
|------|--------|
| `dashboard` | CPU / 内存 / GC / 线程一屏 |
| `thread` / `thread -n` / `thread -b` | 线程、热点、死锁 |
| `jvm` | 启动参数、GC、内存 |
| `sysprop` / `sysenv` / `vmoption` | 系统属性、环境变量、可改 VM 选项（如 `vmoption PrintGC true`） |
| `logger` | 动态改日志级别：`logger --name com.mall.test --level debug` |
| `sc` / `sm` | 查类、查方法：`sc -d *SlowLabService` |
| `jad` | 反编译：`jad com.mall.test.jvm.service.CpuLabService` |
| `mc` / `redefine` | 内存编译 + 热替换（改完再 jad 核对） |
| `ognl` | 读 Spring Bean：`ognl '#spring.getBean("jvmLabState").leakBytes'` |
| `classloader` | 类加载器树，排 jar 冲突 |
| `heapdump` / `memory` | 堆转储、分代内存 |
| `profiler` | async-profiler 采样火焰图：`profiler start` → 跑故障 → `profiler stop --file /tmp/cpu.html` |
| `watch` / `trace` / `tt` / `monitor` / `stack` | 方法级观测（场景4） |

条件 OGNL 常用：`'#cost>100'`、`'params[0]=="C"'`、`'{params,returnObj,throwExp}'`。

---

## 接口一览

| 场景 | 方法 | 路径 |
|------|------|------|
| 总览 | GET | `/test/jvm/info` |
| CPU | POST | `/test/jvm/cpu/start?mode=LOOP\|CALC&threads=2` |
| CPU | POST | `/test/jvm/cpu/stop` |
| 泄漏 | POST | `/test/jvm/memory/leak?blockKB=512&blocks=20` |
| 泄漏 | POST | `/test/jvm/memory/start?blockKB=256&intervalMs=200` |
| 泄漏 | POST | `/test/jvm/memory/clear` |
| 线程池 | POST | `/test/jvm/thread/exhaust?taskCount=20&holdSeconds=30` |
| 死锁 | POST | `/test/jvm/thread/deadlock` |
| 慢调用 | GET | `/test/jvm/slow/call?slowLayer=C&slowMs=800` |
| 正则 | GET | `/test/jvm/slow/regex?n=20` |

直连 `8090`。经网关需前缀 `/api/test/**` 且网关已加载该路由。
