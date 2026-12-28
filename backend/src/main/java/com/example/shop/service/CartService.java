package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.dto.CartDtos;
import com.example.shop.entity.Cart;
import com.example.shop.entity.Favorite;
import com.example.shop.entity.Product;
import com.example.shop.entity.Sku;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.CartMapper;
import com.example.shop.mapper.FavoriteMapper;
import com.example.shop.mapper.ProductMapper;
import com.example.shop.mapper.SkuMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 购物车服务（需求 B2-1 / 迭代5 多规格）：
 * 加入购物车、修改数量/勾选、删除项、获取列表；
 * 另外提供「勾选商品转收藏」与「结算前多商品库存校验」两个能力。
 *
 * 迭代5 起 cart 行按 sku_no 区分规格：
 * - 单规格商品不传 skuNo，后端自动选唯一 SKU；
 * - 多规格商品必须传 skuNo，否则拒绝，避免把假 SKU 同步给 ACP 车。
 */
@Service
public class CartService {

    private final CartMapper cartMapper;
    private final FavoriteMapper favoriteMapper;
    private final ProductMapper productMapper;
    private final SkuMapper skuMapper;
    private final AcpCartSyncService acpCartSyncService;
    private final ObjectMapper objectMapper;

    public CartService(CartMapper cartMapper, FavoriteMapper favoriteMapper, ProductMapper productMapper,
                       SkuMapper skuMapper, AcpCartSyncService acpCartSyncService, ObjectMapper objectMapper) {
        this.cartMapper = cartMapper;
        this.favoriteMapper = favoriteMapper;
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.acpCartSyncService = acpCartSyncService;
        this.objectMapper = objectMapper;
    }

    /** 加入购物车：同一买家 + 商品 + SKU 已存在时累加数量，累加后不得超过 SKU 库存 */
    @Transactional
    public CartDtos.CartItem add(Long buyerId, CartDtos.AddRequest req) {
        Product p = requirePurchasable(req.productId());
        Sku sku = resolveSku(p, req.skuNo(), true);
        int addQuantity = req.quantity() == null ? 1 : req.quantity();
        Cart cart = findByBuyerAndProductAndSku(buyerId, p.getId(), sku.getSkuNo());
        int target = (cart == null ? 0 : cart.getQuantity()) + addQuantity;
        int stock = sku.getStock() == null ? 0 : sku.getStock();
        if (target > stock) {
            throw new BizException(ErrorCode.STOCK_NOT_ENOUGH.getCode(),
                    "库存不足，当前库存 " + stock);
        }
        if (cart == null) {
            cart = new Cart();
            cart.setBuyerId(buyerId);
            cart.setProductId(p.getId());
            cart.setSkuNo(sku.getSkuNo());
            cart.setQuantity(target);
            cart.setSelected(1);
            cart.setCreatedAt(LocalDateTime.now());
            cart.setUpdatedAt(LocalDateTime.now());
            cartMapper.insert(cart);
        } else {
            cart.setQuantity(target);
            cart.setUpdatedAt(LocalDateTime.now());
            cartMapper.updateById(cart);
        }
        // A2-5：Web 加购同步到 ACP 车，响应带上 cart_id 供智能体读取
        String acpCartId = acpCartSyncService.sync(buyerId);
        return toItem(cart, p, sku, acpCartId);
    }

