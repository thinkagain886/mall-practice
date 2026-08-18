package com.mall.test.jvm;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 演练线程池拒绝策略：仍按 AbortPolicy 抛 RejectedExecutionException，同时累计拒绝次数给 Prometheus。
 * <p>
 * 解决：默认 AbortPolicy 没有计数，Grafana 看不到「打满后被拒绝」这条曲线。
 */
@Slf4j
public class CountingAbortPolicy extends ThreadPoolExecutor.AbortPolicy {

    private final AtomicLong rejected = new AtomicLong();

    @Override
    public void rejectedExecution(Runnable r, ThreadPoolExecutor executor) {
        long n = rejected.incrementAndGet();
        log.warn("[线程池] 拒绝累计={} active={} queue={}",
                n, executor.getActiveCount(), executor.getQueue().size());
        super.rejectedExecution(r, executor);
    }

    /** 启动以来被拒绝的任务数（Prometheus Gauge 读取） */
    public long getRejected() {
        return rejected.get();
    }
}
