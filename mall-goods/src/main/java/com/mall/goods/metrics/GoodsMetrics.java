package com.mall.goods.metrics;

import com.github.benmanes.caffeine.cache.Cache;
import com.mall.goods.dto.GoodsDetailResponse;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

@Component
public class GoodsMetrics {
    private final Counter l1Hit;
    private final Counter l1Miss;
    private final Counter l2Hit;
    private final Counter l2Miss;
    private final Cache<Long, GoodsDetailResponse> goodsDetailLocalCache;
    private final MeterRegistry registry;

    public GoodsMetrics(MeterRegistry registry, Cache<Long, GoodsDetailResponse> goodsDetailLocalCache) {
        this.registry = registry;
        this.goodsDetailLocalCache = goodsDetailLocalCache;
        this.l1Hit = Counter.builder("goods.cache.l1.hit.total").register(registry);
        this.l1Miss = Counter.builder("goods.cache.l1.miss.total").register(registry);
        this.l2Hit = Counter.builder("goods.cache.l2.hit.total").register(registry);
        this.l2Miss = Counter.builder("goods.cache.l2.miss.total").register(registry);
    }

    @PostConstruct
    void bindLocalStats() {
        Gauge.builder("goods.cache.l1.size", goodsDetailLocalCache, Cache::estimatedSize).register(registry);
        Gauge.builder("goods.cache.l1.hit.rate", goodsDetailLocalCache, c -> c.stats().hitRate()).register(registry);
    }

    public void l1Hit() {
        l1Hit.increment();
        registry.counter("goods.cache.hit.total").increment();
    }

    public void l1Miss() {
        l1Miss.increment();
    }

    public void l2Hit() {
        l2Hit.increment();
        registry.counter("goods.cache.hit.total").increment();
    }

    public void l2Miss() {
        l2Miss.increment();
        registry.counter("goods.cache.miss.total").increment();
    }
}
