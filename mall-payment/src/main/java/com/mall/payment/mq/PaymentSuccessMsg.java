package com.mall.payment.mq;

public record PaymentSuccessMsg(String orderNo, String payNo) {
}
