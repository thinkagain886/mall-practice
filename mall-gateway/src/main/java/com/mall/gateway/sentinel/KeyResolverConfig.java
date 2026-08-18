package com.mall.gateway.sentinel;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

/**
 * Spring Cloud Gateway 自带 RequestRateLimiter 的限流 Key。
 * <p>
 * 干什么：告诉 Redis 限流器「按什么维度计数」（IP / 用户 / 路径）。
 * 解决啥：Sentinel 规则在 {@link SentinelGatewayConfig}；若 yml 里启用 {@code RequestRateLimiter} 过滤器，需要这些 Bean。
 * 怎么做：返回 Mono&lt;String&gt;，同一 key 共享配额。{@code @Primary} 默认用 IP。
 */
@Configuration
public class KeyResolverConfig {
    /**
     * 按客户端 IP 限流，未拿到地址时记 unknown。
     */
    @Bean
    @Primary
    public KeyResolver ipKeyResolver() {
        return exchange -> Mono.just(exchange.getRequest().getRemoteAddress() == null
                ? "unknown"
                : exchange.getRequest().getRemoteAddress().getAddress().getHostAddress());
    }

    /**
     * 按登录用户限流；匿名用 anonymous（鉴权后才有 X-User-Id）。
     */
    @Bean
    public KeyResolver userKeyResolver() {
        return exchange -> Mono.justOrEmpty(exchange.getRequest().getHeaders().getFirst("X-User-Id"))
                .defaultIfEmpty("anonymous");
    }

    /**
     * 按 URL 路径限流，保护某一条热点接口。
     */
    @Bean
    public KeyResolver apiKeyResolver() {
        return exchange -> Mono.just(exchange.getRequest().getURI().getPath());
    }
}
