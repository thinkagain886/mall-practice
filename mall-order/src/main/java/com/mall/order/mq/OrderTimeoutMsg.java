package com.mall.order.mq;

public record OrderTimeoutMsg(String orderNo, Long goodsId) {
}
