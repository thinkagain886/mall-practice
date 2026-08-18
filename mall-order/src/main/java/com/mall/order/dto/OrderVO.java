package com.mall.order.dto;

import java.math.BigDecimal;

public record OrderVO(String orderNo, Long userId, Long goodsId, BigDecimal amount, Integer status) {
}
