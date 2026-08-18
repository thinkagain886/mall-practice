package com.mall.order.service;

import com.mall.common.result.PageResult;
import com.mall.order.dto.OrderVO;
import com.mall.order.dto.SeckillRequest;

public interface OrderService {
    OrderVO seckill(Long userId, SeckillRequest request);

    OrderVO getByOrderNo(String orderNo, Long userId);

    PageResult<OrderVO> list(Long userId, long current, long size);

    void cancel(String orderNo, Long userId);

    void markPaid(String orderNo);

    void timeoutCancel(String orderNo, Long goodsId);
}
