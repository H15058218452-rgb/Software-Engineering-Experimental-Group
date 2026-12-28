package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.common.TimeUtil;
import com.example.shop.dto.CommonDtos;
import com.example.shop.dto.StockNotifyDtos;
import com.example.shop.entity.Product;
import com.example.shop.entity.Sku;
import com.example.shop.entity.StockNotify;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.ProductMapper;
import com.example.shop.mapper.SkuMapper;
import com.example.shop.mapper.StockNotifyMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 到货提醒服务（迭代 6 · 个性化功能 2.1）。
 *
 * SKU 解析口径（契约 4.1）：传 skuNo 则必须存在且属于该商品、未下架；
 * 不传时单 SKU 自动取该 SKU，多 SKU 报 40001，无 SKU 行（旧商品）用 P-{productId}。
 * 缺货 = 库存 ≤ 0；补货联动见后续步骤（卖家库存写路径）。
 */
@Service
public class StockNotifyService {

    /** sku.status：3 = 已下架 */
    private static final int SKU_STATUS_OFF = 3;

    private final StockNotifyMapper notifyMapper;
    private final ProductMapper productMapper;
    private final SkuMapper skuMapper;
    private final ObjectMapper objectMapper;

    public StockNotifyService(StockNotifyMapper notifyMapper, ProductMapper productMapper,
                              SkuMapper skuMapper, ObjectMapper objectMapper) {
        this.notifyMapper = notifyMapper;
        this.productMapper = productMapper;
        this.skuMapper = skuMapper;
        this.objectMapper = objectMapper;
    }

    /** 解析后的 SKU：编码、当前库存、价格、规格文案 */
    private record ResolvedSku(String skuNo, Integer stock, BigDecimal price, String specText) {
    }

    @Transactional
    public StockNotifyDtos.StockNotifyItem subscribe(Long buyerId, Long productId, String skuNo) {
        ResolvedSku resolved = resolve(productId, skuNo);
        if (resolved.stock() != null && resolved.stock() > 0) {
            throw paramError("该规格已有库存，无需订阅到货提醒");
        }
        LocalDateTime now = LocalDateTime.now();
        StockNotify exist = findOne(buyerId, resolved.skuNo());
        if (exist == null) {
            StockNotify notify = new StockNotify();
            notify.setBuyerId(buyerId);
            notify.setProductId(productId);
            notify.setSkuNo(resolved.skuNo());
            notify.setStatus(StockNotify.STATUS_WAITING);
            notify.setCreatedAt(now);
            notify.setUpdatedAt(now);
            try {
                notifyMapper.insert(notify);
            } catch (DuplicateKeyException e) {
                // 并发重复订阅：唯一键兜底，按幂等返回已有记录
                notify = findOne(buyerId, resolved.skuNo());
            }
            exist = notify;
        } else if (Objects.equals(exist.getStatus(), StockNotify.STATUS_ARRIVED)) {
            // 已到货后重新订阅：重置为待到货，清空到货时间
            notifyMapper.update(null, new LambdaUpdateWrapper<StockNotify>()
                    .eq(StockNotify::getId, exist.getId())
                    .set(StockNotify::getStatus, StockNotify.STATUS_WAITING)
                    .set(StockNotify::getNotifiedAt, null)
                    .set(StockNotify::getCreatedAt, now)
                    .set(StockNotify::getUpdatedAt, now));
            exist.setStatus(StockNotify.STATUS_WAITING);
            exist.setNotifiedAt(null);
            exist.setCreatedAt(now);
            exist.setUpdatedAt(now);
        }
        return toItem(exist, productMapper.selectById(productId), resolved.skuNo());
    }

    @Transactional
    public void cancel(Long buyerId, Long productId, String skuNo) {
        // 取消不校验 SKU 是否在架：SKU 下架后订阅仍应能取消，否则列表里会留下删不掉的记录
        String targetSkuNo = resolveSkuNoForCancel(productId, skuNo);
        int rows = notifyMapper.delete(new LambdaQueryWrapper<StockNotify>()
                .eq(StockNotify::getBuyerId, buyerId)
                .eq(StockNotify::getSkuNo, targetSkuNo));
        if (rows == 0) {
            throw notFound("未订阅到货提醒");
        }
    }

