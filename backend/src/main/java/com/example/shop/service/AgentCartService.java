package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.shop.common.AcpException;
import com.example.shop.config.AcpProperties;
import com.example.shop.dto.AgentCartDtos;
import com.example.shop.entity.AcpCart;
import com.example.shop.entity.AcpCartItem;
import com.example.shop.entity.IdempotencyKey;
import com.example.shop.entity.Product;
import com.example.shop.entity.Sku;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.AcpCartItemMapper;
import com.example.shop.mapper.AcpCartMapper;
import com.example.shop.mapper.IdempotencyKeyMapper;
import com.example.shop.mapper.ProductMapper;
import com.example.shop.mapper.SkuMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ACP 购物车服务（迭代 5 · 22778 / 22779）。
 *
 * 实现口径（杜美芳《接入协议约定-ACP》）：
 * - 4 个端点：POST /carts、GET /carts/{id}、PUT /carts/{id}、POST /carts/{id}/cancel；
 * - 金额整数分，字段名 unit_amount / amount，禁止 *_cents；
 * - Cart TTL 7 天，过期/已取消查车 → 404 CART_NOT_FOUND；
 * - POST 必带 Idempotency-Key，命中回放首次响应并标记 Idempotent-Replayed；
 * - 与 Web 旧 cart 表隔离，使用 acp_cart / acp_cart_item，不破坏 /api/buyer/cart。
 */
@Service
public class AgentCartService {

    private static final String SCOPE_CREATE = "POST /carts";
    private static final String SCOPE_CANCEL = "POST /carts/{id}/cancel";
    private static final int IDEM_TTL_HOURS = 24;
    private static final String STATUS_ACTIVE = "active";
    private static final String STATUS_CANCELED = "canceled";
    private static final Pattern DEFAULT_SKU = Pattern.compile("^P-(\\d+)$");

    private final AcpCartMapper acpCartMapper;
    private final AcpCartItemMapper acpCartItemMapper;
    private final SkuMapper skuMapper;
    private final ProductMapper productMapper;
    private final IdempotencyKeyMapper idempotencyKeyMapper;
    private final ObjectMapper objectMapper;
    private final AcpProperties acpProperties;

    public AgentCartService(AcpCartMapper acpCartMapper,
                            AcpCartItemMapper acpCartItemMapper,
                            SkuMapper skuMapper,
                            ProductMapper productMapper,
                            IdempotencyKeyMapper idempotencyKeyMapper,
                            ObjectMapper objectMapper,
                            AcpProperties acpProperties) {
        this.acpCartMapper = acpCartMapper;
        this.acpCartItemMapper = acpCartItemMapper;
        this.skuMapper = skuMapper;
        this.productMapper = productMapper;
        this.idempotencyKeyMapper = idempotencyKeyMapper;
        this.objectMapper = objectMapper;
        this.acpProperties = acpProperties;
    }

    /** 服务层直接给出 HTTP 状态码与响应 JSON，便于幂等快照原样回放。 */
    public record AcpResult(int status, String body, boolean replayed) {
    }

    /** POST /carts：201 建车；同 Idempotency-Key 重放首次响应。 */
    @Transactional
    public AcpResult create(String idempotencyKey, AgentCartDtos.CreateCartRequest req) {
        AcpResult replay = beginIdempotent(SCOPE_CREATE, idempotencyKey, req);
        if (replay != null) {
            return replay;
        }
        // 协议允许空 body（匿名空车），PUT 的 line_items 仍是必填
        List<AgentCartDtos.ItemInput> items = req == null || req.items() == null
                ? List.of()
                : requireItems(req.items(), "$.items");
        if (req != null && req.currency() != null && !req.currency().isBlank()
                && !"CNY".equalsIgnoreCase(req.currency())) {
            throw AcpException.invalidParams("currency 仅支持 CNY", "$.currency");
        }

        LocalDateTime now = LocalDateTime.now();
        AcpCart cart = new AcpCart();
        cart.setId("cart_" + UUID.randomUUID().toString().replace("-", ""));
        cart.setStatus(STATUS_ACTIVE);
        cart.setCurrency("CNY");
        if (req != null && req.buyer() != null) {
            cart.setBuyerId(req.buyer().id());
            cart.setBuyerName(req.buyer().name());
        }
        cart.setCreatedAt(now);
        cart.setUpdatedAt(now);
        cart.setExpiresAt(now.plusDays(acpProperties.getCartTtlDays()));
        acpCartMapper.insert(cart);
        insertItems(cart.getId(), items);

        String body = toJson(view(cart));
        completeIdempotent(SCOPE_CREATE, idempotencyKey, 201, body);
        return new AcpResult(201, body, false);
    }

