package com.example.shop.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.shop.entity.Sku;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface SkuMapper extends BaseMapper<Sku> {

    /** CAS 调整库存：调整后为负则影响 0 行。 */
    @Update("UPDATE sku SET stock = stock + #{delta}, updated_at = NOW(3) "
            + "WHERE id = #{skuId} AND stock + #{delta} >= 0")
    int addStock(@Param("skuId") Long skuId, @Param("delta") int delta);
}
