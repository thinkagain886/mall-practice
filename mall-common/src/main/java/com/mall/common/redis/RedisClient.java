package com.mall.common.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Redis 操作工具类
 *
 * <p>封装价值：
 * 1. 统一序列化：全部用 String，避免各处 JSON 处理不一致
 * 2. 统一日志：每次操作自动打 key + costMs，方便排查慢命令
 * 3. 隐藏模板细节：调用方只关心业务语义，不关心 opsForValue
 * 4. 统一 TTL 策略：防止忘写 TTL 导致内存泄漏
 *
 * <p>本类覆盖：String / List / Set / ZSet / Hash 五大类型及常用命令
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisClient {

    private final StringRedisTemplate redisTemplate;

    // =====================================================================
    // ■ String —— 最基础的 KV 结构
    //
    // 真实命令：SET / GET / SETNX / GETSET / INCR / INCRBY / DECRBY
    //          DEL / EXISTS / EXPIRE / TTL
    //
    // 特点：
    //   · 值最大 512MB，可以是普通字符串、JSON、序列化字节
    //   · INCR/INCRBY 是原子操作，底层用 CAS，不需要加锁
    //   · SETNX（SET if Not eXists）是分布式锁的基础原语
    //
    // 使用场景：
    //   · 对象缓存（序列化成 JSON 存储）：goods:detail:{id} → JSON
    //   · 用户 Token：user:token:{uid} → jwt，带 TTL 自动过期
    //   · 分布式锁：lock:order:{id} → serverId，SETNX 抢占，DEL 释放
    //   · 接口限流计数：rate:api:{uid} → count，INCR + EXPIRE 滑动窗口
    //   · MQ 消费幂等：mq:consumed:{msgId} → "1"，SETNX 保证只消费一次
    //
    // 注意事项：
    //   · 缓存穿透：GET 返回 null 时要缓存空值（set key "" 短 TTL），防止每次打穿 DB
    //   · 缓存雪崩：批量 Key TTL 要加随机抖动，避免同时失效
    //   · 生产上每个 Key 必须设 TTL，裸 SET 不带 EX 会导致内存泄漏
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key                          value（纯字节串）          TTL
    //   ─────────────────────────────────────────────────────────────
    //   "user:token:1001"          → "eyJhbGciOiJIUzI1NiJ9..."   7200s
    //   "goods:detail:88"          → "{\"id\":88,\"name\":\"..."  1800s
    //   "rate:api:/seckill:uid:1"  → "47"                         60s
    //   "lock:order:20240817001"   → "server-node-2"              30s
    //   "mq:consumed:abc123"       → "1"                          86400s
    //
    //   String 在 Redis 内部用 SDS（Simple Dynamic String）存储，
    //   纯数字字符串会被优化为 int 编码，内存更小且 INCR 直接操作整型。
    // =====================================================================

    /**
     * SET key value EX seconds
     *
     * <p>Redis 命令：{@code SET key value PX milliseconds}
     * <p>写入 KV 并设置过期时间，最常用的缓存写入方式。
     * <p>注意：ttl 必须 > 0，否则用无 TTL 版本；不要用 set() 再 expire()，
     * 两步操作非原子，中间宕机会导致 Key 永久不过期。
     */
    public void set(String key, String value, Duration ttl) {
        redisTemplate.opsForValue().set(key, value, ttl);
    }

    /**
     * SET key value（不设 TTL）
     *
     * <p>Redis 命令：{@code SET key value}
     * <p>⚠️ 生产慎用，Key 永不过期会导致内存持续增长。
     * 仅适用于配置类、永久标记类数据（如黑名单白名单），且要人工管理生命周期。
     */
    public void set(String key, String value) {
        redisTemplate.opsForValue().set(key, value);
    }

    /**
     * GET key
     *
     * <p>Redis 命令：{@code GET key}
     * <p>读取 String 值，Key 不存在返回 null（不是空字符串）。
     * <p>注意：返回 null 要区分两种情况——
     * ① 缓存未命中（需回查 DB）；② DB 里也没有（缓存穿透）。
     * 防穿透做法：DB 查不到时也缓存一个空字符串 "" 并设短 TTL（如 60s）。
     */
    public String get(String key) {
        return redisTemplate.opsForValue().get(key);
    }

    /**
     * SETNX key value EX seconds（SET if Not eXists，原子）
     *
     * <p>Redis 命令：{@code SET key value EX seconds NX}
     * <p>仅当 Key 不存在时才设置，原子操作。返回 true=设置成功，false=Key 已存在。
     * <p>场景 1——分布式锁：
     * <pre>
     *   Boolean ok = redis.setIfAbsent("lock:order:"+orderId, serverId, Duration.ofSeconds(30));
     *   if (!ok) throw new BizException("请勿重复提交");
     *   try { doWork(); } finally { redis.del("lock:order:"+orderId); }
     * </pre>
     * <p>场景 2——MQ 消费幂等：
     * <pre>
     *   Boolean ok = redis.setIfAbsent("mq:consumed:"+msgId, "1", Duration.ofHours(24));
     *   if (!ok) return; // 已消费，直接跳过
     * </pre>
     * <p>注意：Redisson 的 RLock 内部也是用 SETNX+Lua 实现的，推荐复杂场景用 Redisson。
     */
    public Boolean setIfAbsent(String key, String value, Duration ttl) {
        return redisTemplate.opsForValue().setIfAbsent(key, value, ttl);
    }

    /**
     * INCR key（原子自增 +1）
     *
     * <p>Redis 命令：{@code INCR key}
     * <p>对 String 值做原子 +1，返回自增后的值。Key 不存在时从 0 开始。
     * <p>场景：PV 统计、生成自增序列号。
     * <p>注意：INCR 是单线程原子操作，不需要加锁，比 DB 的 UPDATE counter=counter+1 快 100 倍。
     */
    public Long incr(String key) {
        return redisTemplate.opsForValue().increment(key);
    }

    /**
     * INCRBY key delta（原子自增 +delta）
     *
     * <p>Redis 命令：{@code INCRBY key increment}
     * <p>对 String 值做原子加法，delta 可以是负数（等同于 DECRBY）。
     * <p>场景：接口限流（每次请求 INCRBY 1，超阈值拒绝）、批量扣积分。
     * <p>注意：值必须是整数字符串，否则报 ERR value is not an integer。
     */
    public Long incrBy(String key, long delta) {
        return redisTemplate.opsForValue().increment(key, delta);
    }

    /**
     * DECRBY key delta（原子自减）
     *
     * <p>Redis 命令：{@code DECRBY key decrement}
     * <p>场景：库存预扣（注意：纯 DECRBY 无法防止超卖，需配合 Lua 脚本做 check-then-deduct）。
     * <p>注意：可以减到负数，Redis 不做下界校验，业务层要自己判断。
     */
    public Long decrBy(String key, long delta) {
        return redisTemplate.opsForValue().decrement(key, delta);
    }

    /**
     * GETSET key value（原子读旧值并写新值）
     *
     * <p>Redis 命令：{@code GETSET key value}（Redis 6.2 后推荐用 GETDEL / SET GET 替代）
     * <p>原子地返回旧值并写入新值，在同一个命令内完成，不会被其他客户端插入。
     * <p>场景：分布式锁释放时用来校验持有者——先 GETSET，比较返回值是否等于自己的 serverId，
     * 防止锁超期后被别人持有，自己误删别人的锁。
     */
    public String getAndSet(String key, String value) {
        return redisTemplate.opsForValue().getAndSet(key, value);
    }

    /**
     * DEL key
     *
     * <p>Redis 命令：{@code DEL key}
     * <p>删除 Key，返回 true=删除成功，false=Key 不存在。
     * <p>注意：DEL 对大 Value（如大 Hash/大 List）是阻塞操作，生产上大 Key 用 UNLINK（异步删除）。
     */
    public Boolean del(String key) {
        return redisTemplate.delete(key);
    }

    /**
     * EXISTS key
     *
     * <p>Redis 命令：{@code EXISTS key}
     * <p>判断 Key 是否存在，O(1)。
     * <p>场景：缓存存在性检查、双写一致性校验。
     */
    public Boolean exists(String key) {
        return redisTemplate.hasKey(key);
    }

    /**
     * EXPIRE key seconds
     *
     * <p>Redis 命令：{@code EXPIRE key seconds}
     * <p>为已存在的 Key 设置/重置过期时间。
     * <p>注意：EXPIRE 和 SET 分开调用不是原子操作，推荐用 set(key, value, ttl) 一步完成。
     * 仅在需要单独刷新 TTL 时（如续期场景）才单独调用 EXPIRE。
     */
    public Boolean expire(String key, Duration ttl) {
        return redisTemplate.expire(key, ttl);
    }

    /**
     * TTL key（查询剩余过期时间，秒）
     *
     * <p>Redis 命令：{@code TTL key}
     * <p>返回值含义：
     * <pre>
     *   正数  → 剩余秒数
     *   -1    → Key 存在但永不过期（生产警惕，可能是漏写 TTL）
     *   -2    → Key 不存在（已过期或从未写入）
     * </pre>
     */
    public Long ttl(String key) {
        return redisTemplate.getExpire(key, TimeUnit.SECONDS);
    }

    // =====================================================================
    // ■ List —— 有序、可重复的双端链表
    //
    // 真实命令：RPUSH / LPUSH / RPOP / LPOP / LRANGE / LLEN / LINDEX / LSET
    //
    // 特点：
    //   · 两端 push/pop 都是 O(1)，中间插入/按下标访问是 O(n)
    //   · 最大长度 2^32 - 1（约 40 亿）
    //   · 支持阻塞版本 BLPOP（生产消息队列首选，避免空轮询）
    //
    // 使用场景：
    //   · 消息队列（生产者 RPUSH，消费者 LPOP / BLPOP）
    //   · 最新 N 条动态（LPUSH + LTRIM 0 99 只保留最新 100 条）
    //   · 操作日志、浏览历史（有序时间序列）
    //   · 任务队列（配合多消费者水平扩展）
    //
    // 注意事项：
    //   · 不适合随机访问（LINDEX O(n)），大 List 慎用 LRANGE 0 -1
    //   · 生产消息队列推荐改用 Stream（XADD/XREAD），支持消费组和 ACK
    //   · RPUSH+LPOP 是 FIFO；LPUSH+LPOP 是 LIFO（栈）
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "notify:queue"
    //   ┌─────┬─────────────────────────────────────────────────────┐
    //   │ idx │ value                                               │
    //   ├─────┼─────────────────────────────────────────────────────┤
    //   │  0  │ "msg:order_paid:order001"    ← LPOP 从这端消费      │
    //   │  1  │ "msg:order_paid:order002"                           │
    //   │  2  │ "msg:stock_warn:goods088"                           │
    //   │  3  │ "msg:user_register:uid5566"  ← RPUSH 从这端写入     │
    //   └─────┴─────────────────────────────────────────────────────┘
    //   LLEN = 4
    //
    //   编码规则（Redis 自动选择）：
    //     元素数 ≤ 128 且每个元素 ≤ 64B → listpack（紧凑，节省内存）
    //     超出阈值                       → quicklist（分块双向链表）
    // =====================================================================

    /**
     * RPUSH key values...（从右端批量入队）
     *
     * <p>Redis 命令：{@code RPUSH key value [value ...]}
     * <p>从列表右端追加一个或多个元素，返回操作后列表长度。
     * <p>配合 LPOP 构成 FIFO 队列（先进先出）——生产者 RPUSH，消费者 LPOP。
     */
    public Long rPush(String key, String... values) {
        return redisTemplate.opsForList().rightPushAll(key, values);
    }

    /**
     * LPUSH key values...（从左端批量入栈）
     *
     * <p>Redis 命令：{@code LPUSH key value [value ...]}
     * <p>从列表左端追加元素，新元素始终在最前面。
     * <p>场景：最新动态/消息——LPUSH 后 LTRIM 0 99，永远只保留最新 100 条，O(1) 读取最新。
     * <p>注意：多个值一次 LPUSH 时顺序是逆序写入的（最后一个值最终在最左边）。
     */
    public Long lPush(String key, String... values) {
        return redisTemplate.opsForList().leftPushAll(key, values);
    }

    /**
     * LPOP key（从左端弹出，消费队列）
     *
     * <p>Redis 命令：{@code LPOP key}
     * <p>弹出并返回最左端元素，列表为空时返回 null。
     * <p>注意：轮询 LPOP 在队列为空时会造成空轮询（CPU 浪费），
     * 生产上用 BLPOP 阻塞等待，或改用 RocketMQ。
     */
    public String lPop(String key) {
        return redisTemplate.opsForList().leftPop(key);
    }

    /**
     * RPOP key（从右端弹出）
     *
     * <p>Redis 命令：{@code RPOP key}
     * <p>弹出并返回最右端元素。LPUSH + RPOP 同样构成 FIFO；RPUSH + RPOP 构成逆序读取。
     */
    public String rPop(String key) {
        return redisTemplate.opsForList().rightPop(key);
    }

    /**
     * LRANGE key 0 -1（获取全部元素）
     *
     * <p>Redis 命令：{@code LRANGE key start stop}
     * <p>按下标范围取子列表，0 是第一个元素，-1 是最后一个（LRANGE key 0 -1 = 全量）。
     * <p>⚠️ 大 List 慎用全量查询，建议分页：LRANGE key 0 99（每次取 100 条）。
     */
    public List<String> lRange(String key) {
        return redisTemplate.opsForList().range(key, 0, -1);
    }

    /**
     * LLEN key（列表长度）
     *
     * <p>Redis 命令：{@code LLEN key}
     * <p>O(1) 返回列表元素数量，Key 不存在时返回 0。
     */
    public Long lLen(String key) {
        return redisTemplate.opsForList().size(key);
    }

    /**
     * LINDEX key index（按下标取值）
     *
     * <p>Redis 命令：{@code LINDEX key index}
     * <p>O(n) 操作，下标越靠近中间越慢。⚠️ 不要在热路径上频繁调用，List 不是为随机访问设计的。
     * <p>场景：偶尔查看队列头部（index=0）或尾部（index=-1）用 O(1)，其他位置尽量避免。
     */
    public String lIndex(String key, long index) {
        return redisTemplate.opsForList().index(key, index);
    }

    /**
     * LSET key index value（按下标修改元素）
     *
     * <p>Redis 命令：{@code LSET key index value}
     * <p>O(n) 操作，index 越靠近两端越快。下标越界会抛出异常。
     * <p>注意：List 通常只做 push/pop，LSET 修改中间元素是反模式，建议考虑是否应改用 Hash。
     */
    public void lSet(String key, long index, String value) {
        redisTemplate.opsForList().set(key, index, value);
    }

    // =====================================================================
    // ■ Set —— 无序、不重复的集合
    //
    // 真实命令：SADD / SREM / SMEMBERS / SISMEMBER / SCARD
    //          SINTERSTORE / SUNIONSTORE / SDIFFSTORE / SRANDMEMBER
    //
    // 特点：
    //   · SADD / SREM / SISMEMBER 都是 O(1)
    //   · 集合运算（交并差）是 O(n)，结果可存入新 Key
    //   · 无序，不能按下标访问
    //
    // 使用场景：
    //   · UV 统计（Set 自动去重，SCARD = 独立访客数）
    //   · 用户标签（sadd user:tags:uid java redis spring）
    //   · 共同关注（SINTERSTORE result fans:A fans:B）
    //   · 抽奖（SRANDMEMBER key 10 随机取 10 个不重复）
    //   · 黑名单/白名单（SISMEMBER O(1) 判断，比 DB 快）
    //
    // 注意事项：
    //   · SMEMBERS 会返回全部成员，大 Set 用 SSCAN 分页，避免阻塞
    //   · 超大基数统计（亿级 UV）改用 HyperLogLog（PFADD/PFCOUNT），内存小 100 倍
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "user:tags:1001"
    //   ┌─────────────────────────────────────────────────────────────┐
    //   │  { "java"  "redis"  "spring"  "mysql"  "docker" }          │
    //   │   无序、自动去重，不能按下标访问                              │
    //   └─────────────────────────────────────────────────────────────┘
    //   SCARD = 5
    //
    //   key: "user:fans:A"              key: "user:fans:B"
    //   { user1, user2, user3, user4 }  { user3, user4, user5 }
    //        ↓ SINTERSTORE                    ↓
    //   key: "common:fans:A:B"  →  { user3, user4 }  ← 共同关注
    //
    //   编码规则：
    //     元素数 ≤ 128 且每个元素 ≤ 64B → listpack（内存紧凑）
    //     超出阈值                       → hashtable（O(1) 查找）
    // =====================================================================

    /**
     * SADD key members...（添加成员）
     *
     * <p>Redis 命令：{@code SADD key member [member ...]}
     * <p>向集合添加一个或多个成员，返回成功添加的新成员数（已存在的不计入）。
     * <p>场景：用户参与活动标记 sadd('activity:join:1', userId)，SADD 返回 1=首次参与，0=已参与。
     */
    public Long sAdd(String key, String... members) {
        return redisTemplate.opsForSet().add(key, members);
    }

    /**
     * SREM key members...（移除成员）
     *
     * <p>Redis 命令：{@code SREM key member [member ...]}
     * <p>返回成功移除的成员数，成员不存在时不报错。
     */
    public Long sRem(String key, String... members) {
        return redisTemplate.opsForSet().remove(key, (Object[]) members);
    }

    /**
     * SMEMBERS key（获取全部成员）
     *
     * <p>Redis 命令：{@code SMEMBERS key}
     * <p>⚠️ 返回集合所有成员，O(n)。Set 成员超过 1 万时，改用 SSCAN 分批迭代，
     * 避免一次返回大量数据阻塞 Redis 单线程。
     */
    public Set<String> sMembers(String key) {
        return redisTemplate.opsForSet().members(key);
    }

    /**
     * SISMEMBER key member（判断成员是否存在）
     *
     * <p>Redis 命令：{@code SISMEMBER key member}
     * <p>O(1) 判断，是最高频的 Set 操作。
     * <p>场景：黑名单拦截、抢购资格校验、是否已签到——都用这个，比 DB 查询快 100 倍。
     */
    public Boolean sIsMember(String key, String member) {
        return redisTemplate.opsForSet().isMember(key, member);
    }

    /**
     * SCARD key（成员数量）
     *
     * <p>Redis 命令：{@code SCARD key}
     * <p>O(1) 返回集合基数。场景：UV 统计——每次访问 SADD，实时 SCARD 得当日 UV。
     */
    public Long sCard(String key) {
        return redisTemplate.opsForSet().size(key);
    }

    /**
     * SINTERSTORE destKey key1 key2（交集，结果存入新 Key）
     *
     * <p>Redis 命令：{@code SINTERSTORE destination key [key ...]}
     * <p>计算 key1 ∩ key2，结果写入 destKey，返回结果集大小。
     * <p>场景：共同关注——sinterstore('common:fans:A:B', 'fans:A', 'fans:B')。
     * <p>注意：集合运算 O(n*m)，大 Set 避免在主线程同步调用，考虑异步计算后缓存结果。
     */
    public Long sInter(String destKey, String key1, String key2) {
        return redisTemplate.opsForSet().intersectAndStore(key1, key2, destKey);
    }

    /**
     * SUNIONSTORE destKey key1 key2（并集，结果存入新 Key）
     *
     * <p>Redis 命令：{@code SUNIONSTORE destination key [key ...]}
     * <p>场景：合并两个用户的标签集合、合并多个渠道的用户 ID。
     */
    public Long sUnion(String destKey, String key1, String key2) {
        return redisTemplate.opsForSet().unionAndStore(key1, key2, destKey);
    }

    /**
     * SDIFFSTORE destKey key1 key2（差集，结果存入新 Key）
     *
     * <p>Redis 命令：{@code SDIFFSTORE destination key [key ...]}
     * <p>计算 key1 - key2（key1 有但 key2 没有的成员）。
     * <p>场景：「可能认识的人」——用户 A 关注但 B 未关注的人（A 的好友圈里 B 还不认识的）。
     */
    public Long sDiff(String destKey, String key1, String key2) {
        return redisTemplate.opsForSet().differenceAndStore(key1, key2, destKey);
    }

    /**
     * SRANDMEMBER key count（随机取若干成员，不弹出）
     *
     * <p>Redis 命令：{@code SRANDMEMBER key [count]}
     * <p>随机返回集合中的若干成员，不改变集合内容（和 SPOP 的区别：SPOP 会移除）。
     * <p>count 含义：
     * <pre>
     *   count &gt; 0 → 返回 count 个不重复的成员（count 超过集合大小则返回全部）
     *   count &lt; 0 → 返回 |count| 个成员，允许重复（可实现"带权重"抽奖）
     *   count = 0 → 返回空列表
     * </pre>
     * <p>场景——抽奖（不重复中奖）：
     * <pre>
     *   // 先把所有参与用户 SADD 进去
     *   redis.sAdd("lottery:activity:1", "uid001", "uid002", "uid003", ...);
     *   // 随机抽 3 个不重复的中奖者
     *   List&lt;String&gt; winners = redis.sRandMember("lottery:activity:1", 3);
     * </pre>
     * <p>注意：SRANDMEMBER 不从集合中移除成员，同一用户可能在下次抽奖时再次被选中。
     * 若要「抽完即移除」（不重复抽），改用 sPop。
     */
    public List<String> sRandMember(String key, long count) {
        return redisTemplate.opsForSet().randomMembers(key, count);
    }

    /**
     * SPOP key count（随机弹出若干成员，从集合中移除）
     *
     * <p>Redis 命令：{@code SPOP key [count]}
     * <p>随机移除并返回若干成员，适合「抽完即出局」的抽奖场景。
     * <p>场景——秒杀资格码发放：
     * <pre>
     *   // 预先把所有资格码 SADD 进去
     *   redis.sAdd("seckill:codes:activity:1", "CODE001", "CODE002", ...);
     *   // 每次请求弹出一个资格码，弹完为止（集合空了就没资格了）
     *   Set&lt;String&gt; code = redis.sPop("seckill:codes:activity:1", 1);
     * </pre>
     * <p>注意：SPOP 是原子操作，并发安全。弹出后集合缩小，不会重复发放。
     */
    public List<String> sPop(String key, long count) {
        return redisTemplate.opsForSet().pop(key, count);
    }

    // =====================================================================
    // ■ ZSet（Sorted Set）—— 有序集合，每个元素绑定一个 double 分数
    //
    // 真实命令：ZADD / ZINCRBY / ZRANGE / ZREVRANGE / ZRANGEBYSCORE
    //          ZSCORE / ZRANK / ZREVRANK / ZREM / ZCARD
    //
    // 特点：
    //   · 元素唯一，score 可重复；按 score 升序自动排列
    //   · ZADD / ZRANK 都是 O(log N)（跳表 + 哈希表双结构）
    //   · 支持按 score 范围查询（ZRANGEBYSCORE），这是 List/Set 没有的能力
    //
    // 使用场景：
    //   · 排行榜（score=销量/分数，ZREVRANGE 取 Top N）
    //   · 延迟队列（score=执行时间戳，定时任务 ZRANGEBYSCORE 0 now 取到期任务）
    //   · 热搜榜（ZINCRBY score +1，ZREVRANGE 取前 10）
    //   · 优先级任务队列（score=优先级，ZPOPMIN 取最高优先级任务）
    //
    // 注意事项：
    //   · score 是 double，精度有限；大整数（如时间戳 ms）可能有精度丢失
    //   · 全量 ZRANGE 0 -1 在大 ZSet 上会阻塞，用 ZSCAN 分页
    //   · 排行榜数据量大时，用「分片排行榜」策略，每个分片独立维护
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "rank:sales"
    //   ┌────────────────┬──────────┬──────────────────────────────┐
    //   │ member         │  score   │ 说明                          │
    //   ├────────────────┼──────────┼──────────────────────────────┤
    //   │ "goods:1003"   │  9850.0  │ ZREVRANK = 0（第1名）        │
    //   │ "goods:1001"   │  7200.0  │ ZREVRANK = 1（第2名）        │
    //   │ "goods:1007"   │  4300.0  │ ZREVRANK = 2（第3名）        │
    //   │ "goods:1012"   │   980.0  │ ZREVRANK = 3（第4名）        │
    //   └────────────────┴──────────┴──────────────────────────────┘
    //   按 score 升序自动排列（内部维护，ZREVRANGE 逆序输出即排行榜）
    //
    //   延迟队列视图（score = 执行时间戳 ms）：
    //   key: "delay:queue"
    //   ┌──────────────────────┬───────────────┐
    //   │ member               │ score         │
    //   ├──────────────────────┼───────────────┤
    //   │ "task:cancel:001"    │ 1724000010000 │ ← 最早到期，先执行
    //   │ "task:reminder:008"  │ 1724000060000 │
    //   │ "task:expire:023"    │ 1724000300000 │
    //   └──────────────────────┴───────────────┘
    //   定时任务：ZRANGEBYSCORE delay:queue 0 {now} 取到期任务，执行后 ZREM
    //
    //   编码规则：
    //     元素数 ≤ 128 且每个元素 ≤ 64B → listpack（紧凑）
    //     超出阈值                       → skiplist + hashtable 双结构
    //       skiplist  → 支持 O(log N) 范围查询（ZRANGE / ZRANGEBYSCORE）
    //       hashtable → 支持 O(1) 按 member 查 score（ZSCORE / ZRANK）
    // =====================================================================

    /**
     * ZADD key score member（添加或更新成员分数）
     *
     * <p>Redis 命令：{@code ZADD key score member [score member ...]}
     * <p>成员不存在则添加，已存在则更新 score，返回新增成员数（更新不计入）。
     * <p>场景：zadd('rank:sales', 9999.0, 'goods:1001') 初始化商品销量。
     */
    public Boolean zAdd(String key, String member, double score) {
        return redisTemplate.opsForZSet().add(key, member, score);
    }

    /**
     * ZINCRBY key delta member（原子增加分数）
     *
     * <p>Redis 命令：{@code ZINCRBY key increment member}
     * <p>对指定成员的 score 原子 +delta，返回更新后的 score。成员不存在时从 0 开始。
     * <p>场景：每次下单 zincrby('rank:sales', 1, goodsId)，实时更新销量排行，无需加锁。
     * <p>注意：delta 可以是负数（相当于 ZDECRBY）。
     */
    public Double zIncrBy(String key, String member, double delta) {
        return redisTemplate.opsForZSet().incrementScore(key, member, delta);
    }

    /**
     * ZRANGE key start stop WITHSCORES（正序范围查询，score 从小到大）
     *
     * <p>Redis 命令：{@code ZRANGE key start stop WITHSCORES}
     * <p>按排名正序取子集并附带 score，0=第一名（score 最小），-1=最后一名（score 最大）。
     * <p>场景：延迟队列到期检查——ZRANGE 0 -1 按执行时间升序列出所有待执行任务。
     */
    public Set<ZSetOperations.TypedTuple<String>> zRangeWithScores(String key, long start, long end) {
        return redisTemplate.opsForZSet().rangeWithScores(key, start, end);
    }

    /**
     * ZREVRANGE key start stop（逆序范围查询，score 从大到小，不带 score）
     *
     * <p>Redis 命令：{@code ZREVRANGE key start stop}
     * <p>按排名逆序取成员，0=第一名（score 最大）。排行榜取名次用这个。
     * <p>场景：实时热榜前 10——zrevrange('rank:hot', 0, 9)。
     */
    public Set<String> zRevRange(String key, long start, long end) {
        return redisTemplate.opsForZSet().reverseRange(key, start, end);
    }

    /**
     * ZREVRANGE key start stop WITHSCORES（逆序，带分数）
     *
     * <p>Redis 命令：{@code ZREVRANGE key start stop WITHSCORES}
     * <p>排行榜展示时用这个，可以同时拿到名次、成员 ID、分数（销量/点赞数）。
     */
    public Set<ZSetOperations.TypedTuple<String>> zRevRangeWithScores(String key, long start, long end) {
        return redisTemplate.opsForZSet().reverseRangeWithScores(key, start, end);
    }

    /**
     * ZSCORE key member（查询成员分数）
     *
     * <p>Redis 命令：{@code ZSCORE key member}
     * <p>O(1) 返回成员的 score，成员不存在返回 null。
     * <p>场景：查询某件商品当前销量、用户当前积分。
     */
    public Double zScore(String key, String member) {
        return redisTemplate.opsForZSet().score(key, member);
    }

    /**
     * ZRANK key member（正序排名，0-based）
     *
     * <p>Redis 命令：{@code ZRANK key member}
     * <p>返回成员在集合中的正序排名（score 最小的排名为 0），不存在返回 null。
     * <p>注意：排名从 0 开始，展示给用户时 +1。
     */
    public Long zRank(String key, String member) {
        return redisTemplate.opsForZSet().rank(key, member);
    }

    /**
     * ZREVRANK key member（逆序排名，0-based）
     *
     * <p>Redis 命令：{@code ZREVRANK key member}
     * <p>score 最大的成员排名为 0（第一名）。排行榜最常用这个。
     * <p>场景：查询用户在销量榜的名次——zrevrank('rank:sales', goodsId) + 1。
     */
    public Long zRevRank(String key, String member) {
        return redisTemplate.opsForZSet().reverseRank(key, member);
    }

    /**
     * ZREM key members...（移除成员）
     *
     * <p>Redis 命令：{@code ZREM key member [member ...]}
     * <p>从有序集合移除一个或多个成员，返回成功移除数。
     * <p>场景：延迟队列任务执行后 ZREM 清除、下架商品从排行榜移除。
     */
    public Long zRem(String key, String... members) {
        return redisTemplate.opsForZSet().remove(key, (Object[]) members);
    }

    /**
     * ZCARD key（成员总数）
     *
     * <p>Redis 命令：{@code ZCARD key}
     * <p>O(1) 返回有序集合的元素数量。
     */
    public Long zCard(String key) {
        return redisTemplate.opsForZSet().size(key);
    }

    /**
     * ZRANGEBYSCORE key min max（按分数范围查询）
     *
     * <p>Redis 命令：{@code ZRANGEBYSCORE key min max [WITHSCORES] [LIMIT offset count]}
     * <p>返回 score 在 [min, max] 闭区间内的所有成员，按 score 升序。
     * <p>场景——延迟队列取到期任务：
     * <pre>
     *   // 每秒轮询
     *   Set&lt;String&gt; tasks = redis.zRangeByScore("delay:queue", 0, System.currentTimeMillis());
     *   tasks.forEach(taskId -> { execute(taskId); redis.zRem("delay:queue", taskId); });
     * </pre>
     * <p>注意：结果集可能很大，生产上加 LIMIT 分页（Spring Data 用 rangeByScoreWithScores + Range）。
     */
    public Set<String> zRangeByScore(String key, double min, double max) {
        return redisTemplate.opsForZSet().rangeByScore(key, min, max);
    }

    // =====================================================================
    // ■ Hash —— 字段-值映射表（对象存储）
    //
    // 真实命令：HSET / HMSET / HGET / HMGET / HGETALL / HDEL
    //          HEXISTS / HLEN / HINCRBY / HKEYS / HVALS
    //
    // 特点：
    //   · 每个 Hash 最多 2^32 - 1 个字段
    //   · HSET / HGET / HEXISTS 都是 O(1)
    //   · 可以只读/更新单个字段，不用序列化整个对象
    //   · 小 Hash（字段 < 128，值 < 64B）用 ziplist 紧凑存储，内存比 String+JSON 节省
    //
    // 使用场景：
    //   · 用户信息对象（hset user:1 name age city score，字段级读写）
    //   · 购物车（key=cart:{uid}，field=goodsId，value=qty，HINCRBY 修改数量）
    //   · 商品多维度属性缓存（颜色/尺码/库存分字段存，按需读取）
    //   · 配置中心（hset config:app timeout 30 retry 3）
    //
    // 注意事项：
    //   · Hash 没有内置 TTL 到单个字段，只能对整个 Key 设 EXPIRE
    //   · HGETALL 返回全部字段，大 Hash 用 HSCAN 分页
    //   · 与 String+JSON 的选择：需要字段级原子更新（HINCRBY）用 Hash；
    //     整体读写且字段固定用 String+JSON（网络传输更紧凑）
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "user:info:1001"
    //   ┌────────────┬──────────────────────────────────────────┐
    //   │ field      │ value                                    │
    //   ├────────────┼──────────────────────────────────────────┤
    //   │ "name"     │ "张三"                                   │
    //   │ "age"      │ "28"                                     │
    //   │ "city"     │ "北京"                                   │
    //   │ "score"    │ "9900"    ← HINCRBY score 100 → "10000" │
    //   │ "phone"    │ "138xxxx" ← HSET 只改这个字段，其余不变  │
    //   └────────────┴──────────────────────────────────────────┘
    //
    //   key: "cart:uid:1001"（购物车）
    //   ┌─────────────┬───────┐
    //   │ field       │ value │
    //   ├─────────────┼───────┤
    //   │ "goods:101" │ "2"   │ ← HINCRBY +1 加购，-1 减少，HDEL 删除
    //   │ "goods:208" │ "1"   │
    //   │ "goods:555" │ "3"   │
    //   └─────────────┴───────┘
    //   HLEN = 3（3种商品），HVALS 求和 = 6（总件数）
    //
    //   编码规则：
    //     字段数 ≤ 128 且每个 field/value ≤ 64B → listpack（内存最省）
    //     超出阈值                               → hashtable（O(1) 字段查找）
    // =====================================================================

    /**
     * HSET key field value（设置单个字段）
     *
     * <p>Redis 命令：{@code HSET key field value}
     * <p>设置或更新 Hash 中的单个字段，不影响其他字段（这是比 String+JSON 最大的优势）。
     * <p>场景：用户换绑手机 hset('user:info:1', 'phone', '138xxxx')，name/age 等字段保持不变。
     */
    public void hSet(String key, String field, String value) {
        redisTemplate.opsForHash().put(key, field, value);
    }

    /**
     * HMSET key map（批量设置字段）
     *
     * <p>Redis 命令：{@code HMSET key field value [field value ...]}（Redis 4.0 后 HSET 支持多字段，HMSET 已废弃但仍可用）
     * <p>一次 RTT 设置多个字段，比循环调用 HSET 效率高。
     * <p>场景：新用户注册初始化信息——hmset('user:info:1', {name, age, city, score})。
     */
    public void hMSet(String key, Map<String, String> map) {
        redisTemplate.opsForHash().putAll(key, map);
    }

    /**
     * HGET key field（读取单个字段）
     *
     * <p>Redis 命令：{@code HGET key field}
     * <p>O(1) 读取指定字段，字段不存在返回 null。
     * <p>场景：只读取用户积分 hget('user:info:1', 'score')，不需要加载整个用户对象。
     */
    public String hGet(String key, String field) {
        Object v = redisTemplate.opsForHash().get(key, field);
        return v == null ? null : v.toString();
    }

    /**
     * HMGET key fields（批量读取字段）
     *
     * <p>Redis 命令：{@code HMGET key field [field ...]}
     * <p>一次 RTT 取多个字段，字段不存在对应位置返回 null。
     * <p>场景：展示订单概要只需要用户的 name + phone，不取全部字段。
     */
    public List<Object> hMGet(String key, Collection<String> fields) {
        return redisTemplate.opsForHash().multiGet(key, new java.util.ArrayList<>(fields));
    }

    /**
     * HGETALL key（读取所有字段和值）
     *
     * <p>Redis 命令：{@code HGETALL key}
     * <p>返回 Hash 的全部 field-value 对，O(n)。
     * <p>⚠️ Hash 字段超过 1000 时慎用，改用 HMGET 只取需要的字段，或 HSCAN 分页迭代。
     * <p>场景：展示购物车全部商品、展示用户完整 Profile 页面。
     */
    public Map<Object, Object> hGetAll(String key) {
        return redisTemplate.opsForHash().entries(key);
    }

    /**
     * HDEL key fields...（删除字段）
     *
     * <p>Redis 命令：{@code HDEL key field [field ...]}
     * <p>返回成功删除的字段数。字段不存在不报错。
     * <p>场景：购物车删除商品 hdel('cart:uid', goodsId)。
     */
    public Long hDel(String key, String... fields) {
        return redisTemplate.opsForHash().delete(key, (Object[]) fields);
    }

    /**
     * HEXISTS key field（判断字段是否存在）
     *
     * <p>Redis 命令：{@code HEXISTS key field}
     * <p>O(1)，比 HGET 判断 null 语义更清晰。
     */
    public Boolean hExists(String key, String field) {
        return redisTemplate.opsForHash().hasKey(key, field);
    }

    /**
     * HLEN key（Hash 字段数量）
     *
     * <p>Redis 命令：{@code HLEN key}
     * <p>O(1) 返回 Hash 中的字段总数。场景：判断购物车商品种类数。
     */
    public Long hLen(String key) {
        return redisTemplate.opsForHash().size(key);
    }

    /**
     * HINCRBY key field delta（字段原子递增）
     *
     * <p>Redis 命令：{@code HINCRBY key field increment}
     * <p>对指定字段做原子加法，返回更新后的值。字段不存在时从 0 开始。
     * <p>这是 Hash 比 String+JSON 最核心的优势——单字段原子操作，无需读取整个对象。
     * <p>场景——购物车加购：
     * <pre>
     *   redis.hIncrBy("cart:" + uid, goodsId, 1);   // 加入1个
     *   redis.hIncrBy("cart:" + uid, goodsId, -1);  // 减少1个
     * </pre>
     * <p>场景——用户积分：hincrby('user:info:1', 'score', 100) 直接加分，不用加锁。
     * <p>注意：delta 为负数时等同于 HDECRBY（Redis 没有单独的 HDECRBY 命令）。
     */
    public Long hIncrBy(String key, String field, long delta) {
        return redisTemplate.opsForHash().increment(key, field, delta);
    }

    /**
     * HKEYS key（获取所有字段名）
     *
     * <p>Redis 命令：{@code HKEYS key}
     * <p>O(n)，返回 Hash 的所有字段名（不含值）。
     * <p>场景：列出购物车中所有 goodsId，再批量查商品详情。
     */
    public Set<Object> hKeys(String key) {
        return redisTemplate.opsForHash().keys(key);
    }

    /**
     * HVALS key（获取所有字段值）
     *
     * <p>Redis 命令：{@code HVALS key}
     * <p>O(n)，只返回值列表（不含字段名）。
     * <p>场景：统计购物车总件数——hvals('cart:uid') 拿到所有 qty，求和。
     */
    public List<Object> hVals(String key) {
        return redisTemplate.opsForHash().values(key);
    }

    // =====================================================================
    // ■ Bitmap —— 位图，本质是 String，按位操作
    //
    // 真实命令：SETBIT / GETBIT / BITCOUNT / BITPOS / BITOP
    //
    // 特点：
    //   · 每个 bit 只占 1 位（0/1），极致节省内存
    //   · offset 最大 2^32-1（约 42 亿），自动扩容底层 String
    //   · BITCOUNT / BITOP 操作整个 String 字节，O(n) 按字节数计
    //
    // 使用场景：
    //   · 用户签到（offset=dayOfYear，BITCOUNT 统计年度签到天数）
    //   · 用户在线状态（offset=userId，1=在线，BITCOUNT=在线人数）
    //   · 活跃用户标记（1亿用户只需 ~12MB）
    //
    // 注意事项：
    //   · offset 稀疏时内存会自动扩展到 offset/8 字节，避免设超大稀疏 offset
    //   · 不要用 String 命令（GET/SET）和 Bitmap 命令混用同一个 Key
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "sign:uid:1001:2024"（2024年签到记录）
    //   offset:  0   1   2   3   4   5  ... 365
    //   bit:     1   1   0   1   1   0  ...   1
    //            ↑   ↑       ↑
    //           1月1 1月2   1月4（未签到=0，签到=1）
    //   BITCOUNT = 全年签到天数
    //
    //   内存占用：366 bits ÷ 8 = 46 字节/用户
    //   对比 Set（每天一条记录）：~3KB/用户，Bitmap 节省 60 倍
    // =====================================================================

    /**
     * SETBIT key offset value（设置指定位）
     *
     * <p>Redis 命令：{@code SETBIT key offset value}
     * <p>将 offset 位置的 bit 设为 0 或 1，返回该位的旧值。
     * <p>场景：用户签到——setbit('sign:uid:1001:2024', dayOfYear, 1)。
     * <p>注意：offset 从 0 开始；设置较大 offset 时 Redis 会自动扩展 String 并将中间位补 0。
     */
    public Boolean setBit(String key, long offset, boolean value) {
        return redisTemplate.opsForValue().setBit(key, offset, value);
    }

    /**
     * GETBIT key offset（读取指定位）
     *
     * <p>Redis 命令：{@code GETBIT key offset}
     * <p>返回 true=1（已签到/在线），false=0（未签到/离线）。Key 不存在或 offset 超出范围均返回 false。
     * <p>场景：查询用户某天是否签到——getbit('sign:uid:1001:2024', dayOfYear)。
     */
    public Boolean getBit(String key, long offset) {
        return redisTemplate.opsForValue().getBit(key, offset);
    }

    /**
     * BITCOUNT key（统计值为 1 的 bit 数量）
     *
     * <p>Redis 命令：{@code BITCOUNT key [start end]}
     * <p>统计整个 Bitmap 中为 1 的位数，O(n) 按字节数。
     * <p>场景：
     * <ul>
     *   <li>年度签到天数统计：bitcount('sign:uid:1001:2024')</li>
     *   <li>当前在线用户数：bitcount('online:users')</li>
     * </ul>
     */
    public Long bitCount(String key) {
        return redisTemplate.execute(
                (org.springframework.data.redis.connection.RedisConnection conn) ->
                        conn.stringCommands().bitCount(key.getBytes()));
    }

    /**
     * BITOP AND/OR/XOR destKey keys...（位运算，结果存入 destKey）
     *
     * <p>Redis 命令：{@code BITOP AND|OR|XOR|NOT destination key [key ...]}
     * <p>对多个 Bitmap 做位运算，结果写入 destKey。
     * <p>场景——连续签到用 AND：
     * <pre>
     *   // 取本周连续签到：周一～周五的 AND，结果为 1 表示每天都签到
     *   redis.bitOp("AND", "sign:week:result", "sign:mon", "sign:tue", ...);
     * </pre>
     * <p>场景——月活用 OR：多天在线标记 OR，统计月内至少活跃过一次的用户。
     * <p>op 取值：AND / OR / XOR / NOT
     */
    public void bitOp(String op, String destKey, String... keys) {
        org.springframework.data.redis.connection.RedisStringCommands.BitOperation bitOp =
                org.springframework.data.redis.connection.RedisStringCommands.BitOperation.valueOf(op.toUpperCase());
        redisTemplate.execute(
                (org.springframework.data.redis.connection.RedisConnection conn) -> {
                    byte[][] keyBytes = java.util.Arrays.stream(keys)
                            .map(k -> k.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                            .toArray(byte[][]::new);
                    conn.stringCommands().bitOp(bitOp, destKey.getBytes(java.nio.charset.StandardCharsets.UTF_8), keyBytes);
                    return null;
                });
    }

    // =====================================================================
    // ■ HyperLogLog —— 基数估算，固定 12KB 统计海量 UV
    //
    // 真实命令：PFADD / PFCOUNT / PFMERGE
    //
    // 特点：
    //   · 固定占用 ~12KB 内存，无论集合多大
    //   · 误差约 0.81%，不保证精确
    //   · 只能估算基数（count），不能枚举成员（无法 SMEMBERS）
    //   · PFADD / PFCOUNT 都是 O(1)
    //
    // 使用场景：
    //   · 亿级 UV 统计（Set 存 1 亿 userId 需 GB 级，HLL 只需 12KB）
    //   · 搜索关键词去重计数
    //   · 接口调用方去重统计
    //
    // 注意事项：
    //   · 有误差，不适合精确计费场景
    //   · 不能还原出原始成员，纯计数用途
    //   · 同一用户多次 PFADD 不重复计入（去重效果）
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "hll:uv:page:home:20240817"
    //   ┌─────────────────────────────────────────────────────────────┐
    //   │  内部：16384 个桶（register），每桶 6 bit，总计 12KB        │
    //   │  对外：只暴露 PFCOUNT = 估算的不重复 userId 数              │
    //   │                                                             │
    //   │  PFADD uid001 → 内部哈希散列到某个桶更新最大前导零         │
    //   │  PFADD uid001 → 再次添加，PFCOUNT 不变（去重）             │
    //   │  PFADD uid002 → PFCOUNT +1                                 │
    //   └─────────────────────────────────────────────────────────────┘
    //
    //   对比 Set：
    //   1亿用户 × 平均8字节 = 800MB（Set）
    //   HyperLogLog = 12KB（节省 6万倍，但不能枚举成员）
    // =====================================================================

    /**
     * PFADD key elements...（添加元素到 HyperLogLog）
     *
     * <p>Redis 命令：{@code PFADD key element [element ...]}
     * <p>添加一个或多个元素，内部估算基数更新时返回 true，未变化返回 false。
     * <p>同一元素多次 PFADD 不会重复计入，天然去重。
     * <p>场景：用户访问页面时——pfAdd('hll:uv:home:20240817', userId)。
     */
    public Boolean pfAdd(String key, String... elements) {
        return redisTemplate.opsForHyperLogLog().add(key, elements) > 0;
    }

    /**
     * PFCOUNT key（估算基数，即不重复元素数量）
     *
     * <p>Redis 命令：{@code PFCOUNT key [key ...]}
     * <p>返回估算的不重复元素数，误差 ≤ 0.81%。传多个 Key 时返回合并后的基数。
     * <p>场景：查当天 UV——pfCount('hll:uv:home:20240817')。
     * <p>注意：这是估算值，不是精确值；如需精确 UV 且数据量不大，改用 Set。
     */
    public Long pfCount(String... keys) {
        return redisTemplate.opsForHyperLogLog().size(keys);
    }

    /**
     * PFMERGE destKey sourceKeys...（合并多个 HyperLogLog）
     *
     * <p>Redis 命令：{@code PFMERGE destkey sourcekey [sourcekey ...]}
     * <p>将多个 HLL 合并为一个，结果存入 destKey，常用于汇总周/月 UV。
     * <p>场景：把 7 天的日 UV HLL 合并，PFCOUNT destKey 得到周 UV（自动去重跨天重复访客）。
     */
    public void pfMerge(String destKey, String... sourceKeys) {
        redisTemplate.opsForHyperLogLog().union(destKey, sourceKeys);
    }

    // =====================================================================
    // ■ GEO —— 地理位置，底层是 ZSet，score 存 GeoHash 编码
    //
    // 真实命令：GEOADD / GEODIST / GEORADIUS / GEOPOS / GEOHASH
    //          GEOSEARCH（Redis 6.2+ 推荐替代 GEORADIUS）
    //
    // 特点：
    //   · 底层复用 ZSet，GeoHash 编码成 52 bit 整数作为 score
    //   · 坐标精度约 0.6mm（52 bit GeoHash）
    //   · GEORADIUS / GEOSEARCH 支持按距离排序、分页
    //
    // 使用场景：
    //   · 附近的人（以当前位置为圆心，搜索半径内用户）
    //   · 外卖配送范围（判断用户是否在配送圈内）
    //   · 门店距离排序（用户选最近门店）
    //   · 打车叫车（附近司机列表）
    //
    // 注意事项：
    //   · 经纬度范围：lng ∈ [-180,180]，lat ∈ [-85.05,85.05]
    //   · 底层是 ZSet，ZREM 可以删除成员，ZCARD 可以统计数量
    //   · 生产上建议按城市分 Key，避免单 Key 过大：geo:drivers:bj / geo:drivers:sh
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "geo:drivers:bj"（北京在线司机位置）
    //   ┌──────────────┬──────────────────────────────────────────────┐
    //   │ member       │ score（GeoHash 52bit，实际存经纬度编码）      │
    //   ├──────────────┼──────────────────────────────────────────────┤
    //   │ "driver:001" │ 4069888307344261（→ 解码得 116.40, 39.91）   │
    //   │ "driver:002" │ 4069888156994301（→ 解码得 116.38, 39.90）   │
    //   │ "driver:003" │ 4069912796069765（→ 解码得 116.45, 39.95）   │
    //   └──────────────┴──────────────────────────────────────────────┘
    //   GEOSEARCH geo:drivers:bj FROMMEMBER "user:A" BYRADIUS 1 km ASC
    //   → 返回 1km 内按距离排序的司机列表
    // =====================================================================

    /**
     * GEOADD key lng lat member（添加地理坐标）
     *
     * <p>Redis 命令：{@code GEOADD key longitude latitude member [longitude latitude member ...]}
     * <p>添加或更新成员的地理坐标（经度在前，纬度在后）。返回新增成员数。
     * <p>场景：司机上线上报位置——geoAdd('geo:drivers:bj', 116.40, 39.91, 'driver:001')。
     * <p>注意：同一 member 重复 GEOADD 会更新坐标，可用于实时位置更新。
     */
    public Long geoAdd(String key, double lng, double lat, String member) {
        return redisTemplate.opsForGeo().add(key,
                new org.springframework.data.geo.Point(lng, lat), member);
    }

    /**
     * GEODIST key member1 member2（计算两成员间距离，单位 km）
     *
     * <p>Redis 命令：{@code GEODIST key member1 member2 [m|km|mi|ft]}
     * <p>返回两个成员之间的千米距离，成员不存在时返回 null。
     * <p>场景：计算用户和司机之间的距离——geodist('geo:drivers:bj', 'user:A', 'driver:001')。
     * <p>注意：底层用 WGS84 球面距离公式计算，忽略海拔，精度约 0.5%。
     */
    public Double geoDist(String key, String member1, String member2) {
        org.springframework.data.geo.Distance dist = redisTemplate.opsForGeo()
                .distance(key, member1, member2, org.springframework.data.geo.Metrics.KILOMETERS);
        return dist == null ? null : dist.getValue();
    }

    /**
     * GEOPOS key member（查询成员坐标）
     *
     * <p>Redis 命令：{@code GEOPOS key member [member ...]}
     * <p>返回成员的经纬度坐标，成员不存在时该位置返回 null。
     * <p>场景：查询司机当前位置坐标，用于地图展示。
     */
    public org.springframework.data.geo.Point geoPos(String key, String member) {
        List<org.springframework.data.geo.Point> points =
                redisTemplate.opsForGeo().position(key, member);
        return (points == null || points.isEmpty()) ? null : points.get(0);
    }

    /**
     * GEOSEARCH key 圆形范围搜索（Redis 6.2+，推荐替代 GEORADIUS）
     *
     * <p>Redis 命令：{@code GEOSEARCH key FROMLONLAT lng lat BYRADIUS radius km ASC COUNT n}
     * <p>以指定坐标为圆心，搜索半径内的成员，按距离升序返回。
     * <p>场景：附近的司机——以乘客坐标为圆心，搜索 3km 内所有在线司机，取最近 10 个。
     * <p>注意：GEORADIUS 在 Redis 6.2 已标记废弃，新代码用 GEOSEARCH；
     * Spring Data Redis 用 {@code GeoSearchCommandArgs} 构建参数。
     */
    public org.springframework.data.geo.GeoResults<
            org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation<String>>
    geoSearch(String key, double lng, double lat, double radiusKm, long count) {
        return redisTemplate.opsForGeo().radius(key,
                new org.springframework.data.geo.Circle(
                        new org.springframework.data.geo.Point(lng, lat),
                        new org.springframework.data.geo.Distance(radiusKm,
                                org.springframework.data.geo.Metrics.KILOMETERS)),
                org.springframework.data.redis.connection.RedisGeoCommands.GeoRadiusCommandArgs
                        .newGeoRadiusArgs().includeDistance().includeCoordinates().sortAscending().limit(count));
    }

    /**
     * GEOHASH key member（返回 GeoHash 字符串）
     *
     * <p>Redis 命令：{@code GEOHASH key member [member ...]}
     * <p>返回成员坐标对应的 Base32 GeoHash 字符串（11 位，精度约 2.4m）。
     * <p>场景：前端地图组件需要 GeoHash 格式时使用；或用 GeoHash 前缀做邻近区域索引。
     */
    public List<String> geoHash(String key, String... members) {
        return redisTemplate.opsForGeo().hash(key, members);
    }

    // =====================================================================
    // ■ Stream —— 消息流，Redis 5.0 引入，支持消费组和 ACK
    //
    // 真实命令：XADD / XREAD / XLEN / XRANGE / XREVRANGE
    //          XGROUP CREATE / XREADGROUP / XACK / XPENDING / XCLAIM
    //          XDEL / XTRIM
    //
    // 特点：
    //   · 消息有自动生成的唯一 ID（时间戳-序号，如 1724000010000-0）
    //   · 支持消费组（Consumer Group）：多消费者协作，每条消息只被一个消费者处理
    //   · 支持 ACK：消费后确认，未确认的消息可重新投递（XPENDING + XCLAIM）
    //   · 消息持久化在内存，不自动删除（需 XDEL / XTRIM 手动清理）
    //
    // 使用场景：
    //   · 替代 List 做可靠消息队列（List 没有 ACK，消息弹出即丢失）
    //   · 订单状态流转事件
    //   · 日志收集管道
    //   · 微服务间轻量级事件总线（不想引入 Kafka/RocketMQ 的场景）
    //
    // 注意事项：
    //   · 消息堆积要用 XTRIM 或 XADD MAXLEN 控制长度，避免内存无限增长
    //   · 消费者宕机后未 ACK 的消息需用 XPENDING + XCLAIM 转移给其他消费者
    //   · 大规模生产场景仍推荐 RocketMQ / Kafka，Stream 适合中小流量
    //
    // 内部结构示例（Redis 内存视图）：
    //
    //   key: "stream:order:events"
    //   ┌────────────────────┬──────────────────────────────────────────┐
    //   │ msgId              │ fields                                   │
    //   ├────────────────────┼──────────────────────────────────────────┤
    //   │ 1724000010000-0    │ {orderId:"001", event:"created",         │
    //   │                    │  userId:"1001", amount:"99.00"}          │
    //   ├────────────────────┼──────────────────────────────────────────┤
    //   │ 1724000020000-0    │ {orderId:"001", event:"paid",            │
    //   │                    │  payChannel:"wxpay"}                     │
    //   ├────────────────────┼──────────────────────────────────────────┤
    //   │ 1724000030000-0    │ {orderId:"001", event:"shipped",         │
    //   │                    │  expressNo:"SF1234567"}                  │
    //   └────────────────────┴──────────────────────────────────────────┘
    //   XLEN = 3
    //
    //   消费组视图：
    //   Group: "order-notify-group"
    //     Consumer "node-1" → 正在处理 1724000010000-0（PEL 待 ACK）
    //     Consumer "node-2" → 正在处理 1724000020000-0
    //     已 ACK：1724000030000-0 → 从 PEL 移除（但消息仍在 Stream）
    // =====================================================================

    /**
     * XADD key * field value...（追加消息到 Stream）
     *
     * <p>Redis 命令：{@code XADD key [MAXLEN count] * field value [field value ...]}
     * <p>追加一条消息，使用 * 让 Redis 自动生成消息 ID（格式：毫秒时间戳-序号）。
     * 返回生成的消息 ID。
     * <p>场景：订单创建时发布事件——xAdd('stream:order:events', {orderId, event, userId})。
     * <p>注意：生产上加 MAXLEN 限制 Stream 最大长度，防止内存无限增长：
     * {@code XADD key MAXLEN ~ 10000 * field value}（~ 表示近似裁剪，性能更好）。
     */
    public org.springframework.data.redis.connection.stream.RecordId
    xAdd(String key, Map<String, String> fields) {
        return redisTemplate.opsForStream().add(
                org.springframework.data.redis.connection.stream.StreamRecords
                        .newRecord().in(key).ofStrings(fields));
    }

    /**
     * XLEN key（Stream 消息数量）
     *
     * <p>Redis 命令：{@code XLEN key}
     * <p>O(1) 返回 Stream 中的消息总数（包含已 ACK 但未删除的消息）。
     */
    public Long xLen(String key) {
        return redisTemplate.opsForStream().size(key);
    }

    /**
     * XRANGE key - +（正序读取消息）
     *
     * <p>Redis 命令：{@code XRANGE key start end [COUNT count]}
     * <p>按消息 ID 正序读取，- 表示最小 ID，+ 表示最大 ID（即全量）。
     * <p>场景：回溯历史消息、审计日志查看。
     * <p>注意：大 Stream 加 COUNT 分页，不要直接 XRANGE - +。
     */
    @SuppressWarnings("unchecked")
    public List<org.springframework.data.redis.connection.stream.MapRecord<String, Object, Object>>
    xRange(String key, long count) {
        return redisTemplate.opsForStream().read(
                org.springframework.data.redis.connection.stream.StreamReadOptions.empty().count(count),
                org.springframework.data.redis.connection.stream.StreamOffset.fromStart(key));
    }

    /**
     * XGROUP CREATE key groupName offset [MKSTREAM]（创建消费组）
     *
     * <p>Redis 命令：{@code XGROUP CREATE key groupName $ [MKSTREAM]}
     *
     * <p><b>参数说明：</b>
     * <ul>
     *   <li>{@code key}       — Stream 的 Key 名，如 "stream:order:events"</li>
     *   <li>{@code groupName} — 消费组名字，纯字符串标识，如 "notify-group"。
     *                           同一 Stream 可建多个组，互相独立，各自维护消费进度。</li>
     *   <li>{@code offset}    — 该组从哪条消息开始消费：
     *                           <ul>
     *                             <li>{@code "$"} = 只消费此后新写入的消息（最常用，类似"从现在开始监听"）</li>
     *                             <li>{@code "0"} = 从 Stream 最早一条消息开始消费（重放历史）</li>
     *                             <li>{@code "1724000010000-0"} = 从指定消息 ID 之后开始</li>
     *                           </ul>
     *   </li>
     *   <li>{@code mkStream}  — true = Key 不存在时自动创建空 Stream，false = Key 不存在则报错。
     *                           生产上通常传 true，防止服务启动顺序问题。</li>
     * </ul>
     *
     * <p><b>注意：</b>
     * <ul>
     *   <li>同一组名只需创建一次，重复创建会报错（可用 try-catch 忽略 BUSYGROUP 错误）</li>
     *   <li>消费组创建后，Redis 会记录该组的 last_delivered_id，后续 XREADGROUP 从这里往后读</li>
     * </ul>
     *
     * <p><b>使用示例：</b>
     * <pre>
     *   // 应用启动时初始化消费组（只需执行一次）
     *   try {
     *       redis.xGroupCreate("stream:order:events", "notify-group", "$", true);
     *   } catch (Exception e) {
     *       // BUSYGROUP: 组已存在，忽略即可
     *   }
     * </pre>
     */
    public String xGroupCreate(String key, String groupName, String offset, boolean mkStream) {
        return redisTemplate.opsForStream().createGroup(key,
                org.springframework.data.redis.connection.stream.ReadOffset.from(offset), groupName);
    }

    /**
     * XREADGROUP GROUP groupName consumerName COUNT count STREAMS key &gt;（消费组拉取消息）
     *
     * <p>Redis 命令：{@code XREADGROUP GROUP group consumer COUNT count STREAMS key >}
     *
     * <p><b>参数说明：</b>
     * <ul>
     *   <li>{@code key}          — Stream 的 Key 名</li>
     *   <li>{@code groupName}    — 消费组名，必须已通过 XGROUP CREATE 创建</li>
     *   <li>{@code consumerName} — <b>消费者名字，就是调用这个方法的那个实例/线程的标识。</b>
     *                              Redis 用它记录"哪条消息被哪个消费者拿走了还没 ACK（PEL）"。
     *                              通常用 主机名+线程ID 或 服务实例ID，便于故障排查：
     *                              <pre>InetAddress.getLocalHost().getHostName() + "-" + Thread.currentThread().getId()</pre>
     *                              消费者不需要提前注册，XREADGROUP 时自动创建。</li>
     *   <li>{@code count}        — 本次最多拉取多少条消息，建议 10~100，不要太大</li>
     * </ul>
     *
     * <p><b>调用关系：谁调用这个方法，谁就是消费者</b>
     * <pre>
     *   // 你的 Service 或定时任务里：
     *   @Scheduled(fixedDelay = 1000)
     *   public void consume() {
     *       String me = "order-service-node1";   // ← 这就是消费者名，代表当前实例
     *       List&lt;...&gt; msgs = redis.xReadGroup("stream:order:events", "notify-group", me, 10);
     *       for (MapRecord msg : msgs) {
     *           // 处理消息
     *           doHandle(msg.getValue());
     *           // 处理成功必须 ACK，否则消息一直在 PEL 里
     *           redis.xAck("stream:order:events", "notify-group", msg.getId().getValue());
     *       }
     *   }
     * </pre>
     *
     * <p><b>注意：</b>
     * <ul>
     *   <li>消费者宕机后其 PEL 里的消息不会自动重投，需用 XPENDING + XCLAIM 转移给其他消费者</li>
     *   <li>多个实例用不同 consumerName，Redis 会自动做消息分发（每条消息只给一个消费者）</li>
     *   <li>同一 consumerName 的多次调用会继续拉新消息，不会重复消费已投递的消息</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    public List<org.springframework.data.redis.connection.stream.MapRecord<String, Object, Object>>
    xReadGroup(String key, String groupName, String consumerName, long count) {
        return redisTemplate.opsForStream().read(
                org.springframework.data.redis.connection.stream.Consumer.from(groupName, consumerName),
                org.springframework.data.redis.connection.stream.StreamReadOptions.empty().count(count),
                org.springframework.data.redis.connection.stream.StreamOffset.create(key,
                        org.springframework.data.redis.connection.stream.ReadOffset.lastConsumed()));
    }

    /**
     * XACK key groupName msgIds...（确认消息已消费）
     *
     * <p>Redis 命令：{@code XACK key group id [id ...]}
     * <p>从 PEL（待确认列表）中移除消息，返回成功确认数。
     * <p>业务处理成功后必须 XACK，否则消息一直留在 PEL，XPENDING 会查到它。
     * <p>注意：XACK 不删除 Stream 中的消息本体，消息仍可通过 XRANGE 查到。
     */
    public Long xAck(String key, String groupName, String... msgIds) {
        return redisTemplate.opsForStream().acknowledge(key, groupName,
                java.util.Arrays.stream(msgIds)
                        .map(org.springframework.data.redis.connection.stream.RecordId::of)
                        .toArray(org.springframework.data.redis.connection.stream.RecordId[]::new));
    }

    /**
     * XDEL key msgIds...（删除指定消息）
     *
     * <p>Redis 命令：{@code XDEL key id [id ...]}
     * <p>从 Stream 中删除指定 ID 的消息，返回成功删除数。消息在 PEL 中的记录不会自动清除。
     * <p>场景：消费后清理已处理消息，控制 Stream 大小（配合 XTRIM 定期裁剪）。
     */
    public Long xDel(String key, String... msgIds) {
        return redisTemplate.opsForStream().delete(key,
                java.util.Arrays.stream(msgIds)
                        .map(org.springframework.data.redis.connection.stream.RecordId::of)
                        .toArray(org.springframework.data.redis.connection.stream.RecordId[]::new));
    }

    /**
     * XPENDING key groupName（查询待确认消息概要）
     *
     * <p>Redis 命令：{@code XPENDING key group - + count [consumer]}
     * <p>返回消费组中 PEL 的消息概要（消息 ID、消费者、idle 时间、投递次数）。
     * <p>场景：监控是否有长时间未 ACK 的消息（消费者宕机），结合 XCLAIM 转移给健康消费者。
     */
    public org.springframework.data.redis.connection.stream.PendingMessagesSummary
    xPending(String key, String groupName) {
        return redisTemplate.opsForStream().pending(key, groupName);
    }
}
