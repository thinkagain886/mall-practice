package com.mall.order.feign;

import com.mall.common.result.Result;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

@FeignClient(name = "mall-goods", fallbackFactory = GoodsFeignClient.GoodsFallbackFactory.class)
public interface GoodsFeignClient {

    @GetMapping("/goods/seckill/{goodsId}")
    Result<SeckillGoodsDTO> seckill(@PathVariable("goodsId") Long goodsId);

    @PostMapping("/goods/deduct-stock")
    Result<Boolean> deductStock(@RequestBody Map<String, Object> body);

    @PostMapping("/goods/restore-stock")
    Result<Void> restoreStock(@RequestBody Map<String, Object> body);

    @Component
    class GoodsFallbackFactory implements FallbackFactory<GoodsFeignClient> {
        @Override
        public GoodsFeignClient create(Throwable cause) {
            return new GoodsFeignClient() {
                @Override
                public Result<SeckillGoodsDTO> seckill(Long goodsId) {
                    return Result.fail("商品服务降级");
                }

                @Override
                public Result<Boolean> deductStock(Map<String, Object> body) {
                    return Result.ok(false);
                }

                @Override
                public Result<Void> restoreStock(Map<String, Object> body) {
                    return Result.fail("还库存降级");
                }
            };
        }
    }
}
