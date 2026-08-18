package com.mall.goods.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record DeductStockRequest(@NotNull Long goodsId, @Min(1) int count) {
}
