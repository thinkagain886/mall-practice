package com.mall.common.constant;

public final class RedisKeys {
    private RedisKeys() {
    }

    public static String userToken(Long userId) {
        return "user:token:" + userId;
    }

    public static String userRefresh(Long userId) {
        return "user:refresh:" + userId;
    }

    public static String userRefreshIndex(String rtHash) {
        return "user:rt:" + rtHash;
    }

    public static String userInfo(Long userId) {
        return "user:info:" + userId;
    }

    public static String goodsDetail(Long goodsId) {
        return "goods:detail:" + goodsId;
    }

    public static String seckillStock(Long goodsId) {
        return "seckill:stock:" + goodsId;
    }

    public static String seckillBought(Long goodsId, Long userId) {
        return "seckill:bought:" + goodsId + ":" + userId;
    }

    public static String seckillLock(Long goodsId, Long userId) {
        return "seckill:lock:" + goodsId + ":" + userId;
    }

    public static String goodsLock(Long goodsId) {
        return "goods:lock:" + goodsId;
    }

    public static String mqConsumed(String topic, String msgId) {
        return "mq:consumed:" + topic + ":" + msgId;
    }

    public static String payNotifyLock(String payNo) {
        return "pay:notify:lock:" + payNo;
    }

    public static String payQueryLock() {
        return "pay:query:task:lock";
    }
}
