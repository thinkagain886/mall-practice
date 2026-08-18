package com.mall.goods.controller;

import com.mall.common.constant.RedisKeys;
import com.mall.common.result.Result;
import com.mall.goods.fault.GoodsDetailFaultSwitcher;
import com.mall.goods.service.GoodsLocalCacheService;
import com.mall.goods.service.GoodsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 商品侧故障注入（非 prod）。详情随机 500 用于 Grafana 5xx / 网关重试演练。
 */
@Slf4j
@Tag(name = "商品故障")
@Profile("!prod")
@RestController
@RequestMapping("/fault/goods")
@RequiredArgsConstructor
public class GoodsFaultController {
    private final StringRedisTemplate redisTemplate;
    private final GoodsService goodsService;
    private final GoodsLocalCacheService localCache;
    private final GoodsDetailFaultSwitcher detailFaultSwitcher;

    @Operation(summary = "清空 L1+L2 详情缓存以模拟击穿")
    @GetMapping("/cache-miss")
    public Result<Void> cacheMiss(@RequestParam Long goodsId) {
        localCache.evict(goodsId);
        redisTemplate.delete(RedisKeys.goodsDetail(goodsId));
        goodsService.getGoodsDetail(goodsId);
        return Result.ok();
    }

    @Operation(summary = "只清 Caffeine L1，下次应打到 Redis L2")
    @GetMapping("/l1-evict")
    public Result<Map<String, Object>> l1Evict(@RequestParam Long goodsId) {
        localCache.evict(goodsId);
        var detail = goodsService.getGoodsDetail(goodsId);
        return Result.ok(Map.of("goodsId", goodsId, "name", detail.name(), "hint", "看日志 goods L2 hit"));
    }

    @Operation(summary = "清空全部 Caffeine L1")
    @GetMapping("/l1-clear")
    public Result<Void> l1Clear() {
        localCache.clear();
        return Result.ok();
    }

    @Operation(summary = "把秒杀库存打到0")
    @GetMapping("/stock-empty")
    public Result<Void> stockEmpty(@RequestParam Long goodsId) {
        redisTemplate.opsForValue().set(RedisKeys.seckillStock(goodsId), "0");
        return Result.ok();
    }

    /**
     * 打开/关闭商品详情随机 HTTP 500。
     * 例：rate=0.3 → 约 30% 详情失败；rate=0 → 关闭。
     */
    @Operation(summary = "商品详情按概率返回 HTTP 500；rate=0 关闭")
    @GetMapping("/detail-error")
    public Result<Map<String, Object>> detailError(@RequestParam(defaultValue = "0.3") double rate) {
        detailFaultSwitcher.setErrorRate(rate);
        log.warn("goods detail fault rate set to {}", rate);
        return Result.ok(Map.of(
                "errorRate", detailFaultSwitcher.getErrorRate(),
                "hint", rate <= 0
                        ? "已关闭"
                        : "刷 /api/goods/{id} 或页面详情；Grafana Error rate(5xx) 应抬升"
        ));
    }

    @Operation(summary = "查询当前详情故障概率")
    @GetMapping("/detail-error/status")
    public Result<Map<String, Object>> detailErrorStatus() {
        return Result.ok(Map.of("errorRate", detailFaultSwitcher.getErrorRate()));
    }
}
