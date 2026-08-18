package com.mall.test.jvm;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 把演练池 {@code blockPool} 挂到 Micrometer，Prometheus 抓 {@code /actuator/prometheus} 后 Grafana 可画图。
 * <p>
 * 标签 {@code pool=lab-block}，与 mall-order 的 {@code pool=seckill} 区分，避免和大盘秒杀队列混在一起。
 */
@Component
@RequiredArgsConstructor
public class JvmLabThreadPoolMonitor {

    private final JvmLabState state;
    private final MeterRegistry meterRegistry;

    @PostConstruct
    public void bind() {
        ThreadPoolExecutor pool = state.blockPool;
        CountingAbortPolicy reject = (CountingAbortPolicy) pool.getRejectedExecutionHandler();
        Gauge.builder("thread.pool.active", pool, ThreadPoolExecutor::getActiveCount)
                .tag("pool", "lab-block").register(meterRegistry);
        Gauge.builder("thread.pool.queue.size", pool, e -> e.getQueue().size())
                .tag("pool", "lab-block").register(meterRegistry);
        Gauge.builder("thread.pool.rejected.total", reject, CountingAbortPolicy::getRejected)
                .tag("pool", "lab-block").register(meterRegistry);
        Gauge.builder("thread.pool.completed", pool, ThreadPoolExecutor::getCompletedTaskCount)
                .tag("pool", "lab-block").register(meterRegistry);
    }
}