    /**
     * 取消订阅用的 SKU 解析：只校验商品存在、规格存在且属于该商品，忽略下架状态与库存。
     */
    private String resolveSkuNoForCancel(Long productId, String skuNo) {
        if (productId == null) {
            throw paramError("参数错误");
        }
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw notFound("商品不存在");
        }
        if (skuNo != null && !skuNo.isBlank()) {
            Sku sku = skuMapper.selectOne(new LambdaQueryWrapper<Sku>().eq(Sku::getSkuNo, skuNo.trim()));
            if (sku == null || !Objects.equals(sku.getProductId(), productId)) {
                throw notFound("商品规格不存在");
            }
            return sku.getSkuNo();
        }
        List<Sku> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, productId));
        if (skus.size() > 1) {
            throw paramError("多规格商品请指定规格");
        }
        if (skus.size() == 1) {
            return skus.get(0).getSkuNo();
        }
        return "P-" + productId;
    }

    public CommonDtos.PageResult<StockNotifyDtos.StockNotifyItem> list(Long buyerId, Integer status,
                                                                      int page, int pageSize) {
        if (status != null && status != StockNotify.STATUS_WAITING && status != StockNotify.STATUS_ARRIVED) {
            throw paramError("参数错误");
        }
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        LambdaQueryWrapper<StockNotify> wrapper = new LambdaQueryWrapper<StockNotify>()
                .eq(StockNotify::getBuyerId, buyerId);
        if (status != null) {
            wrapper.eq(StockNotify::getStatus, status);
        }
        wrapper.orderByDesc(StockNotify::getCreatedAt).orderByDesc(StockNotify::getId);
        Page<StockNotify> result = notifyMapper.selectPage(new Page<>(safePage, safeSize), wrapper);

        Map<Long, Product> products = loadProducts(result.getRecords());
        Map<String, Sku> skus = loadSkus(result.getRecords());
        List<StockNotifyDtos.StockNotifyItem> items = result.getRecords().stream()
                .map(n -> toItem(n, products.get(n.getProductId()), n.getSkuNo(), skus.get(n.getSkuNo())))
                .toList();
        return new CommonDtos.PageResult<>(safePage, safeSize, result.getTotal(), items);
    }

    public StockNotifyDtos.CheckResponse check(Long buyerId, Long productId, String skuNo) {
        ResolvedSku resolved = resolve(productId, skuNo);
        StockNotify notify = findOne(buyerId, resolved.skuNo());
        if (notify == null) {
            return new StockNotifyDtos.CheckResponse(productId, resolved.skuNo(), false,
                    null, null, resolved.stock(), null);
        }
        return new StockNotifyDtos.CheckResponse(productId, resolved.skuNo(), true,
                notify.getStatus(), statusText(notify.getStatus()), resolved.stock(),
                TimeUtil.format(notify.getNotifiedAt()));
    }

    /**
     * 卖家库存写路径的统一联动（契约第 5 节）：某 SKU 库存由 ≤0 变为 >0 时，
     * 把所有 status=0 的订阅置为已到货。必须在库存更新同一事务内调用。
     *
     * @return 实际更新的订阅行数（重复补货为 0，无副作用）
     */
    public int markArrivedIfRestocked(String skuNo, Integer beforeStock, Integer afterStock) {
        if (skuNo == null || beforeStock == null || afterStock == null) {
            return 0;
        }
        if (afterStock <= 0 || beforeStock > 0) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now();
        return notifyMapper.update(null, new LambdaUpdateWrapper<StockNotify>()
                .eq(StockNotify::getSkuNo, skuNo)
                .eq(StockNotify::getStatus, StockNotify.STATUS_WAITING)
                .set(StockNotify::getStatus, StockNotify.STATUS_ARRIVED)
                .set(StockNotify::getNotifiedAt, now)
                .set(StockNotify::getUpdatedAt, now));
    }

    private StockNotify findOne(Long buyerId, String skuNo) {
        return notifyMapper.selectOne(new LambdaQueryWrapper<StockNotify>()
                .eq(StockNotify::getBuyerId, buyerId)
                .eq(StockNotify::getSkuNo, skuNo));
    }

    private ResolvedSku resolve(Long productId, String skuNo) {
        if (productId == null) {
            throw paramError("参数错误");
        }
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw notFound("商品不存在");
        }
        if (skuNo != null && !skuNo.isBlank()) {
            Sku sku = skuMapper.selectOne(new LambdaQueryWrapper<Sku>().eq(Sku::getSkuNo, skuNo.trim()));
            if (sku == null || !Objects.equals(sku.getProductId(), productId) || isOffShelf(sku)) {
                throw notFound("商品规格不存在");
            }
            return new ResolvedSku(sku.getSkuNo(), sku.getStock(), sku.getPrice(), specText(sku.getSpecJson()));
        }
        List<Sku> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, productId)).stream()
                .filter(s -> !isOffShelf(s))
                .toList();
        if (skus.size() == 1) {
            Sku sku = skus.get(0);
            return new ResolvedSku(sku.getSkuNo(), sku.getStock(), sku.getPrice(), specText(sku.getSpecJson()));
        }
        if (skus.size() > 1) {
            throw paramError("多规格商品请指定规格");
        }
        // 旧商品没有 SKU 行：用 P-{productId} 兜底，库存取 product.stock
        return new ResolvedSku("P-" + productId, product.getStock(), product.getPrice(), null);
    }

    private boolean isOffShelf(Sku sku) {
        return sku.getStatus() != null && sku.getStatus() == SKU_STATUS_OFF;
    }

    private StockNotifyDtos.StockNotifyItem toItem(StockNotify notify, Product product, String skuNo) {
        Sku sku = skuNo == null ? null : skuMapper.selectOne(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getSkuNo, skuNo));
        return toItem(notify, product, skuNo, sku);
    }

    private StockNotifyDtos.StockNotifyItem toItem(StockNotify notify, Product product, String skuNo, Sku sku) {
        Integer status = notify.getStatus();
        if (product == null) {
            // 商品已删除：兜底返回，不抛 500
            return new StockNotifyDtos.StockNotifyItem(notify.getId(), notify.getProductId(),
                    "商品已删除", null, skuNo, sku == null ? null : specText(sku.getSpecJson()),
                    null, 0, null, null, false, status, statusText(status),
                    TimeUtil.format(notify.getCreatedAt()), TimeUtil.format(notify.getNotifiedAt()));
        }
        Integer stock = sku != null ? sku.getStock() : product.getStock();
        BigDecimal price = sku != null ? sku.getPrice() : product.getPrice();
        boolean available = Objects.equals(product.getStatus(), ProductStatus.ON_SALE.getCode())
                && stock != null && stock > 0;
        return new StockNotifyDtos.StockNotifyItem(notify.getId(), notify.getProductId(),
                product.getName(), product.getImageUrl(), skuNo,
                sku == null ? null : specText(sku.getSpecJson()), price, stock,
                product.getStatus(), ProductStatus.textOf(product.getStatus()), available,
                status, statusText(status),
                TimeUtil.format(notify.getCreatedAt()), TimeUtil.format(notify.getNotifiedAt()));
    }

    private Map<Long, Product> loadProducts(List<StockNotify> records) {
        List<Long> ids = records.stream().map(StockNotify::getProductId).distinct().toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return productMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a));
    }

    private Map<String, Sku> loadSkus(List<StockNotify> records) {
        List<String> skuNos = records.stream().map(StockNotify::getSkuNo).filter(Objects::nonNull).distinct().toList();
        if (skuNos.isEmpty()) {
            return Collections.emptyMap();
        }
        return skuMapper.selectList(new LambdaQueryWrapper<Sku>().in(Sku::getSkuNo, skuNos)).stream()
                .collect(Collectors.toMap(Sku::getSkuNo, s -> s, (a, b) -> a));
    }

    /** 规格 JSON → 「颜色: 蓝色, 尺码: L」；解析失败返回 null，不影响主流程 */
    private String specText(String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return null;
        }
        try {
            Map<String, String> spec = objectMapper.readValue(specJson, new TypeReference<Map<String, String>>() {
            });
            if (spec.isEmpty()) {
                return null;
            }
            return spec.entrySet().stream()
                    .map(e -> e.getKey() + ": " + e.getValue())
                    .collect(Collectors.joining(", "));
        } catch (Exception e) {
            return null;
        }
    }

    private String statusText(Integer status) {
        if (status == null) {
            return null;
        }
        return status == StockNotify.STATUS_ARRIVED ? "已到货" : "待到货";
    }

    private BizException paramError(String message) {
        return new BizException(ErrorCode.PARAM_ERROR.getCode(), message);
    }

    private BizException notFound(String message) {
        return new BizException(ErrorCode.NOT_FOUND.getCode(), message);
    }
}
