package com.mall.goods.fault;

import com.mall.goods.config.GoodsFaultProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 商品详情故障开关：按概率抛异常 → HTTP 500。
 * <p>
 * 启动时读 {@code mall.goods.fault.detail-error-rate}（练习默认 0.3）；
 * 也可运行时改（仅非 prod 的 /fault/goods/detail-error）。
 * 业务路径：浏览器 http://localhost/#/goods/1 → Nginx /api → Gateway → 本开关。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GoodsDetailFaultSwitcher {
    private final GoodsFaultProperties properties;
    /** 失败概率 [0,1]；0=关闭 */
    private final AtomicReference<Double> errorRate = new AtomicReference<>(0.0);

    @PostConstruct
    void initFromConfig() {
        setErrorRate(properties.getDetailErrorRate());
        log.info("goods detail fault rate={}", errorRate.get());
    }

    public void setErrorRate(double rate) {
        if (rate < 0 || rate > 1) {
            throw new IllegalArgumentException("rate must be in [0,1]");
        }
        errorRate.set(rate);
    }

    public double getErrorRate() {
        return errorRate.get();
    }

    /** @return true 表示本次应注入 500 */
    public boolean shouldFail() {
        double rate = errorRate.get();
        return rate > 0 && ThreadLocalRandom.current().nextDouble() < rate;
    }
}
