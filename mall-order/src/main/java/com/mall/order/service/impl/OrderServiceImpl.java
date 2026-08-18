package com.mall.order.service.impl;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import com.alibaba.csp.sentinel.slots.system.SystemBlockException;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mall.common.constant.RedisKeys;
import com.mall.common.exception.BizException;
import com.mall.common.result.PageResult;
import com.mall.common.result.Result;
import com.mall.common.result.ResultCode;
import com.mall.order.check.CheckResult;
import com.mall.order.check.OrderCheckChain;
import com.mall.order.config.SentinelConfig;
import com.mall.order.dto.OrderVO;
import com.mall.order.dto.SeckillRequest;
import com.mall.order.entity.OrderInfo;
import com.mall.order.feign.GoodsFeignClient;
import com.mall.order.feign.SeckillGoodsDTO;
import com.mall.order.mapper.OrderInfoMapper;
import com.mall.order.metrics.SeckillMetrics;
import com.mall.order.mq.OrderCreatedMsg;
import com.mall.order.mq.OrderTimeoutMsg;
import com.mall.order.promotion.DynamicPromotionService;
import com.mall.order.promotion.OrderContext;
import com.mall.order.service.OrderService;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {
    private final OrderInfoMapper orderInfoMapper;
    private final GoodsFeignClient goodsFeignClient;
    private final OrderCheckChain orderCheckChain;
    private final DynamicPromotionService promotionService;
    private final StringRedisTemplate redisTemplate;
    private final RedissonClient redissonClient;
    private final ThreadPoolExecutor seckillExecutor;
    private final RocketMQTemplate rocketMQTemplate;
    private final SeckillMetrics seckillMetrics;
    private final ObjectMapper objectMapper;

    @Override
    @SentinelResource(value = SentinelConfig.SECKILL_RESOURCE, blockHandler = "seckillBlock", fallback = "seckillFallback")
    public OrderVO seckill(Long userId, SeckillRequest request) {
        Timer.Sample sample = seckillMetrics.start();
        try {
            Result<SeckillGoodsDTO> goodsResult = goodsFeignClient.seckill(request.goodsId());
            SeckillGoodsDTO goods = extract(goodsResult);
            if (goods == null) {
                seckillMetrics.fail("system_error");
                throw new BizException("商品服务不可用");
            }
            OrderContext ctx = new OrderContext();
            ctx.setUserId(userId);
            ctx.setGoodsId(request.goodsId());
            ctx.setStartTime(goods.startTime());
            ctx.setEndTime(goods.endTime());
            ctx.setSeckillPrice(goods.seckillPrice());
            ctx.setOriginalAmount(goods.seckillPrice());
            ctx.setTotalAmount(goods.seckillPrice());
            ctx.setRedisStock(goods.stock());

            CheckResult check = orderCheckChain.execute(request, ctx);
            if (!check.success()) {
                seckillMetrics.fail(mapReason(check.failReason()));
                throw new BizException(check.failReason());
            }

            CompletableFuture<OrderVO> future = CompletableFuture.supplyAsync(
                    () -> doSeckill(userId, request, ctx), seckillExecutor);
            OrderVO vo = future.get(3, TimeUnit.SECONDS);
            seckillMetrics.success();
            return vo;
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            seckillMetrics.fail("system_error");
            log.error("seckill error userId={} goodsId={}", userId, request.goodsId(), ex);
            throw new BizException("秒杀失败");
        } finally {
            seckillMetrics.record(sample);
        }
    }

    private OrderVO doSeckill(Long userId, SeckillRequest request, OrderContext ctx) {
        RLock lock = redissonClient.getLock(RedisKeys.seckillLock(request.goodsId(), userId));
        try {
            if (!lock.tryLock(1, 5, TimeUnit.SECONDS)) {
                throw new BizException("请勿重复提交");
            }
            Result<Boolean> deducted = goodsFeignClient.deductStock(Map.of("goodsId", request.goodsId(), "count", 1));
            if (deducted == null || deducted.getData() == null || !Boolean.TRUE.equals(deducted.getData())) {
                seckillMetrics.fail("stock_empty");
                throw new BizException(ResultCode.STOCK_EMPTY);
            }
            promotionService.applyPromotion(ctx);
            BigDecimal payAmount = ctx.getTotalAmount().subtract(ctx.getDiscountAmount()).max(BigDecimal.ZERO);
            OrderInfo order = new OrderInfo();
            order.setOrderNo("O" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
            order.setUserId(userId);
            order.setGoodsId(request.goodsId());
            order.setAmount(payAmount);
            order.setDiscountAmount(ctx.getDiscountAmount());
            order.setStatus(0);
            orderInfoMapper.insert(order);
            redisTemplate.opsForValue().set(RedisKeys.seckillBought(request.goodsId(), userId), "1", Duration.ofDays(1));
            try {
                rocketMQTemplate.convertAndSend("order-created-topic", new OrderCreatedMsg(order.getOrderNo(), userId, request.goodsId()));
                rocketMQTemplate.syncSend("order-timeout-topic",
                        MessageBuilder.withPayload(new OrderTimeoutMsg(order.getOrderNo(), request.goodsId())).build(),
                        3000, 16);
            } catch (Exception mqEx) {
                log.warn("mq send fail orderNo={}", order.getOrderNo(), mqEx);
            }
            log.info("seckill success orderNo={} userId={} amount={}", order.getOrderNo(), userId, payAmount);
            return toVo(order);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("秒杀中断");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    public OrderVO seckillBlock(Long userId, SeckillRequest request, BlockException ex) {
        String reason = switch (ex) {
            case FlowException ignored -> "rate_limit";
            case DegradeException ignored -> "degrade";
            case SystemBlockException ignored -> "system_block";
            default -> "rate_limit";
        };
        seckillMetrics.fail(reason);
        throw new BizException(ResultCode.TOO_MANY_REQUESTS);
    }

    public OrderVO seckillFallback(Long userId, SeckillRequest request, Throwable ex) {
        if (ex instanceof BizException biz) {
            throw biz;
        }
        seckillMetrics.fail("system_error");
        throw new BizException("秒杀降级");
    }

    @Override
    public OrderVO getByOrderNo(String orderNo, Long userId) {
        OrderInfo order = orderInfoMapper.selectOne(Wrappers.<OrderInfo>lambdaQuery()
                .eq(OrderInfo::getOrderNo, orderNo).eq(OrderInfo::getUserId, userId));
        if (order == null) {
            throw new BizException(ResultCode.NOT_FOUND);
        }
        return toVo(order);
    }

    @Override
    public PageResult<OrderVO> list(Long userId, long current, long size) {
        Page<OrderInfo> page = orderInfoMapper.selectPage(new Page<>(current, size),
                Wrappers.<OrderInfo>lambdaQuery().eq(OrderInfo::getUserId, userId).orderByDesc(OrderInfo::getCreateTime));
        List<OrderVO> records = page.getRecords().stream().map(this::toVo).toList();
        return new PageResult<>(page.getTotal(), page.getCurrent(), page.getSize(), records);
    }

    @Override
    public void cancel(String orderNo, Long userId) {
        OrderInfo order = orderInfoMapper.selectOne(Wrappers.<OrderInfo>lambdaQuery()
                .eq(OrderInfo::getOrderNo, orderNo).eq(OrderInfo::getUserId, userId));
        if (order == null) {
            throw new BizException(ResultCode.NOT_FOUND);
        }
        timeoutCancel(orderNo, order.getGoodsId());
    }

    @Override
    public void markPaid(String orderNo) {
        int rows = orderInfoMapper.markPaid(orderNo);
        log.info("mark paid orderNo={} rows={}", orderNo, rows);
    }

    @Override
    public void timeoutCancel(String orderNo, Long goodsId) {
        int rows = orderInfoMapper.markCanceled(orderNo);
        if (rows > 0) {
            goodsFeignClient.restoreStock(Map.of("goodsId", goodsId, "count", 1));
            log.info("timeout cancel restored stock orderNo={}", orderNo);
        }
    }

    private SeckillGoodsDTO extract(Result<SeckillGoodsDTO> result) {
        if (result == null || result.getData() == null) {
            return null;
        }
        Object data = result.getData();
        if (data instanceof SeckillGoodsDTO dto) {
            return dto;
        }
        return objectMapper.convertValue(data, SeckillGoodsDTO.class);
    }

    private String mapReason(String fail) {
        if (fail == null) {
            return "system_error";
        }
        if (fail.contains("库存")) {
            return "stock_empty";
        }
        return "system_error";
    }

    private OrderVO toVo(OrderInfo order) {
        return new OrderVO(order.getOrderNo(), order.getUserId(), order.getGoodsId(), order.getAmount(), order.getStatus());
    }
}
