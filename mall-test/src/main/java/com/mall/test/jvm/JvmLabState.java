package com.mall.test.jvm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * JVM 故障演练公共状态持有器
 *
 * <p>所有场景共享，通过 HTTP 接口查状态、停止故障。
 */
@Slf4j
@Component
public class JvmLabState {

    // ── 场景1：CPU ────────────────────────────────────────────
    /** 死循环线程是否运行中 */
    public final AtomicBoolean cpuRunning  = new AtomicBoolean(false);
    /** 当前 CPU 压测线程数 */
    public final AtomicInteger cpuThreads  = new AtomicInteger(0);
    /** 死循环计数（让 JIT 不优化掉） */
    public final AtomicLong    cpuCounter  = new AtomicLong(0);

    // ── 场景2：内存泄漏 ───────────────────────────────────────
    /** 泄漏对象存放地（static 引用，GC 无法回收） */
    public static final List<byte[]> LEAK_STORE = new ArrayList<>();
    /** 已泄漏字节数 */
    public final AtomicLong leakBytes   = new AtomicLong(0);
    /** 泄漏是否在进行 */
    public final AtomicBoolean leakRunning = new AtomicBoolean(false);

    // ── 场景3：线程池耗尽 ────────────────────────────────────
    /** 固定大小线程池（用于演练耗尽）；拒绝策略带计数，供 Prometheus 上报 */
    public final CountingAbortPolicy blockPoolReject = new CountingAbortPolicy();
    public final ThreadPoolExecutor blockPool = new ThreadPoolExecutor(
            3, 3, 0L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(5),              // 队列容量故意很小
            new ThreadFactory() {
                final AtomicInteger n = new AtomicInteger(1);
                @Override public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "lab-block-" + n.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            },
            blockPoolReject                            // Abort + 累计拒绝次数
    );
    /** 死锁用锁对象 */
    public final Object deadLockA = new Object();
    public final Object deadLockB = new Object();

    // ── 场景4：慢调用 ────────────────────────────────────────
    /** 最近一次慢调用耗时（ms） */
    public final AtomicLong lastSlowMs = new AtomicLong(0);

    // ── 通用 ─────────────────────────────────────────────────
    /** 所有场景当前状态快照（LinkedHashMap，字段超过 Map.of 上限） */
    public Map<String, Object> snapshot() {
        Runtime rt = Runtime.getRuntime();
        long maxMem   = rt.maxMemory()   / 1024 / 1024;
        long totalMem = rt.totalMemory() / 1024 / 1024;
        long freeMem  = rt.freeMemory()  / 1024 / 1024;
        long usedMem  = totalMem - freeMem;

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pid",            ProcessHandle.current().pid());
        m.put("heap_max_MB",    maxMem);
        m.put("heap_used_MB",   usedMem);
        m.put("heap_total_MB",  totalMem);
        m.put("cpu_running",    cpuRunning.get());
        m.put("cpu_threads",    cpuThreads.get());
        m.put("cpu_counter",    cpuCounter.get());
        m.put("leak_bytes_MB",  leakBytes.get() / 1024 / 1024);
        m.put("leak_running",   leakRunning.get());
        m.put("pool_active",    blockPool.getActiveCount());
        m.put("pool_queue",     blockPool.getQueue().size());
        m.put("pool_completed", blockPool.getCompletedTaskCount());
        m.put("pool_rejected",  blockPoolReject.getRejected());
        m.put("last_slow_ms",   lastSlowMs.get());
        return m;
    }
}
