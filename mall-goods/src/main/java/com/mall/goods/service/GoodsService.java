package com.mall.goods.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mall.common.result.PageResult;
import com.mall.goods.dto.GoodsDetailResponse;
import com.mall.goods.dto.SeckillGoodsResponse;

public interface GoodsService {
    GoodsDetailResponse getGoodsDetail(Long goodsId);

    SeckillGoodsResponse getSeckillGoods(Long goodsId);

    boolean deductStock(Long goodsId, int count);

    void restoreStock(Long goodsId, int count);

    PageResult<GoodsDetailResponse> list(long current, long size);

    void warmup();
}
