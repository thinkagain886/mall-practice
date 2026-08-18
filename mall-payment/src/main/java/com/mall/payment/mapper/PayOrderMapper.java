package com.mall.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mall.payment.entity.PayOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PayOrderMapper extends BaseMapper<PayOrder> {
    @Update("UPDATE pay_order SET pay_status = 1, wx_transaction_id = #{txId}, version = version + 1 WHERE pay_no = #{payNo} AND pay_status = 0 AND is_deleted = 0")
    int markPaid(@Param("payNo") String payNo, @Param("txId") String txId);

    @Update("UPDATE pay_order SET pay_status = 2, version = version + 1 WHERE pay_no = #{payNo} AND pay_status = 0 AND is_deleted = 0")
    int markClosed(@Param("payNo") String payNo);
}
