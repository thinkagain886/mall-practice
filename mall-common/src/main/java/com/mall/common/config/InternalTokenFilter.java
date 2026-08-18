package com.mall.common.config;

import com.mall.common.constant.HeaderConstants;
import com.mall.common.result.Result;
import com.mall.common.result.ResultCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 校验网关注入的内部票，拒绝绕过网关直连业务端口。
 * 静态页与 actuator 放行，便于本机打开 goods 静态资源。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "mall.security.internal-token", name = "enabled", havingValue = "true", matchIfMissing = true)
public class InternalTokenFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper;

    @Value("${mall.security.internal-token.value:mall-practice-internal-token}")
    private String expectedToken;

    @Value("${mall.security.internal-token.header:" + HeaderConstants.INTERNAL_TOKEN + "}")
    private String headerName;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path == null) {
            return true;
        }
        if (path.startsWith("/actuator") || path.startsWith("/error") || path.startsWith("/swagger")
                || path.startsWith("/v3/api-docs") || path.startsWith("/doc.html") || path.startsWith("/webjars")) {
            return true;
        }
        // 支付回调由第三方直打业务机，无法带网关内部票
        if (path.startsWith("/pay/notify/")) {
            return true;
        }
        if ("/".equals(path) || path.endsWith(".html") || path.endsWith(".js") || path.endsWith(".css")
                || path.endsWith(".ico") || path.endsWith(".png") || path.endsWith(".map")) {
            return true;
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String actual = request.getHeader(headerName);
        if (actual == null || !expectedToken.equals(actual)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), Result.fail(ResultCode.FORBIDDEN));
            return;
        }
        filterChain.doFilter(request, response);
    }
}
