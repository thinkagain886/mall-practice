package com.mall.order.promotion;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;

@Slf4j
@Component
public class FullReduceStrategy implements PromotionStrategy {
    @Override
    public String getType() {
        return "FULL_REDUCE";
    }

    @Override
    public boolean match(OrderContext ctx) {
        return ctx.getTotalAmount() != null;
    }

    @Override
    public void execute(OrderContext ctx, Map<String, String> params) {
        BigDecimal threshold = new BigDecimal(params.getOrDefault("threshold", "100"));
        BigDecimal reduce = new BigDecimal(params.getOrDefault("reduce", "20"));
        if (ctx.getTotalAmount().compareTo(threshold) >= 0) {
            ctx.setDiscountAmount(ctx.getDiscountAmount().add(reduce));
            log.info("full reduce applied reduce={}", reduce);
        }
    }
}
