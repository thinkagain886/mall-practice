package com.mall.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mall.order.entity.OrderInfo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderInfoMapper extends BaseMapper<OrderInfo> {
    @Update("UPDATE order_info SET status = 1, version = version + 1 WHERE order_no = #{orderNo} AND status = 0 AND is_deleted = 0")
    int markPaid(@Param("orderNo") String orderNo);

    @Update("UPDATE order_info SET status = 2, version = version + 1 WHERE order_no = #{orderNo} AND status = 0 AND is_deleted = 0")
    int markCanceled(@Param("orderNo") String orderNo);
}
