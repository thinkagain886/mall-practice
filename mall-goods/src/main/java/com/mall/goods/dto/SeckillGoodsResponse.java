package com.mall.goods.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record SeckillGoodsResponse(Long goodsId, BigDecimal seckillPrice, Integer stock,
                                   LocalDateTime startTime, LocalDateTime endTime) {
}
