package com.mall.goods.controller;

import com.mall.common.result.PageResult;
import com.mall.common.result.Result;
import com.mall.goods.dto.DeductStockRequest;
import com.mall.goods.dto.GoodsDetailResponse;
import com.mall.goods.dto.SeckillGoodsResponse;
import com.mall.goods.fault.GoodsDetailFaultSwitcher;
import com.mall.goods.service.GoodsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@Tag(name = "商品")
@RestController
@RequestMapping("/goods")
@RequiredArgsConstructor
public class GoodsController {
    private final GoodsService goodsService;
    private final GoodsDetailFaultSwitcher detailFaultSwitcher;

    @Operation(summary = "商品详情（带缓存）")
    @GetMapping("/{goodsId}")
    public Result<GoodsDetailResponse> detail(@PathVariable Long goodsId) {
        // 故障开关打开时按概率抛错 → GlobalExceptionHandler → 真正 HTTP 500（进 Prometheus 5xx）
        if (detailFaultSwitcher.shouldFail()) {
            log.warn("fault inject goods detail 500 goodsId={} rate={}", goodsId, detailFaultSwitcher.getErrorRate());
            throw new IllegalStateException("fault-inject goods detail 500 goodsId=" + goodsId);
        }
        return Result.ok(goodsService.getGoodsDetail(goodsId));
    }

    @Operation(summary = "秒杀商品")
    @GetMapping("/seckill/{goodsId}")
    public Result<SeckillGoodsResponse> seckill(@PathVariable Long goodsId) {
        return Result.ok(goodsService.getSeckillGoods(goodsId));
    }

    @Operation(summary = "内部扣库存")
    @PostMapping("/deduct-stock")
    public Result<Boolean> deduct(@Valid @RequestBody DeductStockRequest request) {
        return Result.ok(goodsService.deductStock(request.goodsId(), request.count()));
    }

    @Operation(summary = "内部还库存")
    @PostMapping("/restore-stock")
    public Result<Void> restore(@Valid @RequestBody DeductStockRequest request) {
        goodsService.restoreStock(request.goodsId(), request.count());
        return Result.ok();
    }

    @Operation(summary = "商品分页")
    @GetMapping("/list")
    public Result<PageResult<GoodsDetailResponse>> list(@RequestParam(defaultValue = "1") long current,
                                                        @RequestParam(defaultValue = "10") long size) {
        return Result.ok(goodsService.list(current, size));
    }
}
