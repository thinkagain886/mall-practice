package com.mall.order.check;

import com.mall.common.constant.RedisKeys;
import com.mall.order.dto.SeckillRequest;
import com.mall.order.promotion.OrderContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class LimitBuyCheckHandler implements OrderCheckHandler {
    private final StringRedisTemplate redisTemplate;

    @Override
    public boolean check(SeckillRequest request, OrderContext context) {
        Boolean bought = redisTemplate.hasKey(RedisKeys.seckillBought(request.goodsId(), context.getUserId()));
        if (Boolean.TRUE.equals(bought)) {
            context.setFailReason("每人限购1件");
            return false;
        }
        return true;
    }

    @Override
    public int getOrder() {
        return 3;
    }
}
