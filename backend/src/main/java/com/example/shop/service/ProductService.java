package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.common.HtmlSanitizer;
import com.example.shop.dto.ProductDtos;
import com.example.shop.entity.Intent;
import com.example.shop.entity.Product;
import com.example.shop.entity.Sku;
import com.example.shop.enums.Disposition;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.IntentMapper;
import com.example.shop.mapper.ProductMapper;
import com.example.shop.mapper.SkuMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 商品写操作服务（迭代 2 · 挑战需求 A）。
 *
 * 与基线的差异：
 * 1. 多商品：去掉「同一时刻仅一件在售」限制；
 * 2. 类目：商品必须挂在二级类别下；
 * 3. 库存：成交扣减，归零自动下架；手动增减不得为负；补货与上架分开；
 * 4. 富媒体：描述为富文本 HTML（白名单清洗），图库最多 9 张，首张为主图。
 *
 * 并发一致性：所有写操作都在事务内 SELECT ... FOR UPDATE 锁商品行。
 */
@Service
public class ProductService {

    private static final int MAX_IMAGES = 9;

    private final ProductMapper productMapper;
    private final IntentMapper intentMapper;
    private final SkuMapper skuMapper;
    private final CategoryService categoryService;
    private final ProductQueryService queryService;
    private final ObjectMapper objectMapper;
    private final StockNotifyService stockNotifyService;

    public ProductService(ProductMapper productMapper, IntentMapper intentMapper, SkuMapper skuMapper,
                          CategoryService categoryService, ProductQueryService queryService,
                          ObjectMapper objectMapper, StockNotifyService stockNotifyService) {
        this.productMapper = productMapper;
        this.intentMapper = intentMapper;
        this.skuMapper = skuMapper;
        this.categoryService = categoryService;
        this.queryService = queryService;
        this.objectMapper = objectMapper;
        this.stockNotifyService = stockNotifyService;
    }

    // ============ 商品维护 ============

    /** 发布商品：可同时发布多件，不再做单活跃商品校验。 */
    @Transactional
    public ProductDtos.SellerProductView publish(ProductDtos.PublishRequest req) {
        categoryService.requireLeafCategory(req.categoryId());
        List<String> images = normalizeImages(req.images());
        int stock = req.stock() == null ? 1 : req.stock();

        Product p = new Product();
        p.setName(req.name().trim());
        p.setCategoryId(req.categoryId());
        p.setDescription(HtmlSanitizer.sanitize(req.description()));
        p.setImagesJson(writeImages(images));
        p.setImageUrl(images.isEmpty() ? null : images.get(0));
        p.setPrice(req.price());
        p.setStock(stock);
        p.setStatus(ProductStatus.ON_SALE.getCode());
        p.setCreatedAt(LocalDateTime.now());
        p.setUpdatedAt(LocalDateTime.now());
        productMapper.insert(p);
        // 发布即落 SKU：没传 skus 时生成默认 SKU P-{productId}
        applySkus(p, req.skus(), true, req.price());
        return queryService.toSellerProductView(reload(p.getId()));
    }

    /** 编辑商品。库存不走这里，走补货/库存调整接口，避免绕过扣减规则。 */
    @Transactional
    public ProductDtos.SellerProductView update(ProductDtos.UpdateRequest req) {
        Product p = lock(req.productId());
        if (p.getStatus() == ProductStatus.TRADING.getCode()) {
            throw new BizException(ErrorCode.CONCURRENT_CONFLICT.getCode(),
                    "交易中的商品不可编辑，请先完成或终止当前交易");
        }
        categoryService.requireLeafCategory(req.categoryId());
        List<String> images = normalizeImages(req.images());
        String description = HtmlSanitizer.sanitize(req.description());

        productMapper.update(null, new LambdaUpdateWrapper<Product>()
                .eq(Product::getId, p.getId())
                .set(Product::getName, req.name().trim())
                .set(Product::getCategoryId, req.categoryId())
                .set(Product::getDescription, description)
                .set(Product::getImagesJson, writeImages(images))
                .set(Product::getImageUrl, images.isEmpty() ? null : images.get(0))
                .set(Product::getPrice, req.price())
                .set(Product::getUpdatedAt, LocalDateTime.now()));
        applySkus(p, req.skus(), false, req.price());
        return queryService.toSellerProductView(reload(p.getId()));
    }

