package com.mall.order.check;

public record CheckResult(boolean success, String failReason) {
    public static CheckResult ok() {
        return new CheckResult(true, null);
    }

    public static CheckResult fail(String reason) {
        return new CheckResult(false, reason);
    }
}
