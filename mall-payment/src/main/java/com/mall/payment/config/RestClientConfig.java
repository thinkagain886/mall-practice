package com.mall.payment.config;

import com.mall.common.constant.HeaderConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    public RestClient mallRestClient(
            @Value("${mall.security.internal-token.enabled:true}") boolean tokenEnabled,
            @Value("${mall.security.internal-token.value:mall-practice-internal-token}") String token,
            @Value("${mall.security.internal-token.header:" + HeaderConstants.INTERNAL_TOKEN + "}") String header) {
        RestClient.Builder builder = RestClient.builder();
        if (tokenEnabled) {
            builder.defaultHeader(header, token);
        }
        return builder.build();
    }
}