    /** 手动下架。交易中不可下架；下架时队列其余意向置为「最终失败」，不复活。 */
    @Transactional
    public ProductDtos.SellerProductView offShelf(ProductDtos.ProductActionRequest req) {
        Product p = lock(req.productId());
        if (p.getStatus() == ProductStatus.TRADING.getCode()) {
            throw new BizException(ErrorCode.TRADING_CANNOT_OFF_SHELF);
        }
        if (p.getStatus() == ProductStatus.OFF_SHELF.getCode()) {
            throw new BizException(ErrorCode.PRODUCT_OFF_SHELF);
        }
        intentMapper.closeOthersFinalFailed(p.getId(), -1L);
        updateProductState(p.getId(), ProductStatus.OFF_SHELF.getCode(), null, LocalDateTime.now());
        return queryService.toSellerProductView(reload(p.getId()));
    }

    /** 重新上架：仅对已下架且有库存的商品有效（A.1-3：补货后手动重新上架）。 */
    @Transactional
    public ProductDtos.SellerProductView shelfOn(ProductDtos.ProductActionRequest req) {
        Product p = lock(req.productId());
        if (p.getStatus() != ProductStatus.OFF_SHELF.getCode()) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "只有已下架的商品才需要重新上架");
        }
        if (p.getStock() == null || p.getStock() <= 0) {
            throw new BizException(ErrorCode.STOCK_NOT_ENOUGH.getCode(), "库存为 0，请先补货再上架");
        }
        productMapper.update(null, new LambdaUpdateWrapper<Product>()
                .eq(Product::getId, p.getId())
                .set(Product::getStatus, ProductStatus.ON_SALE.getCode())
                .set(Product::getCurrentIntentId, null)
                .set(Product::getOffShelfAt, null)
                .set(Product::getUpdatedAt, LocalDateTime.now()));
        return queryService.toSellerProductView(reload(p.getId()));
    }

    // ============ 库存 ============

    /** 补货：只增加库存，不改状态；已下架的商品补货后仍需手动上架。 */
    @Transactional
    public ProductDtos.SellerProductView restock(ProductDtos.RestockRequest req) {
        Product p = lock(req.productId());
        applyStockChange(p, req.quantity(), req.skuNo());
        return queryService.toSellerProductView(reload(p.getId()));
    }

    /** 手动调整库存：调整后不得为负；减到 0 自动下架；交易中不可调减。 */
    @Transactional
    public ProductDtos.SellerProductView adjustStock(ProductDtos.StockAdjustRequest req) {
        if (req.delta() == 0) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "调整数量不能为 0");
        }
        Product p = lock(req.productId());
        if (p.getStatus() == ProductStatus.TRADING.getCode() && req.delta() < 0) {
            throw new BizException(ErrorCode.CONCURRENT_CONFLICT.getCode(), "交易中不可调减库存");
        }
        applyStockChange(p, req.delta(), req.skuNo());
        Product latest = reload(p.getId());
        if (latest.getStock() != null && latest.getStock() == 0
                && latest.getStatus() == ProductStatus.ON_SALE.getCode()) {
            intentMapper.closeOthersFinalFailed(latest.getId(), -1L);
            updateProductState(latest.getId(), ProductStatus.OFF_SHELF.getCode(), null, LocalDateTime.now());
            latest = reload(latest.getId());
        }
        return queryService.toSellerProductView(latest);
    }

    // ============ 状态机 / 交易 ============

    @Transactional
    public ProductDtos.SellerProductView freeze(ProductDtos.ProductActionRequest req) {
        Product p = lock(req.productId());
        if (p.getStatus() == ProductStatus.OFF_SHELF.getCode()) {
            throw new BizException(ErrorCode.PRODUCT_OFF_SHELF);
        }
        if (p.getStatus() != ProductStatus.ON_SALE.getCode()) {
            String msg = p.getStatus() == ProductStatus.TRADING.getCode() ? "交易中商品不可手动冻结" : "商品已冻结";
            throw new BizException(ErrorCode.PRODUCT_FROZEN.getCode(), msg);
        }
        updateProductState(p.getId(), ProductStatus.FROZEN.getCode(), null, null);
        return queryService.toSellerProductView(reload(p.getId()));
    }

    @Transactional
    public ProductDtos.SellerProductView unfreeze(ProductDtos.ProductActionRequest req) {
        Product p = lock(req.productId());
        if (p.getStatus() == ProductStatus.TRADING.getCode()) {
            throw new BizException(ErrorCode.TRADING_CANNOT_UNFREEZE);
        }
        if (p.getStatus() == ProductStatus.OFF_SHELF.getCode()) {
            throw new BizException(ErrorCode.PRODUCT_OFF_SHELF);
        }
        if (p.getStatus() != ProductStatus.FROZEN.getCode()) {
            throw new BizException(ErrorCode.PRODUCT_FROZEN.getCode(), "商品不在手动冻结状态");
        }
        updateProductState(p.getId(), ProductStatus.ON_SALE.getCode(), null, null);
        return queryService.toSellerProductView(reload(p.getId()));
    }

    @Transactional
    public ProductDtos.SellerProductView startTrade(ProductDtos.StartTradeRequest req) {
        Product p = lock(req.productId());
        if (p.getStatus() == ProductStatus.OFF_SHELF.getCode()) {
            throw new BizException(ErrorCode.PRODUCT_OFF_SHELF);
        }
        if (p.getStatus() != ProductStatus.ON_SALE.getCode()) {
            throw new BizException(ErrorCode.PRODUCT_FROZEN.getCode(), "商品已冻结/交易中，无法开始交易");
        }
        if (p.getStock() == null || p.getStock() <= 0) {
            throw new BizException(ErrorCode.STOCK_NOT_ENOUGH.getCode(), "库存为 0，无法开始交易");
        }
        Intent head = intentMapper.selectFirstInQueue(p.getId());
        if (head == null) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "当前没有排队买家，无法开始交易");
        }
        if (intentMapper.markTrading(head.getId()) != 1) {
            throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
        }
        updateProductState(p.getId(), ProductStatus.TRADING.getCode(), head.getId(), null);
        return queryService.toSellerProductView(reload(p.getId()));
    }

    /** 交易成功：扣 1 件库存；仍有库存回到在售，扣到 0 自动下架且队列其余意向失效。 */
    @Transactional
    public ProductDtos.SellerProductView confirmSold(ProductDtos.ConfirmSoldRequest req) {
        Product p = lock(req.productId());
        checkTrading(p, req.intentId());
        if (intentMapper.markSuccess(req.intentId()) != 1) {
            throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
        }
        if (productMapper.decrementStock(p.getId()) != 1) {
            throw new BizException(ErrorCode.STOCK_NOT_ENOUGH);
        }
        Product latest = reload(p.getId());
        if (latest.getStock() == null || latest.getStock() <= 0) {
            intentMapper.closeOthersFinalFailed(p.getId(), req.intentId());
            updateProductState(p.getId(), ProductStatus.OFF_SHELF.getCode(), null, LocalDateTime.now());
        } else {
            updateProductState(p.getId(), ProductStatus.ON_SALE.getCode(), null, null);
        }
        return queryService.toSellerProductView(reload(p.getId()));
    }

    @Transactional
    public ProductDtos.SellerProductView confirmFailed(ProductDtos.ConfirmFailedRequest req) {
        Product p = lock(req.productId());
        checkTrading(p, req.intentId());
        Disposition disposition = Disposition.from(req.disposition());
        if (disposition == null) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "disposition 必须为 VOID 或 REQUEUE");
        }
        if (disposition == Disposition.VOID) {
            if (intentMapper.markVoided(req.intentId()) != 1) {
                throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
            }
        } else {
            if (intentMapper.markRequeued(req.intentId(), LocalDateTime.now()) != 1) {
                throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
            }
        }
        Intent next = intentMapper.selectFirstInQueueExclude(p.getId(), req.intentId());
        if (next != null) {
            if (intentMapper.markTrading(next.getId()) != 1) {
                throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
            }
            updateProductState(p.getId(), ProductStatus.TRADING.getCode(), next.getId(), null);
        } else {
            updateProductState(p.getId(), ProductStatus.ON_SALE.getCode(), null, null);
        }
        return queryService.toSellerProductView(reload(p.getId()));
    }

    // ============ 私有辅助 ============

    private Product lock(Long id) {
        Product p = productMapper.selectByIdForUpdate(id);
        if (p == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return p;
    }

    private Product reload(Long id) {
        Product p = productMapper.selectById(id);
        if (p == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return p;
    }

    private void checkTrading(Product p, Long intentId) {
        if (p.getStatus() == ProductStatus.OFF_SHELF.getCode()) {
            throw new BizException(ErrorCode.PRODUCT_OFF_SHELF);
        }
        if (p.getStatus() != ProductStatus.TRADING.getCode()) {
            throw new BizException(ErrorCode.CONCURRENT_CONFLICT.getCode(), "商品未处于交易中，请刷新重试");
        }
        if (p.getCurrentIntentId() == null || !p.getCurrentIntentId().equals(intentId)) {
            throw new BizException(ErrorCode.NOT_QUEUE_HEAD);
        }
    }

    /** 显式更新状态：updateById 不更新 null，必须用 UpdateWrapper 才能置空 current_intent_id。 */
    private void updateProductState(Long id, int status, Long currentIntentId, LocalDateTime offShelfAt) {
        LambdaUpdateWrapper<Product> uw = new LambdaUpdateWrapper<Product>()
                .eq(Product::getId, id)
                .set(Product::getStatus, status)
                .set(Product::getCurrentIntentId, currentIntentId)
                .set(Product::getUpdatedAt, LocalDateTime.now());
        if (offShelfAt != null) {
            uw.set(Product::getOffShelfAt, offShelfAt);
        }
        productMapper.update(null, uw);
    }

    /** 图库校验：≤9 张、地址合法、去重，首张为主图。 */
    private List<String> normalizeImages(List<String> images) {
        if (images == null || images.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String raw : images) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String url = raw.trim();
            if (url.length() > 500) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "图片地址过长");
            }
            if (!(url.startsWith("/uploads/") || url.startsWith("http://") || url.startsWith("https://"))) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "图片地址不合法：" + url);
            }
            set.add(url);
        }
        if (set.size() > MAX_IMAGES) {
            throw new BizException(ErrorCode.IMAGES_TOO_MANY);
        }
        return new ArrayList<>(set);
    }

    private String writeImages(List<String> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(images);
        } catch (Exception e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR.getCode(), "图库序列化失败");
        }
    }

    // ============ SKU（ACP §4.2） ============

    /**
     * 发布/编辑时同步 SKU。
     * - skus 为空：publish 生成默认 SKU P-{id}；update 保留原 SKU，单默认 SKU 时同步商品价。
     * - skus 非空：按 skuNo/spec 匹配已有行，新增或更新；未提交的旧 SKU 置为已下架（status=3），不物理删除。
     */
    private void applySkus(Product p, List<ProductDtos.SkuInput> inputs, boolean publish,
                           BigDecimal fallbackPrice) {
        List<Sku> existing = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, p.getId())
                .orderByAsc(Sku::getId));

        if (inputs == null || inputs.isEmpty()) {
            if (publish || existing.isEmpty()) {
                insertSku(p.getId(), defaultSkuNo(p.getId()), null, fallbackPrice,
                        p.getStock() == null ? 0 : p.getStock(), 0);
            } else if (existing.size() == 1 && isDefaultSku(existing.get(0), p.getId())) {
                skuMapper.update(null, new LambdaUpdateWrapper<Sku>()
                        .eq(Sku::getId, existing.get(0).getId())
                        .set(Sku::getPrice, fallbackPrice)
                        .set(Sku::getUpdatedAt, LocalDateTime.now()));
            } else {
                // 前端从「多种款式」切回「单一款式」时不传 skus：下架原变体，生成默认 SKU，
                // 库存沿用商品当前汇总库存（前端 update 不改库存，后续走 stock-adjust）
                int currentStock = p.getStock() == null ? 0 : p.getStock();
                for (Sku s : existing) {
                    if (s.getStatus() == null || s.getStatus() != 3) {
                        skuMapper.update(null, new LambdaUpdateWrapper<Sku>()
                                .eq(Sku::getId, s.getId())
                                .set(Sku::getStatus, 3)
                                .set(Sku::getUpdatedAt, LocalDateTime.now()));
                    }
                }
                insertSku(p.getId(), defaultSkuNo(p.getId()), null, fallbackPrice, currentStock, 0);
                productMapper.update(null, new LambdaUpdateWrapper<Product>()
                        .eq(Product::getId, p.getId())
                        .set(Product::getPrice, fallbackPrice)
                        .set(Product::getStock, currentStock)
                        .set(Product::getUpdatedAt, LocalDateTime.now()));
            }
            return;
        }

        Map<String, Sku> byNo = new HashMap<>();
        Set<String> usedNos = new HashSet<>();
        for (Sku s : existing) {
            byNo.put(s.getSkuNo(), s);
            usedNos.add(s.getSkuNo());
        }
        Set<String> kept = new HashSet<>();
        Set<String> seenSpec = new HashSet<>();
        Set<String> seenNo = new HashSet<>();

        for (int i = 0; i < inputs.size(); i++) {
            int row = i + 1;
            ProductDtos.SkuInput input = inputs.get(i);
            if (input == null) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "第 " + row + " 个 SKU 为空");
            }
            Map<String, String> spec = normalizeSpec(input.specJson(), row);
            String specJson = spec.isEmpty() ? null : writeSpec(spec);
            if (!seenSpec.add(specJson == null ? "" : specJson)) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "第 " + row + " 个 SKU 规格重复");
            }
            BigDecimal price = input.price() == null ? fallbackPrice : input.price();
            if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                        "第 " + row + " 个 SKU 价格必须大于 0");
            }

            // 编码优先级：编辑回传的 skuNo > 规格码 code > 按 spec 生成哈希
            String explicitNo = input.skuNo() == null ? null : input.skuNo().trim();
            String code = input.code() == null ? null : input.code().trim().toUpperCase();
            if ((explicitNo == null || explicitNo.isEmpty()) && code != null && !code.isEmpty()) {
                if (!code.matches("[A-Z0-9]{1,20}")) {
                    throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                            "第 " + row + " 个 SKU 代号只能用大写字母或数字，最多 20 位");
                }
                explicitNo = defaultSkuNo(p.getId()) + "-" + code;
            }

            Sku target = null;
            if (explicitNo != null && !explicitNo.isEmpty()) {
                String prefix = defaultSkuNo(p.getId());
                if (!explicitNo.equals(prefix) && !explicitNo.startsWith(prefix + "-")) {
                    throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                            "第 " + row + " 个 SKU 编码不属于当前商品：" + explicitNo);
                }
                if (!seenNo.add(explicitNo)) {
                    throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                            "第 " + row + " 个 SKU 编码重复");
                }
                usedNos.add(explicitNo);
                target = byNo.get(explicitNo);
                if (target == null) {
                    Sku occupied = skuMapper.selectOne(new LambdaQueryWrapper<Sku>()
                            .eq(Sku::getSkuNo, explicitNo));
                    if (occupied != null) {
                        throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                                "SKU 编码已被占用：" + explicitNo);
                    }
                }
            } else {
                for (Sku s : existing) {
                    if (!kept.contains(s.getSkuNo()) && sameSpec(s.getSpecJson(), spec)) {
                        target = s;
                        break;
                    }
                }
            }

            if (target == null) {
                String skuNo = explicitNo == null || explicitNo.isEmpty()
                        ? generateSkuNo(p.getId(), specJson, usedNos)
                        : explicitNo;
                usedNos.add(skuNo);
                int stock = input.stock() == null
                        ? (publish ? (p.getStock() == null ? 0 : p.getStock()) : 0)
                        : input.stock();
                insertSku(p.getId(), skuNo, specJson, price, stock, 0);
            } else {
                int stock = input.stock() == null
                        ? (target.getStock() == null ? 0 : target.getStock())
                        : input.stock();
                Integer beforeStock = target.getStock();
                skuMapper.update(null, new LambdaUpdateWrapper<Sku>()
                        .eq(Sku::getId, target.getId())
                        .set(Sku::getSpecJson, specJson)
                        .set(Sku::getPrice, price)
                        .set(Sku::getStock, stock)
                        .set(Sku::getStatus, 0)
                        .set(Sku::getUpdatedAt, LocalDateTime.now()));
                // 迭代 6：编辑商品把某 SKU 从缺货改为有货时，同步置为已到货
                stockNotifyService.markArrivedIfRestocked(target.getSkuNo(), beforeStock, stock);
                kept.add(target.getSkuNo());
            }
        }

        // 编辑页未提交的旧 SKU 视为删除：只下架，保留行，避免历史购物车/订单引用断掉
        for (Sku s : existing) {
            if (!kept.contains(s.getSkuNo())) {
                skuMapper.update(null, new LambdaUpdateWrapper<Sku>()
                        .eq(Sku::getId, s.getId())
                        .set(Sku::getStatus, 3)
                        .set(Sku::getUpdatedAt, LocalDateTime.now()));
            }
        }
        syncProductFromSkus(p.getId(), fallbackPrice);
    }

    private void applyStockChange(Product p, int delta, String skuNo) {
        List<Sku> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, p.getId())
                .orderByAsc(Sku::getId));
        if (skuNo != null && !skuNo.isBlank()) {
            String targetNo = skuNo.trim();
            Sku target = skus.stream()
                    .filter(s -> targetNo.equals(s.getSkuNo()))
                    .findFirst()
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND.getCode(),
                            "SKU 不存在：" + targetNo));
            adjustSkuStock(target.getId(), delta);
            // 迭代 6：0→>0 时把该 SKU 的待到货订阅置为已到货（同一事务）
            Sku latestTarget = skuMapper.selectById(target.getId());
            stockNotifyService.markArrivedIfRestocked(target.getSkuNo(), target.getStock(),
                    latestTarget == null ? null : latestTarget.getStock());
            syncProductStock(p.getId());
            return;
        }
        if (skus.size() > 1) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "该商品有多个规格，请传 skuNo");
        }
        if (skus.size() == 1) {
            Sku only = skus.get(0);
            adjustSkuStock(only.getId(), delta);
            Sku latestOnly = skuMapper.selectById(only.getId());
            stockNotifyService.markArrivedIfRestocked(only.getSkuNo(), only.getStock(),
                    latestOnly == null ? null : latestOnly.getStock());
            syncProductStock(p.getId());
            return;
        }
        // 历史商品还没有 SKU 行：先按旧流程改 product.stock，再补默认 SKU
        Integer beforeStock = p.getStock();
        if (productMapper.addStock(p.getId(), delta) != 1) {
            if (delta < 0) {
                throw new BizException(ErrorCode.STOCK_BELOW_ZERO);
            }
            throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
        }
        Product latest = reload(p.getId());
        // 无 SKU 行旧商品：订阅存在 P-{productId} 下
        stockNotifyService.markArrivedIfRestocked(defaultSkuNo(p.getId()), beforeStock, latest.getStock());
        insertSku(p.getId(), defaultSkuNo(p.getId()), null, latest.getPrice(),
                latest.getStock() == null ? 0 : latest.getStock(), 0);
    }

    private void adjustSkuStock(Long skuId, int delta) {
        if (skuMapper.addStock(skuId, delta) != 1) {
            if (delta < 0) {
                throw new BizException(ErrorCode.STOCK_BELOW_ZERO);
            }
            throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
        }
    }

    /** product.stock 作为 SKU 库存汇总镜像，供 Web 列表/旧流程展示。 */
    private void syncProductStock(Long productId) {
        List<Sku> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, productId));
        int stock = skus.stream()
                .filter(s -> s.getStatus() == null || s.getStatus() != 3)
                .mapToInt(s -> s.getStock() == null ? 0 : s.getStock())
                .sum();
        productMapper.update(null, new LambdaUpdateWrapper<Product>()
                .eq(Product::getId, productId)
                .set(Product::getStock, stock)
                .set(Product::getUpdatedAt, LocalDateTime.now()));
    }

    /** 商品展示价取在售 SKU 最低价，库存取在售 SKU 汇总。 */
    private void syncProductFromSkus(Long productId, BigDecimal fallbackPrice) {
        List<Sku> active = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, productId)
                .ne(Sku::getStatus, 3));
        if (active.isEmpty()) {
            return;
        }
        BigDecimal min = active.stream()
                .map(Sku::getPrice)
                .filter(Objects::nonNull)
                .min(BigDecimal::compareTo)
                .orElse(fallbackPrice);
        int stock = active.stream()
                .mapToInt(s -> s.getStock() == null ? 0 : s.getStock())
                .sum();
        productMapper.update(null, new LambdaUpdateWrapper<Product>()
                .eq(Product::getId, productId)
                .set(Product::getPrice, min)
                .set(Product::getStock, stock)
                .set(Product::getUpdatedAt, LocalDateTime.now()));
    }

    private void insertSku(Long productId, String skuNo, String specJson,
                           BigDecimal price, int stock, int status) {
        Sku sku = new Sku();
        sku.setProductId(productId);
        sku.setSkuNo(skuNo);
        sku.setSpecJson(specJson);
        sku.setPrice(price);
        sku.setStock(stock);
        sku.setStatus(status);
        sku.setCreatedAt(LocalDateTime.now());
        sku.setUpdatedAt(LocalDateTime.now());
        skuMapper.insert(sku);
    }

    private Map<String, String> normalizeSpec(Map<String, String> spec, int row) {
        if (spec == null || spec.isEmpty()) {
            return Map.of();
        }
        if (spec.size() > 10) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                    "第 " + row + " 个 SKU 规格项不能超过 10 个");
        }
        Map<String, String> normalized = new java.util.TreeMap<>();
        for (Map.Entry<String, String> entry : spec.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            if (key.isEmpty() || value.isEmpty()) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                        "第 " + row + " 个 SKU 的规格键和值都不能为空");
            }
            if (key.length() > 20 || value.length() > 50) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(),
                        "第 " + row + " 个 SKU 的规格过长");
            }
            normalized.put(key, value);
        }
        return normalized;
    }

    private boolean sameSpec(String specJson, Map<String, String> spec) {
        if (spec == null || spec.isEmpty()) {
            return specJson == null || specJson.isBlank();
        }
        if (specJson == null || specJson.isBlank()) {
            return false;
        }
        try {
            Map<String, String> saved = objectMapper.readValue(specJson,
                    new TypeReference<Map<String, String>>() {
                    });
            return saved.equals(spec);
        } catch (Exception e) {
            return false;
        }
    }

    private String writeSpec(Map<String, String> spec) {
        try {
            return objectMapper.writeValueAsString(spec);
        } catch (Exception e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR.getCode(), "规格序列化失败");
        }
    }

    private String defaultSkuNo(Long productId) {
        return "P-" + productId;
    }

    private boolean isDefaultSku(Sku sku, Long productId) {
        return defaultSkuNo(productId).equals(sku.getSkuNo());
    }

    /** 变体编码：P-{productId}-{spec JSON SHA-256 前 8 位大写}，冲突时追加序号。 */
    private String generateSkuNo(Long productId, String specJson, Set<String> used) {
        String base = defaultSkuNo(productId);
        if (specJson == null || specJson.isBlank()) {
            return base;
        }
        String hash = sha256(specJson).substring(0, 8).toUpperCase();
        String candidate = base + "-" + hash;
        int suffix = 2;
        while (used.contains(candidate)) {
            // 不追加连字符：前端把 skuNo 第三段之后整体当规格码，只允许大写字母/数字
            candidate = base + "-" + hash + suffix++;
        }
        return candidate;
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR.getCode(), "SKU 编码生成失败");
        }
    }
}
