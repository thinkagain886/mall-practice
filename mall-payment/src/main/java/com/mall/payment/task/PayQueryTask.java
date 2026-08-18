package com.mall.payment.task;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mall.common.constant.RedisKeys;
import com.mall.payment.entity.PayOrder;
import com.mall.payment.mapper.PayOrderMapper;
import com.mall.payment.service.PayNotifyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class PayQueryTask {
    private final PayOrderMapper payOrderMapper;
    private final PayNotifyService payNotifyService;
    private final RedissonClient redissonClient;

    @Scheduled(fixedDelay = 60_000)
    public void compensate() {
        RLock lock = redissonClient.getLock(RedisKeys.payQueryLock());
        try {
            if (!lock.tryLock(0, 50, TimeUnit.SECONDS)) {
                return;
            }
            LocalDateTime now = LocalDateTime.now();
            List<PayOrder> list = payOrderMapper.selectList(Wrappers.<PayOrder>lambdaQuery()
                    .eq(PayOrder::getPayStatus, 0)
                    .le(PayOrder::getCreateTime, now.minusMinutes(5))
                    .ge(PayOrder::getCreateTime, now.minusMinutes(30)));
            for (PayOrder pay : list) {
                try {
                    payNotifyService.compensateQuery(pay);
                } catch (Exception ex) {
                    log.warn("compensate fail payNo={}", pay.getPayNo(), ex);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Scheduled(fixedDelay = 300_000)
    public void closeTimeout() {
        RLock lock = redissonClient.getLock(RedisKeys.payQueryLock() + ":close");
        try {
            if (!lock.tryLock(0, 50, TimeUnit.SECONDS)) {
                return;
            }
            List<PayOrder> list = payOrderMapper.selectList(Wrappers.<PayOrder>lambdaQuery()
                    .eq(PayOrder::getPayStatus, 0)
                    .le(PayOrder::getCreateTime, LocalDateTime.now().minusMinutes(30)));
            for (PayOrder pay : list) {
                payOrderMapper.markClosed(pay.getPayNo());
                log.info("close timeout payNo={}", pay.getPayNo());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
