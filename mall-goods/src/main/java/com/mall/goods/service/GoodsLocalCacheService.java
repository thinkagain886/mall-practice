package com.mall.goods.service;

import com.mall.goods.dto.GoodsDetailResponse;

public interface GoodsLocalCacheService {
    GoodsDetailResponse get(Long goodsId);

    void put(Long goodsId, GoodsDetailResponse detail);

    void evict(Long goodsId);

    void clear();
}
