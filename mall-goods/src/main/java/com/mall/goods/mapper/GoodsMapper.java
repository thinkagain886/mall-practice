package com.mall.goods.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mall.goods.entity.Goods;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface GoodsMapper extends BaseMapper<Goods> {
}
