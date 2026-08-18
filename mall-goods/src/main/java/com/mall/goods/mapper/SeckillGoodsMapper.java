package com.mall.goods.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mall.goods.entity.SeckillGoods;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SeckillGoodsMapper extends BaseMapper<SeckillGoods> {
    @Update("UPDATE seckill_goods SET stock = stock - #{count}, version = version + 1 WHERE goods_id = #{goodsId} AND stock >= #{count} AND is_deleted = 0")
    int deductDb(@Param("goodsId") Long goodsId, @Param("count") int count);

    @Update("UPDATE seckill_goods SET stock = stock + #{count}, version = version + 1 WHERE goods_id = #{goodsId} AND is_deleted = 0")
    int restoreDb(@Param("goodsId") Long goodsId, @Param("count") int count);
}
