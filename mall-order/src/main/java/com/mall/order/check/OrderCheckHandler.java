package com.mall.order.check;

import com.mall.order.dto.SeckillRequest;
import com.mall.order.promotion.OrderContext;

public interface OrderCheckHandler {
    boolean check(SeckillRequest request, OrderContext context);

    int getOrder();
}
