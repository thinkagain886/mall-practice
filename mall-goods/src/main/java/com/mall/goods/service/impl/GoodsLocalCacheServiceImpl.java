package com.mall.goods.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.mall.goods.dto.GoodsDetailResponse;
import com.mall.goods.service.GoodsLocalCacheService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GoodsLocalCacheServiceImpl implements GoodsLocalCacheService {
    private final Cache<Long, GoodsDetailResponse> goodsDetailLocalCache;

    @Override
    public GoodsDetailResponse get(Long goodsId) {
        return goodsDetailLocalCache.getIfPresent(goodsId);
    }

    @Override
    public void put(Long goodsId, GoodsDetailResponse detail) {
        goodsDetailLocalCache.put(goodsId, detail);
    }

    @Override
    public void evict(Long goodsId) {
        goodsDetailLocalCache.invalidate(goodsId);
    }

    @Override
    public void clear() {
        goodsDetailLocalCache.invalidateAll();
    }
}
