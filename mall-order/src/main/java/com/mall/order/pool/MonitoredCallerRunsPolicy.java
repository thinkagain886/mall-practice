package com.mall.order.pool;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class MonitoredCallerRunsPolicy implements RejectedExecutionHandler {
    private final AtomicLong rejected = new AtomicLong();
    private final long errorThreshold;

    public MonitoredCallerRunsPolicy(long errorThreshold) {
        this.errorThreshold = errorThreshold;
    }

    @Override
    public void rejectedExecution(Runnable r, ThreadPoolExecutor executor) {
        long n = rejected.incrementAndGet();
        if (n >= errorThreshold) {
            log.error("seckill pool rejected total={}", n);
        } else {
            log.warn("seckill pool rejected total={} queue={}", n, executor.getQueue().size());
        }
        if (!executor.isShutdown()) {
            r.run();
        }
    }

    public long getRejected() {
        return rejected.get();
    }
}
