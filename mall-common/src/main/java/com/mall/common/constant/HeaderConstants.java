package com.mall.common.constant;

public final class HeaderConstants {
    private HeaderConstants() {
    }

    public static final String USER_ID = "X-User-Id";
    public static final String USER_PHONE = "X-User-Phone";
    public static final String TRACE_ID = "X-Trace-Id";
    /** 网关注入，下游校验，防绕过网关直连 */
    public static final String INTERNAL_TOKEN = "X-Internal-Token";
    /** 灰度标：gray / release */
    public static final String GRAY_FLAG = "X-Gray-Flag";
}
