package com.mall.order.feign;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record SeckillGoodsDTO(Long goodsId, BigDecimal seckillPrice, Integer stock,
                              LocalDateTime startTime, LocalDateTime endTime) {
}
