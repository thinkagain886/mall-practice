package com.mall.gateway.filter;

import com.mall.common.constant.HeaderConstants;
import com.mall.gateway.config.GatewayAuthProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * 打灰度流量标（Order = -90）。本身<b>不选实例</b>，只改请求头。
 * <p>
 * 干什么：鉴权后的 {@code X-User-Id} 若在 {@code mall.gateway.gray.user-ids} 里，写 {@code X-Gray-Flag=gray}，否则 {@code release}。
 * 谁消费：{@link com.mall.gateway.lb.GrayRoundRobinLoadBalancer} 按 Nacos metadata {@code version} 分流。
 * 验收：见 docs/runbooks/gateway-gray-drain.md；白名单用户进 gray 实例日志，其它用户进 8082 release。
 * 改 user-ids 后要重启网关。
 */
@Component
@RequiredArgsConstructor
public class GrayMarkGlobalFilter implements GlobalFilter, Ordered {
    private final GatewayAuthProperties properties;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        GatewayAuthProperties.Gray gray = properties.getGray();
        if (!gray.isEnabled()) {
            return chain.filter(exchange);
        }
        String userId = exchange.getRequest().getHeaders().getFirst(HeaderConstants.USER_ID);
        boolean isGray = userId != null && !userId.isBlank() && containsUser(gray.getUserIds(), userId);
        String flag = isGray ? "gray" : "release";
        String header = gray.getHeader() == null || gray.getHeader().isBlank()
                ? HeaderConstants.GRAY_FLAG
                : gray.getHeader();
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(h -> {
                    h.remove(header);
                    h.set(header, flag);
                })
                .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    private static boolean containsUser(List<String> userIds, String userId) {
        if (userIds == null || userIds.isEmpty()) {
            return false;
        }
        for (String id : userIds) {
            if (id == null) {
                continue;
            }
            for (String part : id.split(",")) {
                if (userId.equals(part.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public int getOrder() {
        return -90;
    }
}
