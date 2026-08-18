package com.mall.gateway.filter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mall.common.constant.HeaderConstants;
import com.mall.common.result.Result;
import com.mall.common.result.ResultCode;
import com.mall.gateway.config.GatewayAuthProperties;
import com.mall.gateway.config.GatewayJwtParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.skywalking.apm.toolkit.trace.ConsumerWrapper;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * 全局鉴权 Filter（WebFlux，禁止阻塞调用）。
 * <p>
 * 干什么：所有进网关的请求先过这里——白名单放行，其余必须带有效 Access Token，再转成 {@code X-User-Id} 给下游。
 * 解决啥：
 * 1. 下游不解析 JWT，避免每个服务重复验签；
 * 2. 客户端不能自己伪造 {@code X-User-Id}（先删再写入）。
 * 链路 ID 用 SkyWalking Agent（{@code sw8} + 日志 {@code %tid}），不再生成业务 UUID。
 * 怎么做：
 * 1. OPTIONS 直接放行（预检不带 Token）；
 * 2. 路径在白名单或 /actuator → 不验 JWT；
 * 3. 否则取 Authorization: Bearer，验签得到 userId 写入请求头；
 * 4. 失败返回统一 Result JSON，HTTP 401。
 * 验收：无 Token 调 /api/goods/** → 401；登录后带 Bearer AT → 200。打开 http://localhost:9000/ 无首页属正常（页面走 Nginx :80）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GlobalAuthFilter implements GlobalFilter, Ordered {
    private final GatewayAuthProperties authProperties;
    private final GatewayJwtParser jwtParser;
    private final ObjectMapper objectMapper;
    /** 匹配 yml 白名单里的 ant 路径，如 /api/user/login */
    private final AntPathMatcher matcher = new AntPathMatcher();

    /**
     * 每条请求的鉴权主流程，必须返回 Mono，不能 sleep/JDBC。
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        long start = System.currentTimeMillis(); // 出口打 costMs
        ServerHttpRequest request = exchange.getRequest();
        // 浏览器预检不带 JWT，不能拦 OPTIONS
        if (HttpMethod.OPTIONS.equals(request.getMethod())) {
            return chain.filter(exchange);
        }
        String path = request.getURI().getPath();
        ServerHttpRequest.Builder builder = request.mutate();
        builder.headers(h -> {
            // 丢掉客户端自带的用户头，防止伪造
            h.remove(HeaderConstants.USER_ID);
        });

        boolean white = authProperties.getWhitelist().stream().anyMatch(p -> matcher.match(p, path))
                || path.startsWith("/actuator");
        if (!white) {
            String auth = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            // 业务接口必须 Bearer AT
            if (auth == null || !auth.startsWith("Bearer ")) {
                return unauthorized(exchange);
            }
            try {
                // 去掉 "Bearer "，验签得到雪花 userId
                Long userId = jwtParser.parseUserId(auth.substring(7));
                builder.header(HeaderConstants.USER_ID, String.valueOf(userId));
            } catch (Exception ex) {
                log.warn("jwt invalid path={}", path);
                return unauthorized(exchange);
            }
        }

        ServerWebExchange mutated = exchange.mutate().request(builder.build()).build();
        // WebFlux 的 doFinally 往往不在入站线程：%tid 读的是 ThreadLocal，不包装就会变成 N/A
        return chain.filter(mutated).doFinally(ConsumerWrapper.of(sig -> {
            long cost = System.currentTimeMillis() - start;
            log.info("gateway path={} status={} costMs={}",
                    path,
                    mutated.getResponse().getStatusCode(),
                    cost);
        }));
    }

    /**
     * 鉴权失败：HTTP 401 + 统一 Result 体，前端据此静默 refresh 或跳登录。
     */
    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(Result.fail(ResultCode.UNAUTHORIZED));
        } catch (JsonProcessingException e) {
            bytes = "{\"code\":401}".getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    /**
     * 负数表示靠前执行，保证先鉴权再转发、再打 Sentinel。
     */
    @Override
    public int getOrder() {
        return -100;
    }
}
