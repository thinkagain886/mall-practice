package com.mall.gateway.exception;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mall.common.result.Result;
import com.mall.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * WebFlux 全局异常处理（网关没有 MVC 的 {@code @RestControllerAdvice}）。
 * <p>
 * 干什么：转发失败、下游挂了等未捕获异常，统一收成 Result JSON，避免把堆栈直接吐给浏览器。
 * 解决啥：默认错误页/HTML 和业务码对不上，前端不好判断。
 * 怎么做：实现 {@link ErrorWebExceptionHandler}，写 500 + {@code Result.fail}。
 * {@code @Order(-2)} 保证优先于默认错误处理。
 */
@Slf4j
@Component
@Order(-2)
@RequiredArgsConstructor
public class GlobalExceptionHandler implements ErrorWebExceptionHandler {
    private final ObjectMapper objectMapper;

    /**
     * 把任意 Throwable 转成 JSON 响应体。
     */
    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        log.error("gateway error path={}", exchange.getRequest().getURI(), ex);
        exchange.getResponse().setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(Result.fail(ResultCode.FAIL.getCode(), ex.getMessage()));
        } catch (JsonProcessingException e) {
            bytes = "{\"code\":500}".getBytes();
        }
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