    /** GET /carts/{id}：过期/已取消 → 404 CART_NOT_FOUND。 */
    public AgentCartDtos.CartView get(String cartId) {
        return view(requireActiveCart(cartId));
    }

    /** PUT /carts/{id}：全量替换 line_items，totals 重算。 */
    @Transactional
    public AgentCartDtos.CartView replace(String cartId, AgentCartDtos.ReplaceCartRequest req) {
        AcpCart cart = requireActiveCart(cartId);
        List<AgentCartDtos.ItemInput> items = requireItems(
                req == null ? null : req.lineItems(), "$.line_items");
        acpCartItemMapper.delete(new LambdaQueryWrapper<AcpCartItem>()
                .eq(AcpCartItem::getCartId, cart.getId()));
        insertItems(cart.getId(), items);
        cart.setUpdatedAt(LocalDateTime.now());
        acpCartMapper.updateById(cart);
        return view(cart);
    }

    /** POST /carts/{id}/cancel：active → canceled；重复取消 → 405 无 body。 */
    @Transactional
    public AcpResult cancel(String idempotencyKey, String cartId) {
        AcpResult replay = beginIdempotent(SCOPE_CANCEL, idempotencyKey, null);
        if (replay != null) {
            return replay;
        }
        AcpCart cart = acpCartMapper.selectById(cartId);
        if (cart == null || isExpired(cart)) {
            throw AcpException.cartNotFound("购物车不存在或已过期");
        }
        if (STATUS_CANCELED.equals(cart.getStatus())) {
            completeIdempotent(SCOPE_CANCEL, idempotencyKey, 405, null);
            return new AcpResult(405, null, false);
        }
        cart.setStatus(STATUS_CANCELED);
        cart.setUpdatedAt(LocalDateTime.now());
        acpCartMapper.updateById(cart);

        String body = toJson(view(cart));
        completeIdempotent(SCOPE_CANCEL, idempotencyKey, 200, body);
        return new AcpResult(200, body, false);
    }

    // ---------------- 购物车读取与校验 ----------------

    private AcpCart requireActiveCart(String cartId) {
        if (cartId == null || cartId.isBlank()) {
            throw AcpException.cartNotFound("购物车不存在");
        }
        AcpCart cart = acpCartMapper.selectById(cartId);
        if (cart == null || isExpired(cart) || !STATUS_ACTIVE.equals(cart.getStatus())) {
            throw AcpException.cartNotFound("购物车不存在、已过期或已取消");
        }
        return cart;
    }

    private boolean isExpired(AcpCart cart) {
        return cart.getExpiresAt() == null || cart.getExpiresAt().isBefore(LocalDateTime.now());
    }

    /** 校验并合并商品行：id 必须是可购买的 SKU，quantity > 0，重复 SKU 累加。 */
    private List<AgentCartDtos.ItemInput> requireItems(List<AgentCartDtos.ItemInput> raw, String path) {
        if (raw == null) {
            throw AcpException.invalidParams("items 不能为空", path);
        }
        Map<String, Integer> merged = new LinkedHashMap<>();
        for (int i = 0; i < raw.size(); i++) {
            AgentCartDtos.ItemInput item = raw.get(i);
            String itemPath = path + "[" + i + "]";
            if (item == null || item.id() == null || item.id().isBlank()) {
                throw AcpException.invalidParams("商品 SKU 编码不能为空", itemPath + ".id");
            }
            if (item.quantity() == null || item.quantity() < 0) {
                throw AcpException.invalidParams("quantity 不能为负数", itemPath + ".quantity");
            }
            // 协议：quantity=0 视为删除该行（PUT 全量替换时直接忽略）
            if (item.quantity() == 0) {
                continue;
            }
            String skuNo = item.id().trim();
            requirePurchasableSku(skuNo, itemPath + ".id");
            merged.merge(skuNo, item.quantity(), Integer::sum);
        }
        List<AgentCartDtos.ItemInput> items = new ArrayList<>(merged.size());
        merged.forEach((skuNo, quantity) -> items.add(new AgentCartDtos.ItemInput(skuNo, quantity)));
        return items;
    }

