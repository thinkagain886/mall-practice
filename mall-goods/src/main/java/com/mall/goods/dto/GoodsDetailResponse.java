package com.mall.goods.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record GoodsDetailResponse(Long id, String name, BigDecimal price, Integer stock, String description, Integer status) {
}
