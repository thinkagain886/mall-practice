package com.mall.test.jvm.service;

import com.mall.test.jvm.JvmLabState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 场景3：线程池耗尽 + 死锁
 *
 * <p>两种子场景：
 * <ul>
 *   <li>线程池耗尽 — 向小线程池提交大量慢任务，队列满后抛 RejectedExecutionException</li>
 *   <li>死锁       — 两个线程互相等对方的锁，系统假死</li>
 * </ul>
 *
 * <p>排查思路：
 * <pre>
 *   # Arthas 线程分析
 *   thread                   → 列出所有线程及状态（BLOCKED/WAITING/RUNNABLE）
 *   thread -n 5              → CPU 最高的 5 个线程
 *   thread -b                → 直接找死锁（blocked threads），输出持锁和等锁信息
 *   thread {tid}             → 查单个线程堆栈
 *
 *   # jstack
 *   jstack {pid}             → 全量线程 dump
 *   jstack {pid} | grep -A 20 "BLOCKED"   → 找阻塞线程
 *   jstack {pid} | grep "deadlock" -A 30   → 死锁检测输出
 *
 *   # 线程池状态（Arthas ognl 表达式）
 *   ognl '@com.mall.test.jvm.JvmLabState@blockPool.getActiveCount()'
 *   ognl '@com.mall.test.jvm.JvmLabState@blockPool.getQueue().size()'
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ThreadLabService {

    private final JvmLabState state;

    /**
     * 向固定大小线程池（3核心线程+5队列）提交 taskCount 个慢任务
     *
     * <p>当任务数 > 3+5=8 时，开始抛 RejectedExecutionException。
     * <p>所有已提交任务会 sleep holdSeconds 秒，期间线程池处于满载状态。
     */
    public String exhaustPool(int taskCount, int holdSeconds) {
        AtomicInteger submitted = new AtomicInteger(0);
        AtomicInteger rejected  = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(1);

        for (int i = 0; i < taskCount; i++) {
            final int idx = i;
            try {
                state.blockPool.submit(() -> {
                    log.info("[线程池] 任务-{} 开始执行，线程={}", idx, Thread.currentThread().getName());
                    try {
                        latch.await(holdSeconds, TimeUnit.SECONDS); // 模拟耗时任务
                    } catch (InterruptedException ignored) {}
                    log.info("[线程池] 任务-{} 执行完毕", idx);
                });
                submitted.incrementAndGet();
            } catch (RejectedExecutionException e) {
                rejected.incrementAndGet();
                log.warn("[线程池] 任务-{} 被拒绝（队列已满）", idx);
            }
        }

        // 10秒后释放所有任务
        Thread releaser = new Thread(() -> {
            try { Thread.sleep(holdSeconds * 1000L); } catch (InterruptedException ignored) {}
            latch.countDown();
            log.info("[线程池] 释放锁存器，所有任务可以完成");
        }, "lab-pool-releaser");
        releaser.setDaemon(true);
        releaser.start();

        String result = String.format(
                "提交 %d 个任务：接受=%d，拒绝=%d | 线程池：核心=3 队列容量=5 | 当前活跃=%d 队列=%d",
                taskCount, submitted.get(), rejected.get(),
                state.blockPool.getActiveCount(), state.blockPool.getQueue().size());
        log.warn("[线程池] {}", result);
        return result;
    }

    /**
     * 制造死锁
     *
     * <p>线程A：持有 lockA，等待 lockB
     * <p>线程B：持有 lockB，等待 lockA
     * <p>两个线程永远互相等待 → 死锁
     */
    public String createDeadlock() {
        Thread threadA = new Thread(() -> {
            synchronized (state.deadLockA) {
                log.warn("[死锁] Thread-A 持有 lockA，等待 lockB...");
                try { Thread.sleep(100); } catch (InterruptedException ignored) {}
                synchronized (state.deadLockB) {
                    // 永远无法到达这里
                    log.info("[死锁] Thread-A 获得 lockB（不会出现）");
                }
            }
        }, "lab-deadlock-A");

        Thread threadB = new Thread(() -> {
            synchronized (state.deadLockB) {
                log.warn("[死锁] Thread-B 持有 lockB，等待 lockA...");
                try { Thread.sleep(100); } catch (InterruptedException ignored) {}
                synchronized (state.deadLockA) {
                    // 永远无法到达这里
                    log.info("[死锁] Thread-B 获得 lockA（不会出现）");
                }
            }
        }, "lab-deadlock-B");

        threadA.setDaemon(true);
        threadB.setDaemon(true);
        threadA.start();
        threadB.start();

        log.error("[死锁] lab-deadlock-A 和 lab-deadlock-B 已进入死锁！用 jstack 或 Arthas thread -b 查看");
        return "死锁已制造！线程名：lab-deadlock-A 和 lab-deadlock-B\n" +
               "排查：Arthas → thread -b\n" +
               "排查：jstack " + ProcessHandle.current().pid() + " | grep -A 30 deadlock";
    }

    /** 查当前线程池状态 */
    public String poolStatus() {
        return String.format(
                "线程池状态：active=%d queue=%d completed=%d coreSize=%d maxSize=%d",
                state.blockPool.getActiveCount(),
                state.blockPool.getQueue().size(),
                state.blockPool.getCompletedTaskCount(),
                state.blockPool.getCorePoolSize(),
                state.blockPool.getMaximumPoolSize());
    }
}
