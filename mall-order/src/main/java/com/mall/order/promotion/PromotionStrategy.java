package com.mall.order.promotion;

import java.util.Map;

public interface PromotionStrategy {
    String getType();

    boolean match(OrderContext ctx);

    void execute(OrderContext ctx, Map<String, String> params);
}
