package com.mall.goods.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mall.common.constant.RedisKeys;
import com.mall.common.exception.BizException;
import com.mall.common.result.PageResult;
import com.mall.common.result.ResultCode;
import com.mall.goods.config.GoodsCacheProperties;
import com.mall.goods.dto.GoodsDetailResponse;
import com.mall.goods.dto.SeckillGoodsResponse;
import com.mall.goods.entity.Goods;
import com.mall.goods.entity.SeckillGoods;
import com.mall.goods.mapper.GoodsMapper;
import com.mall.goods.mapper.SeckillGoodsMapper;
import com.mall.goods.metrics.GoodsMetrics;
import com.mall.goods.service.GoodsLocalCacheService;
import com.mall.goods.service.GoodsService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class GoodsServiceImpl implements GoodsService {
    private static final String NULL_CACHE = "NULL";
    private final GoodsMapper goodsMapper;
    private final SeckillGoodsMapper seckillGoodsMapper;
    private final StringRedisTemplate redisTemplate;
    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final GoodsMetrics goodsMetrics;
    private final GoodsLocalCacheService localCache;
    private final GoodsCacheProperties cacheProperties;
    private final DefaultRedisScript<Long> deductScript = loadScript();

    private static DefaultRedisScript<Long> loadScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptSource(new ResourceScriptSource(new ClassPathResource("lua/deduct_stock.lua")));
        script.setResultType(Long.class);
        return script;
    }

    @PostConstruct
    @Override
    public void warmup() {
        List<SeckillGoods> list = seckillGoodsMapper.selectList(Wrappers.emptyWrapper());
        for (SeckillGoods item : list) {
            redisTemplate.opsForValue().set(RedisKeys.seckillStock(item.getGoodsId()), String.valueOf(item.getStock()));
            log.info("warmup seckill stock goodsId={} stock={}", item.getGoodsId(), item.getStock());
        }
    }

    /**
     * 热点读：Caffeine L1 -> Redis L2 -> DB（Redisson 防击穿）。
     * 秒杀库存仍只走 Redis+Lua，不进本地缓存（多实例强一致）。
     */
    @Override
    public GoodsDetailResponse getGoodsDetail(Long goodsId) {
        // ── L1：Caffeine 本地缓存（进程内，纳秒级） ──
        // 命中直接返回，不走网络，适合秒杀级高并发读
        GoodsDetailResponse local = localCache.get(goodsId);
        if (local != null) {
            goodsMetrics.l1Hit();
            log.info("goods L1 hit goodsId={}", goodsId);
            return local;
        }
        // L1 未命中，需要往下查 L2（Redis）
        goodsMetrics.l1Miss();

        // ── L2：Redis 分布式缓存（跨进程共享，毫秒级） ──
        // Redis 里存三种状态：正常 JSON / "NULL"（空值缓存）/ 不存在
        String key = RedisKeys.goodsDetail(goodsId);
        String cached = redisTemplate.opsForValue().get(key);

        // 用 switch 表达式把 Redis 返回值翻译成三种缓存状态：
        //   ""         → MISS：Key 不存在，缓存没命中，要继续查 DB
        //   "NULL"     → EMPTY：命中了空值缓存，说明 DB 里也没有，直接抛异常（防缓存穿透）
        //   其他 JSON   → HIT：命中了正常数据
        CacheState state = switch (Optional.ofNullable(cached).orElse("")) {
            case "" -> CacheState.MISS;
            case NULL_CACHE -> CacheState.EMPTY;
            default -> CacheState.HIT;
        };
        return switch (state) {
            case HIT -> {
                goodsMetrics.l2Hit();
                log.info("goods L2 hit goodsId={}", goodsId);
                // 反序列化 JSON → 回填 L1，下次请求直接命中本地缓存
                GoodsDetailResponse resp = readJson(cached);
                localCache.put(goodsId, resp);
                yield resp;
            }
            case EMPTY -> {
                // 命中空值缓存 → DB 里确认没有这个商品，直接返回 404
                // 也算 L2 命中（省了一次 DB 查询，防穿透的目的达到了）
                goodsMetrics.l2Hit();
                throw new BizException(ResultCode.NOT_FOUND);
            }
            // L1、L2 都没命中 → 加分布式锁查 DB（防缓存击穿）
            case MISS -> loadFromDb(goodsId, key);
        };
    }

    private GoodsDetailResponse loadFromDb(Long goodsId, String key) {
        goodsMetrics.l2Miss();
        log.info("goods L2 miss -> DB goodsId={}", goodsId);
        RLock lock = redissonClient.getLock(RedisKeys.goodsLock(goodsId));
        try {
            if (!lock.tryLock(1, 3, TimeUnit.SECONDS)) {
                throw new BizException("系统繁忙");
            }
            GoodsDetailResponse againLocal = localCache.get(goodsId);
            if (againLocal != null) {
                return againLocal;
            }
            String again = redisTemplate.opsForValue().get(key);
            if (again != null && !NULL_CACHE.equals(again)) {
                GoodsDetailResponse resp = readJson(again);
                localCache.put(goodsId, resp);
                return resp;
            }
            if (NULL_CACHE.equals(again)) {
                throw new BizException(ResultCode.NOT_FOUND);
            }
            Goods goods = goodsMapper.selectById(goodsId);
            if (goods == null) {
                redisTemplate.opsForValue().set(key, NULL_CACHE, Duration.ofMinutes(cacheProperties.getRedisNullTtlMinutes()));
                throw new BizException(ResultCode.NOT_FOUND);
            }
            GoodsDetailResponse resp = toDetail(goods);
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(resp),
                    Duration.ofMinutes(cacheProperties.getRedisTtlMinutes()));
            localCache.put(goodsId, resp);
            return resp;
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("query goods fail goodsId={}", goodsId, ex);
            throw new BizException("查询商品失败");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    public SeckillGoodsResponse getSeckillGoods(Long goodsId) {
        SeckillGoods sg = seckillGoodsMapper.selectOne(Wrappers.<SeckillGoods>lambdaQuery().eq(SeckillGoods::getGoodsId, goodsId));
        if (sg == null) {
            throw new BizException(ResultCode.NOT_FOUND);
        }
        String stock = redisTemplate.opsForValue().get(RedisKeys.seckillStock(goodsId));
        int redisStock = stock == null ? sg.getStock() : Integer.parseInt(stock);
        return new SeckillGoodsResponse(sg.getGoodsId(), sg.getSeckillPrice(), redisStock, sg.getStartTime(), sg.getEndTime());
    }

    @Override
    public boolean deductStock(Long goodsId, int count) {
        Long result = redisTemplate.execute(
                deductScript,
                Collections.singletonList(RedisKeys.seckillStock(goodsId)),
                String.valueOf(count)
        );
        if (result == null || result <= 0) {
            log.warn("lua deduct fail goodsId={} result={}", goodsId, result);
            return false;
        }
        int rows = seckillGoodsMapper.deductDb(goodsId, count);
        log.info("deduct stock goodsId={} count={} dbRows={}", goodsId, count, rows);
        return true;
    }

    @Override
    public void restoreStock(Long goodsId, int count) {
        redisTemplate.opsForValue().increment(RedisKeys.seckillStock(goodsId), count);
        seckillGoodsMapper.restoreDb(goodsId, count);
        log.info("restore stock goodsId={} count={}", goodsId, count);
    }

    @Override
    public PageResult<GoodsDetailResponse> list(long current, long size) {
        Page<Goods> page = goodsMapper.selectPage(new Page<>(current, size), Wrappers.emptyWrapper());
        List<GoodsDetailResponse> records = page.getRecords().stream().map(this::toDetail).toList();
        return new PageResult<>(page.getTotal(), page.getCurrent(), page.getSize(), records);
    }

    private GoodsDetailResponse toDetail(Goods goods) {
        return new GoodsDetailResponse(goods.getId(), goods.getName(), goods.getPrice(), goods.getStock(), goods.getDescription(), goods.getStatus());
    }

    private GoodsDetailResponse readJson(String cached) {
        try {
            return objectMapper.readValue(cached, GoodsDetailResponse.class);
        } catch (Exception ex) {
            throw new BizException("缓存解析失败");
        }
    }

    private enum CacheState { HIT, MISS, EMPTY }
}
