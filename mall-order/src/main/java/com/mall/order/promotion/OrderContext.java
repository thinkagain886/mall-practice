package com.mall.order.promotion;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OrderContext {
    private Long orderId;
    private Long userId;
    private Long goodsId;
    private boolean seckillOrder = true;
    private BigDecimal originalAmount;
    private BigDecimal seckillPrice;
    private BigDecimal totalAmount;
    private BigDecimal discountAmount = BigDecimal.ZERO;
    private String failReason;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer redisStock;
}
