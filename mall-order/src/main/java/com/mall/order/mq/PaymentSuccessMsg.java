package com.mall.order.mq;

public record PaymentSuccessMsg(String orderNo, String payNo) {
}
