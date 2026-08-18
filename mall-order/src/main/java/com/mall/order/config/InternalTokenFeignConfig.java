package com.mall.order.config;

import com.mall.common.constant.HeaderConstants;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Order → Goods Feign 直连时带上内部票。
 */
@Configuration
public class InternalTokenFeignConfig {

    @Bean
    @ConditionalOnProperty(prefix = "mall.security.internal-token", name = "enabled", havingValue = "true", matchIfMissing = true)
    public RequestInterceptor internalTokenFeignInterceptor(
            @Value("${mall.security.internal-token.value:mall-practice-internal-token}") String token,
            @Value("${mall.security.internal-token.header:" + HeaderConstants.INTERNAL_TOKEN + "}") String header) {
        return template -> template.header(header, token);
    }
}
