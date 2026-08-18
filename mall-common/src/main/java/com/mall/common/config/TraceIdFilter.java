package com.mall.common.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.skywalking.apm.toolkit.trace.TraceContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

import static com.mall.common.constant.HeaderConstants.TRACE_ID;

/**
 * Servlet 入口：把 SkyWalking tid 回写到响应头 {@code X-Trace-Id}，方便浏览器/排障对照 UI。
 * 日志只看 logback {@code %tid}，不再生成业务 UUID。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class TraceIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String swTid = TraceContext.traceId();
        if (swTid != null && !swTid.isBlank() && !"N/A".equals(swTid)) {
            response.setHeader(TRACE_ID, swTid);
        }
        filterChain.doFilter(request, response);
    }
}
