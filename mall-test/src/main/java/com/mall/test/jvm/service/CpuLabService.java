package com.mall.test.jvm.service;

import com.mall.test.jvm.JvmLabState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 场景1：CPU 飙高
 *
 * <p>两种模式：
 * <ul>
 *   <li>死循环（LOOP）   — 线程什么都不做，空转；Arthas thread -n 3 能立刻找到</li>
 *   <li>热点计算（CALC） — 不断做素数运算；更贴近真实 CPU 飙高（如正则回溯、序列化）</li>
 * </ul>
 *
 * <p>排查思路：
 * <pre>
 *   # 1. 找高CPU线程（top命令）
 *   top -H -p {pid}         → 找占 CPU 最高的 线程ID（十进制）
 *   printf '%x\n' {tid}     → 转成十六进制
 *
 *   # 2. Arthas（推荐）
 *   thread -n 3             → 直接列出 CPU 最高的 3 个线程
 *   thread {tid}            → 看该线程的完整堆栈
 *
 *   # 3. jstack
 *   jstack {pid} | grep -A 30 "lab-cpu"   → 直接搜线程名
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CpuLabService {

    private final JvmLabState state;
    private static final AtomicInteger threadIdx = new AtomicInteger(1);

    /**
     * 启动 n 个死循环线程（LOOP模式）
     *
     * <p>线程命名为 lab-cpu-loop-N，方便 Arthas/jstack 快速定位。
     */
    public String startLoop(int threadCount) {
        if (state.cpuRunning.get()) return "已有 CPU 压测在跑，先调用 /stop 停止";
        state.cpuRunning.set(true);
        state.cpuThreads.set(threadCount);
        state.cpuCounter.set(0);

        for (int i = 0; i < threadCount; i++) {
            Thread t = new Thread(() -> {
                log.warn("[CPU-飙高] 死循环线程启动：{}", Thread.currentThread().getName());
                while (state.cpuRunning.get()) {
                    // 死循环：CPU 100%，GC 不受影响
                    // Arthas: thread -n 3 能看到此线程排在最前
                    state.cpuCounter.incrementAndGet();
                    if (state.cpuCounter.get() % 100000 == 0){
                        log.info("[CPU-飙高] thread {} 死循环线程运行中：{}", Thread.currentThread().getName(), state.cpuCounter);
                    }
                }
                log.info("[CPU-飙高] 死循环线程退出：{}", Thread.currentThread().getName());
            }, "lab-cpu-loop-" + threadIdx.getAndIncrement());
            t.setDaemon(true);
            t.start();
        }

        log.warn("[CPU-飙高] 已启动 {} 个死循环线程，PID={}", threadCount, ProcessHandle.current().pid());
        return String.format("已启动 %d 个死循环线程（名称: lab-cpu-loop-*），PID=%d", threadCount, ProcessHandle.current().pid());
    }

    /**
     * 启动 n 个热点计算线程（CALC模式）
     *
     * <p>不断计算大素数，模拟 CPU 飙高（比死循环更真实）。
     * <p>场景：正则灾难性回溯、JSON 序列化大对象、加解密等。
     */
    public String startCalc(int threadCount) {
        if (state.cpuRunning.get()) return "已有 CPU 压测在跑，先调用 /stop 停止";
        state.cpuRunning.set(true);
        state.cpuThreads.set(threadCount);

        for (int i = 0; i < threadCount; i++) {
            Thread t = new Thread(() -> {
                log.warn("[CPU-热点] 计算线程启动：{}", Thread.currentThread().getName());
                while (state.cpuRunning.get()) {
                    // 模拟正则灾难性回溯 or 高强度计算
                    isPrime(999999937L);    // 大素数判断
                    state.cpuCounter.incrementAndGet();
                }
            }, "lab-cpu-calc-" + threadIdx.getAndIncrement());
            t.setDaemon(true);
            t.start();
        }

        log.warn("[CPU-热点] 已启动 {} 个热点计算线程，PID={}", threadCount, ProcessHandle.current().pid());
        return String.format("已启动 %d 个热点计算线程（名称: lab-cpu-calc-*），PID=%d", threadCount, ProcessHandle.current().pid());
    }

    /** 停止所有 CPU 压测线程 */
    public String stop() {
        if (!state.cpuRunning.get()) return "没有 CPU 压测在运行";
        state.cpuRunning.set(false);
        state.cpuThreads.set(0);
        log.info("[CPU-飙高] 已发出停止信号");
        return "已发出停止信号，线程正在退出（可能需要几秒）";
    }

    private boolean isPrime(long n) {
        if (n < 2) return false;
        for (long i = 2; i * i <= n; i++) {
            if (n % i == 0) return false;
        }
        return true;
    }
}
