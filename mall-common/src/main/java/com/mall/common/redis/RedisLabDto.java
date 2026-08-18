package com.mall.common.redis;

import java.util.List;
import java.util.Map;

/**
 * Redis 练习接口的请求/响应 DTO
 * 使用 Java 21 Record，字段即文档
 */
public class RedisLabDto {

    /** 通用 KV 请求 */
    public record KvRequest(String key, String value) {}

    /** 带 TTL 的 KV 请求（ttlSeconds=-1 表示不设 TTL） */
    public record KvTtlRequest(String key, String value, long ttlSeconds) {}

    /** 带 delta 的计数器请求 */
    public record IncrRequest(String key, long delta) {}

    /** List 操作请求 */
    public record ListPushRequest(String key, List<String> values) {}

    /** Set 操作请求 */
    public record SetAddRequest(String key, List<String> members) {}

    /** 集合运算请求（key1、key2 运算结果存 destKey） */
    public record SetOpRequest(String key1, String key2, String destKey) {}

    /** ZSet 添加请求 */
    public record ZAddRequest(String key, String member, double score) {}

    /** ZSet 分数增量请求 */
    public record ZIncrRequest(String key, String member, double delta) {}

    /** ZSet 范围查询请求 */
    public record ZRangeRequest(String key, long start, long end) {}

    /** Hash 单字段设置 */
    public record HSetRequest(String key, String field, String value) {}

    /** Hash 批量设置 */
    public record HMSetRequest(String key, Map<String, String> map) {}

    /** Hash 字段递增 */
    public record HIncrRequest(String key, String field, long delta) {}

    /** 通用带 field 的 Hash 请求 */
    public record HFieldRequest(String key, String field) {}
}
