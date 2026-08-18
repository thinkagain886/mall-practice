package com.mall.payment.mq;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mall.payment.entity.PayOrder;
import com.mall.payment.mapper.PayOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionState;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQTransactionListener
public class PaymentTransactionListener implements RocketMQLocalTransactionListener {
    private final PayOrderMapper payOrderMapper;

    @Override
    public RocketMQLocalTransactionState executeLocalTransaction(Message msg, Object arg) {
        String payNo = arg == null ? null : arg.toString();
        return check(payNo);
    }

    @Override
    public RocketMQLocalTransactionState checkLocalTransaction(Message msg) {
        Object payNo = msg.getHeaders().get("payNo");
        return check(payNo == null ? null : payNo.toString());
    }

    private RocketMQLocalTransactionState check(String payNo) {
        if (payNo == null) {
            return RocketMQLocalTransactionState.UNKNOWN;
        }
        PayOrder order = payOrderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery().eq(PayOrder::getPayNo, payNo));
        if (order != null && order.getPayStatus() != null && order.getPayStatus() == 1) {
            return RocketMQLocalTransactionState.COMMIT;
        }
        return RocketMQLocalTransactionState.ROLLBACK;
    }
}
