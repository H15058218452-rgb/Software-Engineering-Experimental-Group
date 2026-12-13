package com.example.shop.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.shop.entity.CheckoutSession;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface CheckoutSessionMapper extends BaseMapper<CheckoutSession> {

    /** 完成下单时锁行，避免同一会话被并发 complete 生成两笔订单。 */
    @Select("SELECT * FROM checkout_session WHERE id = #{id} FOR UPDATE")
    CheckoutSession selectByIdForUpdate(@Param("id") String id);

    /** 当天会话号最大值，用于生成 cs_yyyyMMdd_#### 序号。 */
    @Select("SELECT MAX(id) FROM checkout_session WHERE id LIKE CONCAT(#{prefix}, '%')")
    String selectMaxIdOfDay(@Param("prefix") String prefix);
}
