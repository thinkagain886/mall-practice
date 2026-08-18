package com.mall.gateway.filter;

import com.mall.common.result.Result;
import com.mall.common.result.ResultCode;
import com.mall.gateway.config.GatewayAuthProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;

/**
 * 路由级 Filter（yml 里 {@code filters: - name: Signature}），不是全局 Filter。
 * <p>
 * 干什么：支付路由可选验 {@code X-Sign = MD5(path + secret)}。默认 {@code enabled: false}，练习才打开。
 * 和 GlobalFilter 的区别：只挂在声明了它的那条 route 上（本仓是 /api/pay）。
 * 验收：Nacos 把 Signature {@code enabled: true} 并重启网关 → 不带 X-Sign 调 /api/pay 应 403；带正确 MD5 才过。
 */
@Slf4j
@Component
public class SignatureGatewayFilterFactory
        extends AbstractGatewayFilterFactory<SignatureGatewayFilterFactory.Config> {

    private final GatewayAuthProperties properties;
    private final ObjectMapper objectMapper;

    public SignatureGatewayFilterFactory(GatewayAuthProperties properties, ObjectMapper objectMapper) {
        super(Config.class);
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            boolean enabled = config.getEnabled() != null
                    ? config.getEnabled()
                    : properties.getSignature().isEnabled();
            if (!enabled) {
                return chain.filter(exchange);
            }
            String secret = properties.getSignature().getSecret();
            String header = properties.getSignature().getHeader();
            String path = exchange.getRequest().getURI().getPath();
            String expect = DigestUtils.md5DigestAsHex((path + secret).getBytes(StandardCharsets.UTF_8));
            String actual = exchange.getRequest().getHeaders().getFirst(header);
            if (actual == null || !expect.equalsIgnoreCase(actual)) {
                log.warn("signature invalid path={}", path);
                exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
                exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
                try {
                    byte[] bytes = objectMapper.writeValueAsBytes(Result.fail(ResultCode.FORBIDDEN));
                    DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
                    return exchange.getResponse().writeWith(reactor.core.publisher.Mono.just(buffer));
                } catch (Exception e) {
                    return exchange.getResponse().setComplete();
                }
            }
            return chain.filter(exchange);
        };
    }

    /** 路由 args.enabled 可覆盖全局 mall.gateway.signature.enabled */
    @Data
    public static class Config {
        private Boolean enabled;
    }
}
