package com.mall.gateway.filter;

import com.mall.gateway.config.GatewayAuthProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 全局注入内部票（Order = -95，紧跟鉴权）。
 * <p>
 * 干什么：删掉客户端自带的 {@code X-Internal-Token}，再写入网关配置里的值。
 * 解决啥：下游 {@code InternalTokenFilter} 只认这张票，浏览器直连 808x 无票 → 403。
 * 验收：经网关调商品 200；同一 URL 直打 {@code http://localhost:8082/goods/1} 无票 → 403。
 * 关闭：Nacos {@code mall.gateway.internal-token.enabled: false}（网关与下游要一起关）。
 */
@Component
@RequiredArgsConstructor
public class InternalTokenGlobalFilter implements GlobalFilter, Ordered {
    private final GatewayAuthProperties properties;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        GatewayAuthProperties.InternalToken token = properties.getInternalToken();
        if (!token.isEnabled() || token.getValue() == null || token.getValue().isBlank()) {
            return chain.filter(exchange);
        }
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(h -> {
                    h.remove(token.getHeader());
                    h.set(token.getHeader(), token.getValue());
                })
                .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    @Override
    public int getOrder() {
        return -95;
    }
}
