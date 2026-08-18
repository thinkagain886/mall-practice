package com.mall.payment.service;

import java.util.Map;

public interface WxPayService {
    String nativePay(String payNo, String description, String amount);
    Map<String, Object> query(String payNo);
}
