package com.mall.order.check;

import com.mall.order.dto.SeckillRequest;
import com.mall.order.promotion.OrderContext;
import org.springframework.stereotype.Component;

@Component
public class StockCheckHandler implements OrderCheckHandler {
    @Override
    public boolean check(SeckillRequest request, OrderContext context) {
        Integer stock = context.getRedisStock();
        if (stock == null || stock <= 0) {
            context.setFailReason("库存不足");
            return false;
        }
        return true;
    }

    @Override
    public int getOrder() {
        return 2;
    }
}
