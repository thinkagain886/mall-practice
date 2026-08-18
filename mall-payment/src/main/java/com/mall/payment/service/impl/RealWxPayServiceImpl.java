package com.mall.payment.service.impl;

import com.mall.payment.service.WxPayService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@ConditionalOnProperty(prefix = "mall.wxpay", name = "mock-mode", havingValue = "false")
public class RealWxPayServiceImpl implements WxPayService {
    @Override
    public String nativePay(String payNo, String description, String amount) {
        throw new UnsupportedOperationException("接入真实微信 SDK 后实现");
    }

    @Override
    public Map<String, Object> query(String payNo) {
        throw new UnsupportedOperationException("接入真实微信 SDK 后实现");
    }
}
