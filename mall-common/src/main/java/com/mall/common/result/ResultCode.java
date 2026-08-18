package com.mall.common.result;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResultCode {
    SUCCESS(200, "success"),
    FAIL(500, "系统异常"),
    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "未登录或token无效"),
    FORBIDDEN(403, "无权限"),
    NOT_FOUND(404, "资源不存在"),
    TOO_MANY_REQUESTS(429, "系统繁忙，请稍后重试"),
    STOCK_EMPTY(460, "库存不足"),
    SECKILL_NOT_START(461, "活动未开始"),
    SECKILL_ENDED(462, "活动已结束"),
    REPEAT_BUY(463, "每人限购1件"),
    PAY_FAIL(470, "支付失败");

    private final int code;
    private final String msg;
}