    private Sku requirePurchasableSku(String skuNo, String param) {
        Sku sku = findSku(skuNo);
        if (sku == null) {
            throw AcpException.productNotFound("SKU 不存在：" + skuNo, param);
        }
        if (sku.getStatus() == null || sku.getStatus() != 0) {
            throw AcpException.productNotFound("SKU 已下架：" + skuNo, param);
        }
        Product product = productMapper.selectById(sku.getProductId());
        if (product == null || product.getStatus() == null
                || product.getStatus() != ProductStatus.ON_SALE.getCode()) {
            throw AcpException.productNotFound("商品已下架：" + skuNo, param);
        }
        return sku;
    }

    /**
     * 按 sku_no 找 SKU；只有「完全没有 SKU 行」的存量单规格商品才允许用 P-{productId} 兜底。
     * 多规格商品即使传来 P-{id} 也返回 null，避免 GET /carts/{id} 合成假 SKU。
     */
    private Sku findSku(String skuNo) {
        Sku sku = skuMapper.selectOne(new LambdaQueryWrapper<Sku>().eq(Sku::getSkuNo, skuNo));
        if (sku != null) {
            return sku;
        }
        Matcher matcher = DEFAULT_SKU.matcher(skuNo);
        if (!matcher.matches()) {
            return null;
        }
        long productId;
        try {
            productId = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
        Product product = productMapper.selectById(productId);
        if (product == null) {
            return null;
        }
        Long skuCount = skuMapper.selectCount(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getProductId, productId));
        if (skuCount != null && skuCount > 0) {
            // 已生成 SKU 的商品（尤其是多规格）：P-{id} 不是真实 SKU，禁止兜底
            return null;
        }
        Sku synthesized = new Sku();
        synthesized.setProductId(product.getId());
        synthesized.setSkuNo(skuNo);
        synthesized.setPrice(product.getPrice());
        synthesized.setStock(product.getStock());
        synthesized.setStatus(product.getStatus() != null
                && product.getStatus() == ProductStatus.ON_SALE.getCode() ? 0 : 1);
        return synthesized;
    }

    private void insertItems(String cartId, List<AgentCartDtos.ItemInput> items) {
        LocalDateTime now = LocalDateTime.now();
        for (AgentCartDtos.ItemInput item : items) {
            AcpCartItem row = new AcpCartItem();
            row.setCartId(cartId);
            row.setSkuNo(item.id());
            row.setQuantity(item.quantity());
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            acpCartItemMapper.insert(row);
        }
    }

    // ---------------- 响应组装 ----------------

    private AgentCartDtos.CartView view(AcpCart cart) {
        List<AcpCartItem> rows = acpCartItemMapper.selectList(new LambdaQueryWrapper<AcpCartItem>()
                .eq(AcpCartItem::getCartId, cart.getId())
                .orderByAsc(AcpCartItem::getId));
        List<AgentCartDtos.LineItemView> lineItems = new ArrayList<>(rows.size());
        int subtotal = 0;
        for (AcpCartItem row : rows) {
            Sku sku = findSku(row.getSkuNo());
            if (sku == null) {
                throw AcpException.productNotFound("购物车中的 SKU 已失效：" + row.getSkuNo(), null);
            }
            Product product = productMapper.selectById(sku.getProductId());
            String name = product != null && product.getName() != null
                    ? product.getName() : row.getSkuNo();
            name = withSpec(name, sku.getSpecJson());
            int quantity = row.getQuantity() == null ? 0 : row.getQuantity();
            int unitAmount = toCents(sku.getPrice());
            int amount = unitAmount * quantity;
            lineItems.add(new AgentCartDtos.LineItemView(
                    row.getSkuNo(), name, quantity, unitAmount, amount));
            subtotal += amount;
        }
        List<AgentCartDtos.TotalView> totals = List.of(
                new AgentCartDtos.TotalView("subtotal", subtotal),
                new AgentCartDtos.TotalView("total", subtotal));

        AgentCartDtos.BuyerView buyer = cart.getBuyerId() == null && cart.getBuyerName() == null
                ? null
                : new AgentCartDtos.BuyerView(cart.getBuyerId(), cart.getBuyerName());

        String base = trimTrailingSlash(acpProperties.getPublicBaseUrl());
        List<AgentCartDtos.LinkView> links = List.of(
                new AgentCartDtos.LinkView("self", base + "/carts/" + cart.getId()),
                new AgentCartDtos.LinkView("update", base + "/carts/" + cart.getId()),
                new AgentCartDtos.LinkView("cancel", base + "/carts/" + cart.getId() + "/cancel"));

        return new AgentCartDtos.CartView(
                cart.getId(),
                cart.getStatus(),
                cart.getCurrency(),
                lineItems,
                totals,
                buyer,
                links,
                iso(cart.getCreatedAt()),
                iso(cart.getUpdatedAt()),
                iso(cart.getExpiresAt()));
    }

