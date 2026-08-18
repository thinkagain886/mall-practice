package com.mall.order.mq;

public record OrderCreatedMsg(String orderNo, Long userId, Long goodsId) {
}
