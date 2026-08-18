package com.mall.test.canal;

import com.mall.common.constant.RedisKeys;

import java.util.ArrayList;
import java.util.List;

/**
 * 表 → Redis Key 映射，与 Nacos {@code mall-canal.yaml} 的 {@code table-cache-map} 对齐。
 * <p>
 * 练习消费者按消息里的 table/id 算出该删哪些缓存；生产里这份映射在 canal 配置，业务侧只关心自己的 Key。
 */
public final class CanalLabCacheKeys {

    private CanalLabCacheKeys() {
    }

    /**
     * @param tableName binlog 表名：goods / user / seckill_goods
     * @param id        goods/user 用主键；seckill_goods 在 mall-canal 里已转成 goods_id
     */
    public static List<String> keysOf(String tableName, String id) {
        List<String> keys = new ArrayList<>();
        if (tableName == null || id == null || id.isBlank()) {
            return keys;
        }
        long num;
        try {
            num = Long.parseLong(id);
        } catch (NumberFormatException ex) {
            return keys;
        }
        switch (tableName) {
            case "goods" -> {
                keys.add(RedisKeys.goodsDetail(num));
                keys.add(RedisKeys.seckillStock(num));
            }
            case "seckill_goods" -> keys.add(RedisKeys.seckillStock(num));
            case "user" -> keys.add(RedisKeys.userInfo(num));
            default -> {
                // 未映射的表练习里忽略
            }
        }
        return keys;
    }
}
