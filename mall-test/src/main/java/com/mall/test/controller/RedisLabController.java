package com.mall.test.controller;

import com.mall.common.redis.RedisClient;
import com.mall.common.redis.RedisLabDto;
import com.mall.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Redis 五大类型练习 Controller
 *
 * <p>访问入口：http://localhost:8082/redis-lab.html
 * <p>Swagger：http://localhost:8082/swagger-ui.html → Redis练习
 */
@Tag(name = "Redis练习", description = "String/List/Set/ZSet/Hash 五大类型命令练习")
@RestController
@RequestMapping("/test/redis/lab")
@RequiredArgsConstructor
public class RedisLabController {

    private final RedisClient redis;

    // ================================================================
    // String：最基础的 KV，适合缓存对象、计数器、分布式锁、Token 存储
    // 场景：商品详情缓存、用户 Token、接口幂等 Key、限流计数
    // ================================================================

    @Operation(summary = "【String】SET key value ttl",
            description = "场景：缓存商品详情 set('goods:detail:1', json, 30min)")
    @PostMapping("/string/set")
    public Result<String> stringSet(@RequestBody RedisLabDto.KvTtlRequest req) {
        if (req.ttlSeconds() > 0) {
            redis.set(req.key(), req.value(), Duration.ofSeconds(req.ttlSeconds()));
        } else {
            redis.set(req.key(), req.value());
        }
        return Result.ok("SET OK → key=" + req.key() + " ttl=" + req.ttlSeconds() + "s");
    }

    @Operation(summary = "【String】GET key",
            description = "场景：读缓存，返回 null 表示缓存不存在（缓存穿透）")
    @GetMapping("/string/get")
    public Result<String> stringGet(@RequestParam String key) {
        String val = redis.get(key);
        return Result.ok(val == null ? "(nil) - 缓存不存在" : val);
    }

    @Operation(summary = "【String】SETNX key value ttl（原子，不存在才设置）",
            description = "场景：分布式锁抢占 / MQ 消费幂等 Key")
    @PostMapping("/string/setnx")
    public Result<String> stringSetNx(@RequestBody RedisLabDto.KvTtlRequest req) {
        Boolean ok = redis.setIfAbsent(req.key(), req.value(), Duration.ofSeconds(req.ttlSeconds()));
        return Result.ok(Boolean.TRUE.equals(ok) ? "SETNX 成功（抢到锁/幂等通过）" : "SETNX 失败（已被占用）");
    }

    @Operation(summary = "【String】INCR / INCRBY（原子计数）",
            description = "场景：接口限流计数、秒杀库存预扣、点赞数。delta=1 即 INCR")
    @PostMapping("/string/incr")
    public Result<Long> stringIncr(@RequestBody RedisLabDto.IncrRequest req) {
        Long result = redis.incrBy(req.key(), req.delta());
        return Result.ok(result);
    }

    @Operation(summary = "【String】DECRBY（原子递减）",
            description = "场景：库存扣减（注意：Lua 脚本才能保证 check-then-deduct 原子性）")
    @PostMapping("/string/decr")
    public Result<Long> stringDecr(@RequestBody RedisLabDto.IncrRequest req) {
        Long result = redis.decrBy(req.key(), req.delta());
        return Result.ok(result);
    }

