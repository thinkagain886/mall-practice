package com.mall.order.dto;

import jakarta.validation.constraints.NotNull;

public record SeckillRequest(@NotNull Long goodsId) {
}
