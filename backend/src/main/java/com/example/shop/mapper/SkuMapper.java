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

    /**
     * CAS 扣库存（迭代 5 · A3-4）：库存不足影响 0 行，由调用方整单回滚。
     * 同时要求 SKU 在售，避免结算期间被冻结/下架后仍然成交。
     */
    @Update("UPDATE sku SET stock = stock - #{qty}, updated_at = NOW(3) "
            + "WHERE sku_no = #{skuNo} AND status = 0 AND stock >= #{qty}")
    int deductStock(@Param("skuNo") String skuNo, @Param("qty") int qty);

    /** 取消订单回补 SKU 库存：按 sku_no 加数量，不回改商品汇总（由调用方重算镜像）。 */
    @Update("UPDATE sku SET stock = stock + #{qty}, updated_at = NOW(3) WHERE sku_no = #{skuNo}")
    int restoreStock(@Param("skuNo") String skuNo, @Param("qty") int qty);
}
