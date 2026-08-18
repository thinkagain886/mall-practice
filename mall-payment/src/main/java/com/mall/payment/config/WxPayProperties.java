package com.mall.payment.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "mall.wxpay")
public class WxPayProperties {
    private boolean mockMode = true;
    private String mockBaseUrl = "http://127.0.0.1:8090";
    private String notifyUrl = "http://127.0.0.1:8084/pay/notify/wx";
    private String appId = "mock-app";
    private String mchId = "mock-mch";
}
