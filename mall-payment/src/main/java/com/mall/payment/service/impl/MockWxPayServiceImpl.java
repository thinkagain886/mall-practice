package com.mall.payment.service.impl;

import com.mall.payment.config.WxPayProperties;
import com.mall.payment.service.WxPayService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "mall.wxpay", name = "mock-mode", havingValue = "true", matchIfMissing = true)
public class MockWxPayServiceImpl implements WxPayService {
    private final WxPayProperties properties;
    private final RestClient restClient;

    @Override
    public String nativePay(String payNo, String description, String amount) {
        Map<String, Object> resp = restClient.post()
                .uri(properties.getMockBaseUrl() + "/mock/wxpay/transactions/native")
                .body(Map.of(
                        "appid", properties.getAppId(),
                        "mchid", properties.getMchId(),
                        "description", description,
                        "out_trade_no", payNo,
                        "amount", amount
                ))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        if (resp == null) {
            throw new IllegalStateException("mock wxpay empty");
        }
        return String.valueOf(resp.get("code_url"));
    }

    @Override
    public Map<String, Object> query(String payNo) {
        return restClient.get()
                .uri(properties.getMockBaseUrl() + "/mock/wxpay/transactions/out-trade-no/{no}", payNo)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
    }
}