    /** SKU 名称含规格：product.name + spec_json 的值，如「保温杯 500ml 黑色」。 */
    private String withSpec(String base, String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return base;
        }
        try {
            Map<String, String> spec = objectMapper.readValue(specJson,
                    new TypeReference<Map<String, String>>() {
                    });
            if (spec.isEmpty()) {
                return base;
            }
            StringBuilder name = new StringBuilder(base);
            for (String value : spec.values()) {
                if (value != null && !value.isBlank()) {
                    name.append(' ').append(value);
                }
            }
            return name.toString();
        } catch (JsonProcessingException e) {
            return base;
        }
    }

    /** 元 → 整数分，四舍五入到分。 */
    private int toCents(BigDecimal yuan) {
        if (yuan == null) {
            return 0;
        }
        return yuan.multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact();
    }

    /** ISO 8601 UTC，如 2026-11-19T10:00:00Z。 */
    private String iso(LocalDateTime time) {
        if (time == null) {
            return null;
        }
        return time.atZone(ZoneId.systemDefault()).toInstant()
                .truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private String trimTrailingSlash(String url) {
        String value = url == null ? "" : url.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    // ---------------- 幂等（协议 §3 / G-04） ----------------

    /**
     * 抢占幂等键：返回 null 表示首次请求，继续执行业务；
     * 返回 AcpResult 表示命中回放；同 key 异 body / 处理中 → 409。
     */
    private AcpResult beginIdempotent(String scope, String idempotencyKey, Object body) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw AcpException.invalidParams("缺少 Idempotency-Key 请求头", "$.header.Idempotency-Key");
        }
        String key = idempotencyKey.trim();
        if (key.length() > 255) {
            throw AcpException.invalidParams("Idempotency-Key 长度不能超过 255", "$.header.Idempotency-Key");
        }
        String hash = sha256(body);
        LocalDateTime now = LocalDateTime.now();
        IdempotencyKey existing = findIdem(scope, key);
        if (existing != null) {
            if (existing.getExpiresAt() != null && existing.getExpiresAt().isBefore(now)) {
                idempotencyKeyMapper.deleteById(existing.getId());
            } else {
                if (!hash.equals(existing.getRequestHash())) {
                    throw AcpException.idempotencyConflict("Idempotency-Key 已用于不同请求");
                }
                if (existing.getStatusCode() == null) {
                    throw AcpException.idempotencyConflict("相同 Idempotency-Key 的请求正在处理中");
                }
                return new AcpResult(existing.getStatusCode(), existing.getResponseBody(), true);
            }
        }
        IdempotencyKey row = new IdempotencyKey();
        row.setIdemKey(key);
        row.setScope(scope);
        row.setRequestHash(hash);
        row.setCreatedAt(now);
        row.setExpiresAt(now.plusHours(IDEM_TTL_HOURS));
        try {
            idempotencyKeyMapper.insert(row);
        } catch (DuplicateKeyException e) {
            IdempotencyKey concurrent = findIdem(scope, key);
            if (concurrent != null && hash.equals(concurrent.getRequestHash())
                    && concurrent.getStatusCode() != null) {
                return new AcpResult(concurrent.getStatusCode(), concurrent.getResponseBody(), true);
            }
            throw AcpException.idempotencyConflict("相同 Idempotency-Key 的请求正在处理中");
        }
        return null;
    }

    private void completeIdempotent(String scope, String idempotencyKey, int status, String body) {
        IdempotencyKey row = findIdem(scope, idempotencyKey.trim());
        if (row == null) {
            return;
        }
        row.setStatusCode(status);
        row.setResponseBody(body);
        idempotencyKeyMapper.updateById(row);
    }

    private IdempotencyKey findIdem(String scope, String key) {
        return idempotencyKeyMapper.selectOne(new LambdaQueryWrapper<IdempotencyKey>()
                .eq(IdempotencyKey::getScope, scope)
                .eq(IdempotencyKey::getIdemKey, key));
    }

    private String sha256(Object body) {
        try {
            byte[] json = objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw AcpException.internalError("请求体哈希计算失败");
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw AcpException.internalError("响应序列化失败");
        }
    }
}
