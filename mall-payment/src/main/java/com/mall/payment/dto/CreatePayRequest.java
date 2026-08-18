package com.mall.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record CreatePayRequest(@NotBlank String orderNo, @NotNull BigDecimal amount) {
}
