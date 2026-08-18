package com.mall.test.jvm.service;

import com.mall.test.jvm.JvmLabState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Arrays;

/**
 * 场景2：内存泄漏 → OOM
 *
 * <p>通过 static List 持有 byte[] 引用，让 GC 无法回收，模拟内存泄漏。
 *
 * <p>排查思路：
 * <pre>
 *   # jstat 监控 GC 压力
 *   jstat -gcutil {pid} 1000     → 每秒打印：S0 S1 E O M YGC YGCT FGC FGCT GCT
 *   重点看：O（老年代使用率）持续上涨 → 内存泄漏特征
 *          FGC 频繁但 O 不降低     → 对象无法被回收
 *
 *   # jmap 堆快照（生产上用 -dump:live 只 dump 存活对象）
 *   jmap -dump:format=b,file=/tmp/heap.hprof {pid}
 *
 *   # Arthas
 *   heap                         → 实时堆内存分布
 *   dashboard                    → 内存、GC、线程全览
 *   classloader                  → 查类加载器内存占用
 *
 *   # MAT 分析 hprof
 *   打开 heap.hprof → Leak Suspects → 看 Retained Heap 最大的对象
 *   → 找到 JvmLabState.LEAK_STORE → byte[] 数组堆积
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MemoryLabService {

    private final JvmLabState state;

    // 每块 leakBlockKB KB
    private static final int DEFAULT_BLOCK_KB = 512;

    /**
     * 立即分配一块内存并加入泄漏列表
     *
     * @param blockKB 每块大小（KB）
     * @param blocks  分配几块
     */
    public String leak(int blockKB, int blocks) {
        long bytes = (long) blockKB * 1024 * blocks;
        for (int i = 0; i < blocks; i++) {
            byte[] chunk = new byte[blockKB * 1024];
            Arrays.fill(chunk, (byte) 'X'); // 确保内存真实占用（避免被 JIT 优化）
            JvmLabState.LEAK_STORE.add(chunk);
        }
        state.leakBytes.addAndGet(bytes);
        long totalMB = state.leakBytes.get() / 1024 / 1024;
        log.warn("[内存泄漏] 已泄漏 {}MB（本次新增 {}KB × {} 块）", totalMB, blockKB, blocks);
        return String.format("已泄漏 %dMB（总共 %d 个对象在 LEAK_STORE 中）", totalMB, JvmLabState.LEAK_STORE.size());
    }

    /**
     * 启动后台线程持续泄漏，直到 OOM
     *
     * @param blockKB      每次分配大小（KB）
     * @param intervalMs   分配间隔（ms）
     */
    public String startLeak(int blockKB, int intervalMs) {
        if (state.leakRunning.get()) return "泄漏已在进行中";
        state.leakRunning.set(true);

        Thread t = new Thread(() -> {
            log.warn("[内存泄漏] 持续泄漏线程启动，每 {}ms 分配 {}KB", intervalMs, blockKB);
            while (state.leakRunning.get()) {
                try {
                    byte[] chunk = new byte[blockKB * 1024];
                    Arrays.fill(chunk, (byte) 'M');
                    JvmLabState.LEAK_STORE.add(chunk);
                    state.leakBytes.addAndGet((long) blockKB * 1024);
                    long mb = state.leakBytes.get() / 1024 / 1024;
                    if (mb % 50 == 0) {
                        log.warn("[内存泄漏] 当前已泄漏 {}MB，堆使用：{}MB / {}MB",
                                mb,
                                (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1024 / 1024,
                                Runtime.getRuntime().maxMemory() / 1024 / 1024);
                    }
                    Thread.sleep(intervalMs);
                } catch (OutOfMemoryError oom) {
                    log.error("[OOM] 内存溢出！{}", oom.getMessage());
                    state.leakRunning.set(false);
                    break;
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        }, "lab-leak-thread");
        t.setDaemon(true);
        t.start();

        return String.format("持续泄漏已启动：每 %dms 分配 %dKB，直到 OOM 或手动停止", intervalMs, blockKB);
    }

    /** 清空泄漏列表，释放内存 */
    public String clearLeak() {
        int count = JvmLabState.LEAK_STORE.size();
        JvmLabState.LEAK_STORE.clear();
        state.leakBytes.set(0);
        state.leakRunning.set(false);
        System.gc(); // 提示 GC（不保证立即执行）
        log.info("[内存泄漏] 已清空 {} 个泄漏对象，建议用 jstat -gcutil 观察 O 区下降", count);
        return String.format("已清空 %d 个泄漏对象，调用 System.gc() 提示回收", count);
    }

    /** 当前堆内存状态 */
    public String heapStatus() {
        Runtime rt = Runtime.getRuntime();
        long max   = rt.maxMemory()   / 1024 / 1024;
        long total = rt.totalMemory() / 1024 / 1024;
        long free  = rt.freeMemory()  / 1024 / 1024;
        long used  = total - free;
        return String.format("堆内存：used=%dMB total=%dMB max=%dMB  泄漏列表：%d 个对象，约 %dMB",
                used, total, max, JvmLabState.LEAK_STORE.size(), state.leakBytes.get() / 1024 / 1024);
    }
}
