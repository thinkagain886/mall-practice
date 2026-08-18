package com.mall.order.controller;

import com.mall.common.constant.HeaderConstants;
import com.mall.common.result.PageResult;
import com.mall.common.result.Result;
import com.mall.order.dto.OrderVO;
import com.mall.order.dto.SeckillRequest;
import com.mall.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "订单")
@RestController
@RequestMapping("/order")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService orderService;

    @Operation(summary = "秒杀下单")
    @PostMapping("/seckill")
    public Result<OrderVO> seckill(@Valid @RequestBody SeckillRequest request,
                                   @RequestHeader(HeaderConstants.USER_ID) Long userId) {
        return Result.ok(orderService.seckill(userId, request));
    }

    @Operation(summary = "订单详情")
    @GetMapping("/{orderNo}")
    public Result<OrderVO> detail(@PathVariable String orderNo,
                                  @RequestHeader(HeaderConstants.USER_ID) Long userId) {
        return Result.ok(orderService.getByOrderNo(orderNo, userId));
    }

    @Operation(summary = "订单列表")
    @GetMapping("/list")
    public Result<PageResult<OrderVO>> list(@RequestHeader(HeaderConstants.USER_ID) Long userId,
                                            @RequestParam(defaultValue = "1") long current,
                                            @RequestParam(defaultValue = "10") long size) {
        return Result.ok(orderService.list(userId, current, size));
    }

    @Operation(summary = "取消订单")
    @PostMapping("/cancel/{orderNo}")
    public Result<Void> cancel(@PathVariable String orderNo,
                               @RequestHeader(HeaderConstants.USER_ID) Long userId) {
        orderService.cancel(orderNo, userId);
        return Result.ok();
    }
}
