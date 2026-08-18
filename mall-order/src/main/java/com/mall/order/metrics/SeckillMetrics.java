package com.mall.order.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class SeckillMetrics {
    private final Counter success;
    private final MeterRegistry registry;
    private final Timer duration;

    public SeckillMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.success = Counter.builder("seckill.success.total").register(registry);
        this.duration = Timer.builder("seckill.duration")
                .publishPercentileHistogram()
                .sla(Duration.ofMillis(50), Duration.ofMillis(100), Duration.ofMillis(300), Duration.ofSeconds(1))
                .register(registry);
    }

    public void success() {
        success.increment();
    }

    public void fail(String reason) {
        Counter.builder("seckill.fail.total").tag("reason", reason).register(registry).increment();
    }

    public Timer.Sample start() {
        return Timer.start(registry);
    }

    public void record(Timer.Sample sample) {
        sample.stop(duration);
    }
}
