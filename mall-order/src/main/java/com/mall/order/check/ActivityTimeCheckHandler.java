package com.mall.order.check;

import com.mall.order.dto.SeckillRequest;
import com.mall.order.promotion.OrderContext;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class ActivityTimeCheckHandler implements OrderCheckHandler {
    @Override
    public boolean check(SeckillRequest request, OrderContext context) {
        LocalDateTime now = LocalDateTime.now();
        if (context.getStartTime() != null && now.isBefore(context.getStartTime())) {
            context.setFailReason("活动未开始");
            return false;
        }
        if (context.getEndTime() != null && now.isAfter(context.getEndTime())) {
            context.setFailReason("活动已结束");
            return false;
        }
        return true;
    }

    @Override
    public int getOrder() {
        return 1;
    }
}