    @Operation(summary = "【String】TTL / DEL / EXISTS",
            description = "场景：检查缓存是否存在、剩余过期时间")
    @GetMapping("/string/info")
    public Result<Map<String, Object>> stringInfo(@RequestParam String key) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("exists", redis.exists(key));
        info.put("value", redis.get(key));
        info.put("ttl(s)", redis.ttl(key));
        info.put("说明", "ttl=-1 永久不过期 | ttl=-2 key不存在");
        return Result.ok(info);
    }

    @Operation(summary = "【String】DEL key")
    @DeleteMapping("/string/del")
    public Result<Boolean> stringDel(@RequestParam String key) {
        return Result.ok(redis.del(key));
    }

    // ================================================================
    // List：有序、可重复，支持两端操作
    // 场景：消息队列（RPUSH+LPOP）、最新N条动态、操作日志、任务队列
    // 注意：不适合随机访问（LINDEX O(n)），大 list 慎用 LRANGE 0 -1
    // ================================================================

    @Operation(summary = "【List】RPUSH（右入队）",
            description = "场景：消息队列生产者 rpush('notify:queue', msg)")
    @PostMapping("/list/rpush")
    public Result<Long> listRPush(@RequestBody RedisLabDto.ListPushRequest req) {
        return Result.ok(redis.rPush(req.key(), req.values().toArray(new String[0])));
    }

    @Operation(summary = "【List】LPUSH（左入栈）",
            description = "场景：最新动态，LPUSH 后 LTRIM 只保留最新 100 条")
    @PostMapping("/list/lpush")
    public Result<Long> listLPush(@RequestBody RedisLabDto.ListPushRequest req) {
        return Result.ok(redis.lPush(req.key(), req.values().toArray(new String[0])));
    }

    @Operation(summary = "【List】LPOP（左出队）",
            description = "场景：消费队列，LPOP 返回 null 表示队列为空")
    @DeleteMapping("/list/lpop")
    public Result<String> listLPop(@RequestParam String key) {
        String val = redis.lPop(key);
        return Result.ok(val == null ? "(nil) 队列为空" : val);
    }

    @Operation(summary = "【List】RPOP（右出队）")
    @DeleteMapping("/list/rpop")
    public Result<String> listRPop(@RequestParam String key) {
        String val = redis.rPop(key);
        return Result.ok(val == null ? "(nil) 队列为空" : val);
    }

    @Operation(summary = "【List】LRANGE 0 -1（查看全部）",
            description = "返回列表所有元素 + 长度")
    @GetMapping("/list/all")
    public Result<Map<String, Object>> listAll(@RequestParam String key) {
        List<String> items = redis.lRange(key);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("list", items);
        r.put("size", redis.lLen(key));
        return Result.ok(r);
    }

    // ================================================================
    // Set：无序、不重复，支持交并差运算
    // 场景：去重（UV 统计）、标签系统、共同关注、抽奖（随机弹出）
    // 注意：元素无顺序，不能用下标访问
    // ================================================================

    @Operation(summary = "【Set】SADD（添加成员）",
            description = "场景：用户标签 sadd('user:tags:1', 'java', 'redis')")
    @PostMapping("/set/add")
    public Result<Long> setAdd(@RequestBody RedisLabDto.SetAddRequest req) {
        return Result.ok(redis.sAdd(req.key(), req.members().toArray(new String[0])));
    }

    @Operation(summary = "【Set】SMEMBERS + SCARD",
            description = "场景：查看用户所有标签")
    @GetMapping("/set/all")
    public Result<Map<String, Object>> setAll(@RequestParam String key) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("members", redis.sMembers(key));
        r.put("size", redis.sCard(key));
        return Result.ok(r);
    }

    @Operation(summary = "【Set】SISMEMBER（是否包含）",
            description = "场景：判断用户是否已参与活动（O(1)）")
    @GetMapping("/set/ismember")
    public Result<Boolean> setIsMember(@RequestParam String key, @RequestParam String member) {
        return Result.ok(redis.sIsMember(key, member));
    }

    @Operation(summary = "【Set】SREM（移除成员）")
    @DeleteMapping("/set/rem")
    public Result<Long> setRem(@RequestParam String key, @RequestParam String member) {
        return Result.ok(redis.sRem(key, member));
    }

    @Operation(summary = "【Set】交集/并集/差集",
            description = "交集=共同关注 | 并集=合并标签 | 差集=可能认识的人。结果存入 destKey")
    @PostMapping("/set/op")
    public Result<Map<String, Object>> setOp(
            @RequestBody RedisLabDto.SetOpRequest req,
            @RequestParam(defaultValue = "inter") String op) {
        long count = switch (op) {
            case "union" -> redis.sUnion(req.destKey(), req.key1(), req.key2());
            case "diff"  -> redis.sDiff(req.destKey(), req.key1(), req.key2());
            default      -> redis.sInter(req.destKey(), req.key1(), req.key2());
        };
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("op", op);
        r.put("result_key", req.destKey());
        r.put("result_count", count);
        r.put("result_members", redis.sMembers(req.destKey()));
        return Result.ok(r);
    }

    // ================================================================
    // ZSet（Sorted Set）：有序集合，每个元素有 score 分数
    // 场景：排行榜（score=分数/时间戳）、延迟队列（score=执行时间戳）
    //       热搜榜、优先级队列
    // 注意：ZADD/ZRANGE 都是 O(log N)，不要用于超大数据集全量扫描
    // ================================================================

    @Operation(summary = "【ZSet】ZADD key score member",
            description = "场景：排行榜 zadd('rank:sales', 9999.0, 'goods:1')")
    @PostMapping("/zset/add")
    public Result<Boolean> zAdd(@RequestBody RedisLabDto.ZAddRequest req) {
        return Result.ok(redis.zAdd(req.key(), req.member(), req.score()));
    }

    @Operation(summary = "【ZSet】ZINCRBY（分数 +delta）",
            description = "场景：商品销量 +1、用户活跃度积分")
    @PostMapping("/zset/incr")
    public Result<Double> zIncr(@RequestBody RedisLabDto.ZIncrRequest req) {
        return Result.ok(redis.zIncrBy(req.key(), req.member(), req.delta()));
    }

    @Operation(summary = "【ZSet】ZREVRANGE Top N（逆序排行榜）",
            description = "场景：销量排行榜 Top 10，start=0 end=9")
    @GetMapping("/zset/topn")
    public Result<List<Map<String, Object>>> zTopN(
            @RequestParam String key,
            @RequestParam(defaultValue = "0") long start,
            @RequestParam(defaultValue = "9") long end) {
        Set<ZSetOperations.TypedTuple<String>> tuples = redis.zRevRangeWithScores(key, start, end);
        List<Map<String, Object>> result = new ArrayList<>();
        int rank = (int) start + 1;
        for (ZSetOperations.TypedTuple<String> t : tuples) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rank", rank++);
            item.put("member", t.getValue());
            item.put("score", t.getScore());
            result.add(item);
        }
        return Result.ok(result);
    }

    @Operation(summary = "【ZSet】ZRANGEBYSCORE（按分数范围）",
            description = "场景：延迟队列取到期任务 zrangebyscore('delay:queue', 0, now)")
    @GetMapping("/zset/byscore")
    public Result<Set<String>> zByScore(
            @RequestParam String key,
            @RequestParam double min,
            @RequestParam double max) {
        return Result.ok(redis.zRangeByScore(key, min, max));
    }

    @Operation(summary = "【ZSet】ZSCORE + ZRANK（查分数和排名）")
    @GetMapping("/zset/rank")
    public Result<Map<String, Object>> zRankInfo(
            @RequestParam String key,
            @RequestParam String member) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("score", redis.zScore(key, member));
        r.put("rank_asc", redis.zRank(key, member));
        r.put("rank_desc", redis.zRevRank(key, member));
        r.put("total", redis.zCard(key));
        r.put("说明", "rank 从 0 开始");
        return Result.ok(r);
    }

    @Operation(summary = "【ZSet】ZREM（移除成员）")
    @DeleteMapping("/zset/rem")
    public Result<Long> zRem(@RequestParam String key, @RequestParam String member) {
        return Result.ok(redis.zRem(key, member));
    }

    // ================================================================
    // Hash：字段-值映射，适合存储对象（字段级读写，不用反序列化整个对象）
    // 场景：用户信息（hset user:1 name age score）、购物车（hset cart:uid goodsId qty）
    // 对比 String+JSON：Hash 可以只更新某个字段（HSET），String 需要整体读出再写回
    // ================================================================

    @Operation(summary = "【Hash】HSET key field value",
            description = "场景：更新用户单个字段 hset('user:info:1', 'score', '9999')")
    @PostMapping("/hash/set")
    public Result<String> hSet(@RequestBody RedisLabDto.HSetRequest req) {
        redis.hSet(req.key(), req.field(), req.value());
        return Result.ok("HSET OK");
    }

    @Operation(summary = "【Hash】HMSET（批量设置字段）",
            description = "场景：新增用户信息 hmset user:1 name zhangsan age 28 city beijing")
    @PostMapping("/hash/mset")
    public Result<String> hMSet(@RequestBody RedisLabDto.HMSetRequest req) {
        redis.hMSet(req.key(), req.map());
        return Result.ok("HMSET OK → " + req.map().size() + " fields");
    }

    @Operation(summary = "【Hash】HGET / HGETALL",
            description = "HGET 读单字段 | HGETALL 读整个对象")
    @GetMapping("/hash/get")
    public Result<Map<String, Object>> hGet(
            @RequestParam String key,
            @RequestParam(required = false) String field) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (field != null && !field.isBlank()) {
            r.put("field", field);
            r.put("value", redis.hGet(key, field));
            r.put("exists", redis.hExists(key, field));
        } else {
            r.put("all_fields", redis.hGetAll(key));
            r.put("field_count", redis.hLen(key));
        }
        return Result.ok(r);
    }

    @Operation(summary = "【Hash】HINCRBY（字段原子递增）",
            description = "场景：购物车商品数量 +1 / 用户积分增加，不用读出整个 Hash")
    @PostMapping("/hash/incr")
    public Result<Long> hIncr(@RequestBody RedisLabDto.HIncrRequest req) {
        return Result.ok(redis.hIncrBy(req.key(), req.field(), req.delta()));
    }

    @Operation(summary = "【Hash】HDEL（删除字段）")
    @DeleteMapping("/hash/del")
    public Result<Long> hDel(@RequestParam String key, @RequestParam String field) {
        return Result.ok(redis.hDel(key, field));
    }

    // ================================================================
    // 综合练习：模拟真实业务场景
    // ================================================================

    @Operation(summary = "【综合场景】模拟购物车",
            description = "购物车用 Hash 存：key=cart:{uid} field=goodsId value=qty。支持加购/改量/删除/查看")
    @PostMapping("/scene/cart/add")
    public Result<Map<String, Object>> cartAdd(
            @RequestParam String uid,
            @RequestParam String goodsId,
            @RequestParam(defaultValue = "1") long qty) {
        String cartKey = "lab:cart:" + uid;
        Long newQty = redis.hIncrBy(cartKey, goodsId, qty);
        redis.expire(cartKey, Duration.ofDays(7));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("cartKey", cartKey);
        r.put("goodsId", goodsId);
        r.put("newQty", newQty);
        r.put("cart", redis.hGetAll(cartKey));
        return Result.ok(r);
    }

    @Operation(summary = "【综合场景】模拟排行榜",
            description = "ZSet 实现销量排行：zadd → zincrby → zrevrange")
    @PostMapping("/scene/rank/sell")
    public Result<List<Map<String, Object>>> rankSell(
            @RequestParam String goodsId,
            @RequestParam(defaultValue = "1") double sellCount) {
        String rankKey = "lab:rank:sales";
        redis.zIncrBy(rankKey, goodsId, sellCount);
        // 返回 Top 5
        return zTopN(rankKey, 0, 4);
    }

    @Operation(summary = "【综合场景】模拟 UV 统计",
            description = "Set 去重：用户每次访问 sadd → scard 得 UV")
    @PostMapping("/scene/uv/visit")
    public Result<Map<String, Object>> uvVisit(
            @RequestParam String pageKey,
            @RequestParam String userId) {
        String uvKey = "lab:uv:" + pageKey;
        Long added = redis.sAdd(uvKey, userId);
        redis.expire(uvKey, Duration.ofDays(1));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("uvKey", uvKey);
        r.put("isNewVisitor", added > 0);
        r.put("totalUV", redis.sCard(uvKey));
        return Result.ok(r);
    }
}
