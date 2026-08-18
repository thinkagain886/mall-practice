package com.mall.canal.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class CanalMetrics {
    private final MeterRegistry registry;

    public CanalMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void received(String table) {
        Counter.builder("canal.event.received.total").tag("table", table).register(registry).increment();
    }

    public void processed(String table) {
        Counter.builder("canal.event.processed.total").tag("table", table).register(registry).increment();
    }

    public void mqFail() {
        Counter.builder("canal.mq.send.fail.total").register(registry).increment();
    }
}