    /** 修改数量或勾选状态，至少要传一项；多规格商品需用 skuNo 定位具体规格 */
    @Transactional
    public CartDtos.CartItem update(Long buyerId, Long productId, CartDtos.UpdateRequest req) {
        if (req.quantity() == null && req.selected() == null) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "数量和勾选状态至少传一项");
        }
        Cart cart = findCartRow(buyerId, productId, req.skuNo());
        Product p = productMapper.selectById(productId);
        Sku sku = resolveSku(p, cart.getSkuNo(), false);
        if (sku == null) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "该规格已失效，请重新选择规格");
        }
        if (req.quantity() != null) {
            int stock = sku.getStock() == null ? 0 : sku.getStock();
            if (req.quantity() > stock) {
                throw new BizException(ErrorCode.STOCK_NOT_ENOUGH.getCode(),
                        "库存不足，当前库存 " + stock);
            }
            cart.setQuantity(req.quantity());
        }
        if (req.selected() != null) {
            cart.setSelected(req.selected() == 0 ? 0 : 1);
        }
        cart.setUpdatedAt(LocalDateTime.now());
        cartMapper.updateById(cart);
        String acpCartId = acpCartSyncService.sync(buyerId);
        return toItem(cart, p, sku, acpCartId);
    }

    /** 删除购物车项：传 skuNo 只删该规格，不传则删除该商品全部规格（兼容旧前端） */
    @Transactional
    public void remove(Long buyerId, Long productId, String skuNo) {
        LambdaQueryWrapper<Cart> wrapper = new LambdaQueryWrapper<Cart>()
                .eq(Cart::getBuyerId, buyerId)
                .eq(Cart::getProductId, productId);
        if (skuNo != null && !skuNo.isBlank()) {
            wrapper.eq(Cart::getSkuNo, skuNo.trim());
        }
        int rows = cartMapper.delete(wrapper);
        if (rows == 0) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "购物车中没有该商品");
        }
        acpCartSyncService.sync(buyerId);
    }

    /** 购物车列表：合计金额只统计已勾选项 */
    public CartDtos.CartListResponse list(Long buyerId) {
        List<Cart> rows = cartMapper.selectList(new LambdaQueryWrapper<Cart>()
                .eq(Cart::getBuyerId, buyerId)
                .orderByDesc(Cart::getCreatedAt)
                .orderByDesc(Cart::getId));
        Map<Long, Product> products = loadProducts(rows);
        String acpCartId = rows.isEmpty()
                ? acpCartSyncService.findCartId(buyerId)
                : acpCartSyncService.sync(buyerId);
        List<CartDtos.CartItem> items = rows.stream()
                .map(c -> {
                    Product p = products.get(c.getProductId());
                    return toItem(c, p, findSkuForView(c, p), acpCartId);
                })
                .toList();
        int totalQuantity = items.stream().mapToInt(i -> i.quantity() == null ? 0 : i.quantity()).sum();
        int selectedCount = 0;
        BigDecimal selectedAmount = BigDecimal.ZERO;
        for (CartDtos.CartItem i : items) {
            if (Boolean.TRUE.equals(i.selected())) {
                selectedCount++;
                if (i.subtotal() != null) {
                    selectedAmount = selectedAmount.add(i.subtotal());
                }
            }
        }
        return new CartDtos.CartListResponse(items, items.size(), totalQuantity,
                selectedAmount, selectedCount, acpCartId);
    }

    /**
     * 购物车转收藏：传 productIds 时按传入的转，未传时取已勾选项。
     * 已在收藏夹中的计入 skipped，成功转入的从购物车移除，计入 moved。
     */
    @Transactional
    public CartDtos.ToFavoriteResponse toFavorites(Long buyerId, CartDtos.ToFavoriteRequest req) {
        List<Cart> rows = resolveRows(buyerId, req == null ? null : req.productIds(), true);
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "没有可转为收藏的商品");
        }
        int moved = 0;
        int skipped = 0;
        for (Cart row : rows) {
            Favorite exist = favoriteMapper.selectOne(new LambdaQueryWrapper<Favorite>()
                    .eq(Favorite::getBuyerId, buyerId)
                    .eq(Favorite::getProductId, row.getProductId()));
            if (exist != null) {
                skipped++;
            } else {
                Favorite f = new Favorite();
                f.setBuyerId(buyerId);
                f.setProductId(row.getProductId());
                // 迭代 6：转收藏同样写价格快照，默认未分组
                Product snapshotProduct = productMapper.selectById(row.getProductId());
                f.setSnapshotPrice(snapshotProduct == null ? null : snapshotProduct.getPrice());
                f.setGroupId(null);
                f.setCreatedAt(LocalDateTime.now());
                favoriteMapper.insert(f);
                moved++;
            }
            cartMapper.deleteById(row.getId());
        }
        acpCartSyncService.sync(buyerId);
        return new CartDtos.ToFavoriteResponse(moved, skipped);
    }

    /** 结算前校验：逐项检查商品是否在售、所选规格是否在售且库存充足 */
    public CartDtos.CheckoutCheckResponse checkoutCheck(Long buyerId, CartDtos.CheckoutCheckRequest req) {
        List<Cart> rows = resolveRows(buyerId, req == null ? null : req.productIds(), false);
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "购物车为空，无法结算");
        }
        Map<Long, Product> products = loadProducts(rows);
        List<CartDtos.CheckoutCheckItem> items = new ArrayList<>();
        boolean allEnough = true;
        for (Cart row : rows) {
            Product p = products.get(row.getProductId());
            String reason = null;
            Integer availableStock = null;
            if (p == null) {
                reason = "商品不存在";
            } else if (p.getStatus() == null || p.getStatus() != ProductStatus.ON_SALE.getCode()) {
                reason = "商品已下架或冻结";
            } else {
                Sku sku = findSkuForView(row, p);
                if (sku == null) {
                    reason = "请选择商品规格";
                } else {
                    availableStock = sku.getStock();
                    if (sku.getStatus() == null || sku.getStatus() != 0) {
                        reason = "该规格已下架";
                    } else if (availableStock == null || availableStock < row.getQuantity()) {
                        reason = "库存不足，当前库存 " + (availableStock == null ? 0 : availableStock);
                    }
                }
            }
            if (availableStock == null && p != null) {
                availableStock = p.getStock();
            }
            boolean enough = reason == null;
            if (!enough) {
                allEnough = false;
            }
            items.add(new CartDtos.CheckoutCheckItem(
                    row.getProductId(),
                    p == null ? null : p.getName(),
                    row.getQuantity(),
                    availableStock,
                    enough,
                    reason));
        }
        return new CartDtos.CheckoutCheckResponse(allEnough, items);
    }

    /**
     * 解析待处理行：传了 productIds 就按传入的取，否则取全部/已勾选项。
     * onlySelected=true 时未传 productIds 只取勾选项。
     */
    private List<Cart> resolveRows(Long buyerId, List<Long> productIds, boolean onlySelected) {
        LambdaQueryWrapper<Cart> wrapper = new LambdaQueryWrapper<Cart>().eq(Cart::getBuyerId, buyerId);
        if (productIds != null && !productIds.isEmpty()) {
            wrapper.in(Cart::getProductId, productIds);
        } else if (onlySelected) {
            wrapper.eq(Cart::getSelected, 1);
        }
        return cartMapper.selectList(wrapper);
    }

    private Cart findByBuyerAndProductAndSku(Long buyerId, Long productId, String skuNo) {
        return cartMapper.selectOne(new LambdaQueryWrapper<Cart>()
                .eq(Cart::getBuyerId, buyerId)
                .eq(Cart::getProductId, productId)
                .eq(Cart::getSkuNo, skuNo));
    }

    /** 修改/删除时的定位：有 skuNo 按规格找，没有则在只有一行时取该行，多行时要求传 skuNo */
    private Cart findCartRow(Long buyerId, Long productId, String skuNo) {
        if (skuNo != null && !skuNo.isBlank()) {
            Cart cart = findByBuyerAndProductAndSku(buyerId, productId, skuNo.trim());
            if (cart == null) {
                throw new BizException(ErrorCode.NOT_FOUND.getCode(), "购物车中没有该规格");
            }
            return cart;
        }
        List<Cart> rows = cartMapper.selectList(new LambdaQueryWrapper<Cart>()
                .eq(Cart::getBuyerId, buyerId)
                .eq(Cart::getProductId, productId));
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "购物车中没有该商品");
        }
        if (rows.size() > 1) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                    "该商品有多个规格，请传 skuNo");
        }
        return rows.get(0);
    }

    /** 加入购物车前校验商品：存在、在售、有库存 */
    private Product requirePurchasable(Long productId) {
        Product p = productMapper.selectById(productId);
        if (p == null) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "商品不存在");
        }
        if (p.getStatus() == null || p.getStatus() != ProductStatus.ON_SALE.getCode()) {
            int code = p.getStatus() != null && p.getStatus() == ProductStatus.OFF_SHELF.getCode()
                    ? ErrorCode.PRODUCT_OFF_SHELF.getCode()
                    : ErrorCode.PRODUCT_FROZEN.getCode();
            throw new BizException(code, "商品已下架或冻结，无法加入购物车");
        }
        if (p.getStock() == null || p.getStock() <= 0) {
            throw new BizException(ErrorCode.STOCK_NOT_ENOUGH.getCode(), "商品库存不足");
        }
        return p;
    }

    /**
     * 解析要操作的 SKU：
     * - 传了 skuNo：必须是该商品在售 SKU；
     * - 没传：商品只有一个在售 SKU 时自动选中，多规格则拒绝（rejectAmbiguous=true）；
     * - 商品完全没有 SKU 行（迭代5 前遗留）：按 P-{productId} 合成默认 SKU。
     */
    private Sku resolveSku(Product p, String skuNo, boolean rejectAmbiguous) {
        if (p == null) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "商品不存在");
        }
        if (skuNo != null && !skuNo.isBlank()) {
            Sku sku = findBySkuNo(skuNo.trim());
            if (sku == null || !p.getId().equals(sku.getProductId())) {
                throw new BizException(ErrorCode.NOT_FOUND.getCode(), "SKU 不存在：" + skuNo);
            }
            if (sku.getStatus() == null || sku.getStatus() != 0) {
                throw new BizException(ErrorCode.PRODUCT_OFF_SHELF.getCode(), "该规格已下架");
            }
            return sku;
        }
        List<Sku> onSale = findOnSaleSkus(p.getId());
        if (onSale.size() == 1) {
            return onSale.get(0);
        }
        if (onSale.size() > 1) {
            if (rejectAmbiguous) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "该商品有多个规格，请选择规格");
            }
            return null;
        }
        Long total = skuMapper.selectCount(new LambdaQueryWrapper<Sku>().eq(Sku::getProductId, p.getId()));
        if (total != null && total > 0) {
            throw new BizException(ErrorCode.PRODUCT_OFF_SHELF.getCode(), "该商品规格已全部下架");
        }
        return synthesizeDefaultSku(p);
    }

    /** 列表/结算用的宽松解析：找不到或规格不明确时返回 null，由调用方标记不可下单 */
    private Sku findSkuForView(Cart c, Product p) {
        if (p == null) {
            return null;
        }
        if (c.getSkuNo() != null && !c.getSkuNo().isBlank()) {
            Sku sku = findBySkuNo(c.getSkuNo().trim());
            return sku != null && p.getId().equals(sku.getProductId()) ? sku : null;
        }
        List<Sku> onSale = findOnSaleSkus(p.getId());
        if (onSale.size() == 1) {
            return onSale.get(0);
        }
        if (onSale.size() > 1) {
            return null; // 旧数据无法判断具体规格
        }
        Long total = skuMapper.selectCount(new LambdaQueryWrapper<Sku>().eq(Sku::getProductId, p.getId()));
        if (total != null && total > 0) {
            return null; // 规格已全部下架
        }
        return synthesizeDefaultSku(p);
    }

    private Sku findBySkuNo(String skuNo) {
        return skuMapper.selectOne(new LambdaQueryWrapper<Sku>().eq(Sku::getSkuNo, skuNo));
    }

    private List<Sku> findOnSaleSkus(Long productId) {
        return skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, productId)
                .eq(Sku::getStatus, 0)
                .orderByAsc(Sku::getId));
    }

    /** 迭代5 前创建、尚未生成 SKU 行的商品：按 product 价格库存合成默认 SKU */
    private Sku synthesizeDefaultSku(Product p) {
        Sku sku = new Sku();
        sku.setProductId(p.getId());
        sku.setSkuNo("P-" + p.getId());
        sku.setPrice(p.getPrice());
        sku.setStock(p.getStock());
        sku.setStatus(0);
        return sku;
    }

    private Map<Long, Product> loadProducts(List<Cart> rows) {
        List<Long> ids = rows.stream()
                .map(Cart::getProductId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return productMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a));
    }

    private CartDtos.CartItem toItem(Cart c, Product p, Sku sku, String acpCartId) {
        Integer status = p == null ? null : p.getStatus();
        String skuNo = sku == null ? c.getSkuNo() : sku.getSkuNo();
        Map<String, String> spec = sku == null ? null : readSpec(sku.getSpecJson());
        BigDecimal price = sku == null
                ? (p == null ? null : p.getPrice())
                : sku.getPrice();
        Integer stock = sku == null
                ? (p == null ? null : p.getStock())
                : sku.getStock();
        boolean available = status != null && status == ProductStatus.ON_SALE.getCode()
                && sku != null && sku.getStatus() != null && sku.getStatus() == 0
                && stock != null && stock > 0;
        BigDecimal subtotal = price == null || c.getQuantity() == null
                ? null
                : price.multiply(BigDecimal.valueOf(c.getQuantity()));
        return new CartDtos.CartItem(
                c.getId(),
                c.getProductId(),
                skuNo,
                spec,
                p == null ? null : p.getName(),
                p == null ? null : p.getImageUrl(),
                price,
                stock,
                c.getQuantity(),
                c.getSelected() != null && c.getSelected() == 1,
                subtotal,
                status,
                ProductStatus.textOf(status),
                available,
                acpCartId);
    }

    private Map<String, String> readSpec(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
