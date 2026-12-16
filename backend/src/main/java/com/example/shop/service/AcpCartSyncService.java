package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.shop.config.AcpProperties;
import com.example.shop.entity.AcpCart;
import com.example.shop.entity.AcpCartItem;
import com.example.shop.entity.Cart;
import com.example.shop.entity.Product;
import com.example.shop.entity.Sku;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.AcpCartItemMapper;
import com.example.shop.mapper.AcpCartMapper;
import com.example.shop.mapper.CartMapper;
import com.example.shop.mapper.ProductMapper;
import com.example.shop.mapper.SkuMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Web 购物车 → ACP 购物车单向同步（迭代 5 · A2-5 / R-08）。
 *
 * Web 端 /api/buyer/cart 仍写旧 cart 表；每次增删改后按买家把购物车内容
 * 重建到 acp_cart_item，并在 Web 加购响应里返回 acpCartId，
 * 智能体用 GET /carts/{acpCartId} 即可读到同一批 line_items。
 */
@Service
public class AcpCartSyncService {

    private static final String STATUS_ACTIVE = "active";

    private final AcpCartMapper acpCartMapper;
    private final AcpCartItemMapper acpCartItemMapper;
    private final CartMapper cartMapper;
    private final ProductMapper productMapper;
    private final SkuMapper skuMapper;
    private final AcpProperties acpProperties;

    public AcpCartSyncService(AcpCartMapper acpCartMapper,
                              AcpCartItemMapper acpCartItemMapper,
                              CartMapper cartMapper,
                              ProductMapper productMapper,
                              SkuMapper skuMapper,
                              AcpProperties acpProperties) {
        this.acpCartMapper = acpCartMapper;
        this.acpCartItemMapper = acpCartItemMapper;
        this.cartMapper = cartMapper;
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.acpProperties = acpProperties;
    }

    /** 重建买家的 ACP 车并从 Web cart 表同步商品行，返回 cart_id。 */
    @Transactional
    public String sync(Long buyerId) {
        LocalDateTime now = LocalDateTime.now();
        AcpCart cart = findActiveCart(buyerId);
        if (cart == null) {
            cart = new AcpCart();
            cart.setId("cart_" + UUID.randomUUID().toString().replace("-", ""));
            cart.setStatus(STATUS_ACTIVE);
            cart.setCurrency("CNY");
            cart.setBuyerId(String.valueOf(buyerId));
            cart.setCreatedAt(now);
            cart.setUpdatedAt(now);
            cart.setExpiresAt(now.plusDays(acpProperties.getCartTtlDays()));
            acpCartMapper.insert(cart);
        }

        // 按 sku_no 合并数量：同一商品的不同规格是 ACP 车里的不同行
        Map<String, Integer> quantities = new LinkedHashMap<>();
        List<Cart> rows = cartMapper.selectList(new LambdaQueryWrapper<Cart>()
                .eq(Cart::getBuyerId, buyerId)
                .orderByAsc(Cart::getId));
        for (Cart row : rows) {
            if (row.getProductId() == null || row.getQuantity() == null || row.getQuantity() <= 0) {
                continue;
            }
            Product product = productMapper.selectById(row.getProductId());
            if (product == null || product.getStatus() == null
                    || product.getStatus() != ProductStatus.ON_SALE.getCode()) {
                continue; // 商品已删除/下架，不再进 ACP 车
            }
            String skuNo = resolveSkuNo(row, product);
            if (skuNo == null) {
                continue; // 多规格旧数据未选规格：跳过，不生成假 SKU
            }
            Sku sku = skuMapper.selectOne(new LambdaQueryWrapper<Sku>().eq(Sku::getSkuNo, skuNo));
            if (sku == null || sku.getStatus() == null || sku.getStatus() != 0) {
                continue; // SKU 已下架，不能进可结算的 ACP 车
            }
            quantities.merge(skuNo, row.getQuantity(), Integer::sum);
        }

        acpCartItemMapper.delete(new LambdaQueryWrapper<AcpCartItem>()
                .eq(AcpCartItem::getCartId, cart.getId()));
        for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
            AcpCartItem item = new AcpCartItem();
            item.setCartId(cart.getId());
            item.setSkuNo(entry.getKey());
            item.setQuantity(entry.getValue());
            item.setCreatedAt(now);
            item.setUpdatedAt(now);
            acpCartItemMapper.insert(item);
        }

        cart.setUpdatedAt(now);
        // Web 端仍在用，顺延 7 天 TTL
        cart.setExpiresAt(now.plusDays(acpProperties.getCartTtlDays()));
        acpCartMapper.updateById(cart);
        return cart.getId();
    }

    /**
     * 解析 Web 车行对应的 SKU 编码：
     * - 优先用 cart.sku_no；
     * - 旧数据为空时，商品只有一个在售 SKU 才自动选它；
     * - 多规格旧数据无法判断，返回 null（跳过）；
     * - 商品完全没有 SKU 行时，才回落 P-{productId}。
     */
    private String resolveSkuNo(Cart row, Product product) {
        if (row.getSkuNo() != null && !row.getSkuNo().isBlank()) {
            return row.getSkuNo().trim();
        }
        List<Sku> onSale = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, product.getId())
                .eq(Sku::getStatus, 0)
                .orderByAsc(Sku::getId));
        if (onSale.size() == 1) {
            return onSale.get(0).getSkuNo();
        }
        if (onSale.size() > 1) {
            return null;
        }
        Long total = skuMapper.selectCount(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, product.getId()));
        if (total != null && total > 0) {
            return null;
        }
        return "P-" + product.getId();
    }

    /** 只查不建：买家还没有 ACP 车时返回 null。 */
    public String findCartId(Long buyerId) {
        AcpCart cart = findActiveCart(buyerId);
        return cart == null ? null : cart.getId();
    }

    private AcpCart findActiveCart(Long buyerId) {
        return acpCartMapper.selectOne(new LambdaQueryWrapper<AcpCart>()
                .eq(AcpCart::getBuyerId, String.valueOf(buyerId))
                .eq(AcpCart::getStatus, STATUS_ACTIVE)
                .gt(AcpCart::getExpiresAt, LocalDateTime.now())
                .orderByAsc(AcpCart::getCreatedAt)
                .last("LIMIT 1"));
    }
}
