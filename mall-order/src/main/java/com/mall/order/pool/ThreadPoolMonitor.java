package com.mall.order.pool;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadPoolExecutor;

@Slf4j
@Component
@RequiredArgsConstructor
public class ThreadPoolMonitor {
    private final ThreadPoolExecutor seckillExecutor;
    private final MonitoredCallerRunsPolicy seckillRejectPolicy;
    private final MeterRegistry meterRegistry;

    @PostConstruct
    public void bind() {
        Gauge.builder("thread.pool.active", seckillExecutor, ThreadPoolExecutor::getActiveCount)
                .tag("pool", "seckill").register(meterRegistry);
        Gauge.builder("thread.pool.queue.size", seckillExecutor, e -> e.getQueue().size())
                .tag("pool", "seckill").register(meterRegistry);
        Gauge.builder("thread.pool.rejected.total", seckillRejectPolicy, MonitoredCallerRunsPolicy::getRejected)
                .tag("pool", "seckill").register(meterRegistry);
        Gauge.builder("thread.pool.completed", seckillExecutor, ThreadPoolExecutor::getCompletedTaskCount)
                .tag("pool", "seckill").register(meterRegistry);
    }

    @Scheduled(fixedDelay = 10_000)
    public void logStatus() {
        int queue = seckillExecutor.getQueue().size();
        int cap = seckillExecutor.getQueue().remainingCapacity() + queue;
        double ratio = cap == 0 ? 0 : (double) queue / cap;
        if (ratio > 0.8) {
            log.warn("seckill queue backlog ratio={} size={} active={}", ratio, queue, seckillExecutor.getActiveCount());
        } else {
            log.info("seckill pool active={} queue={} completed={} rejected={}",
                    seckillExecutor.getActiveCount(), queue, seckillExecutor.getCompletedTaskCount(), seckillRejectPolicy.getRejected());
        }
    }
}
