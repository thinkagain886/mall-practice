package com.mall.payment.service;

import com.mall.common.constant.RedisKeys;
import com.mall.common.exception.BizException;
import com.mall.payment.config.WxPayProperties;
import com.mall.payment.dto.CreatePayRequest;
import com.mall.payment.dto.PayVO;
import com.mall.payment.entity.PayOrder;
import com.mall.payment.mapper.PayOrderMapper;
import com.mall.payment.mq.PaymentSuccessMsg;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class PayNotifyService {
    private final PayOrderMapper payOrderMapper;
    private final WxPayService wxPayService;
    private final WxPayProperties wxPayProperties;
    private final RedissonClient redissonClient;
    private final RocketMQTemplate rocketMQTemplate;

    public PayVO create(Long userId, CreatePayRequest request) {
        PayOrder pay = new PayOrder();
        pay.setPayNo("P" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        pay.setOrderNo(request.orderNo());
        pay.setUserId(userId);
        pay.setAmount(request.amount());
        pay.setPayStatus(0);
        payOrderMapper.insert(pay);
        String codeUrl = wxPayService.nativePay(pay.getPayNo(), "seckill-" + request.orderNo(), request.amount().toPlainString());
        log.info("pay created payNo={} orderNo={} userId={}", pay.getPayNo(), request.orderNo(), userId);
        return new PayVO(pay.getPayNo(), codeUrl, pay.getPayStatus());
    }

    public PayVO status(String payNo) {
        PayOrder pay = mustGet(payNo);
        return new PayVO(pay.getPayNo(), null, pay.getPayStatus());
    }

    public void handleNotify(Map<String, Object> body) {
        String payNo = String.valueOf(body.get("out_trade_no"));
        String state = String.valueOf(body.getOrDefault("trade_state", "SUCCESS"));
        String txId = String.valueOf(body.getOrDefault("transaction_id", ""));
        RLock lock = redissonClient.getLock(RedisKeys.payNotifyLock(payNo));
        try {
            if (!lock.tryLock(3, 30, TimeUnit.SECONDS)) {
                return;
            }
            PayOrder pay = mustGet(payNo);
            if (pay.getPayStatus() != null && pay.getPayStatus() == 1) {
                log.info("notify idempotent already success payNo={}", payNo);
                return;
            }
            if (!"SUCCESS".equals(state)) {
                return;
            }
            int rows = payOrderMapper.markPaid(payNo, txId);
            if (rows == 0) {
                log.info("notify optimistic skip payNo={}", payNo);
                return;
            }
            rocketMQTemplate.sendMessageInTransaction(
                    "payment-success-topic",
                    MessageBuilder.withPayload(new PaymentSuccessMsg(pay.getOrderNo(), payNo))
                            .setHeader("payNo", payNo)
                            .build(),
                    payNo);
            log.info("notify success payNo={} orderNo={}", payNo, pay.getOrderNo());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    public void compensateQuery(PayOrder pay) {
        Map<String, Object> remote = wxPayService.query(pay.getPayNo());
        if (remote != null && "SUCCESS".equals(String.valueOf(remote.get("trade_state")))) {
            handleNotify(Map.of(
                    "out_trade_no", pay.getPayNo(),
                    "trade_state", "SUCCESS",
                    "transaction_id", remote.getOrDefault("transaction_id", "compensate")
            ));
        }
    }

    public WxPayProperties properties() {
        return wxPayProperties;
    }

    private PayOrder mustGet(String payNo) {
        PayOrder pay = payOrderMapper.selectOne(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<PayOrder>lambdaQuery().eq(PayOrder::getPayNo, payNo));
        if (pay == null) {
            throw new BizException("支付单不存在");
        }
        return pay;
    }
}
