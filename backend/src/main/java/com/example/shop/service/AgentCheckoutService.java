package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.shop.common.AcpException;
import com.example.shop.common.AcpIdempotency;
import com.example.shop.config.AcpProperties;
import com.example.shop.dto.AgentCheckoutDtos;
import com.example.shop.entity.AcpCart;
import com.example.shop.entity.AcpCartItem;
import com.example.shop.entity.Buyer;
import com.example.shop.entity.Cart;
import com.example.shop.entity.CheckoutSession;
import com.example.shop.entity.Order;
import com.example.shop.entity.OrderItem;
import com.example.shop.entity.Product;
import com.example.shop.entity.Sku;
import com.example.shop.enums.OrderStatus;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.AcpCartItemMapper;
import com.example.shop.mapper.AcpCartMapper;
import com.example.shop.mapper.BuyerMapper;
import com.example.shop.mapper.CartMapper;
import com.example.shop.mapper.CheckoutSessionMapper;
import com.example.shop.mapper.OrderItemMapper;
import com.example.shop.mapper.OrderMapper;
import com.example.shop.mapper.ProductMapper;
import com.example.shop.mapper.SkuMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ACP Checkout 服务（迭代 5 · A3-1 ~ A3-5）。
 *
 * 口径（《接口约定-Feed与Checkout》§3）：
 * - 五端点：创建 / 更新 / 检索 / 完成 / 取消；
 * - 三态：in_progress → completed / canceled，终态不可推进，重复推进 405 无 body；
 * - 创建与更新只校验 SKU 在售、不扣库存，库存只在 complete 用 CAS 扣；
 * - 明细 / 合计 / 提示以 JSON 快照落库，GET 永远返回权威状态；
 * - 所有 POST 必带 Idempotency-Key，命中回放首次响应。
 */
@Service
public class AgentCheckoutService {

    private static final String IN_PROGRESS = "in_progress";
    private static final String COMPLETED = "completed";
    private static final String CANCELED = "canceled";

    private static final String SCOPE_CREATE = "POST /checkout_sessions";
    private static final String SCOPE_UPDATE = "POST /checkout_sessions/{id}";
    private static final String SCOPE_COMPLETE = "POST /checkout_sessions/{id}/complete";
    private static final String SCOPE_CANCEL = "POST /checkout_sessions/{id}/cancel";

    private static final int MAX_QUANTITY = 999;
    /** 建单后的支付时限（小时），与 OrderService 站内下单保持一致，超时由 OrderTimeoutJob 取消。 */
    private static final int PAY_TIMEOUT_HOURS = 24;
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Pattern DEFAULT_SKU = Pattern.compile("^P-(\\d+)$");

    private final CheckoutSessionMapper checkoutSessionMapper;
    private final SkuMapper skuMapper;
    private final ProductMapper productMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final BuyerMapper buyerMapper;
    private final CartMapper cartMapper;
    private final AcpCartMapper acpCartMapper;
    private final AcpCartItemMapper acpCartItemMapper;
    private final AcpIdempotency idempotency;
    private final ObjectMapper objectMapper;
    private final AcpProperties acpProperties;
    private final BCryptPasswordEncoder passwordEncoder;

    public AgentCheckoutService(CheckoutSessionMapper checkoutSessionMapper,
                                SkuMapper skuMapper,
                                ProductMapper productMapper,
                                OrderMapper orderMapper,
                                OrderItemMapper orderItemMapper,
                                BuyerMapper buyerMapper,
                                CartMapper cartMapper,
                                AcpCartMapper acpCartMapper,
                                AcpCartItemMapper acpCartItemMapper,
                                AcpIdempotency idempotency,
                                ObjectMapper objectMapper,
                                AcpProperties acpProperties,
                                BCryptPasswordEncoder passwordEncoder) {
        this.checkoutSessionMapper = checkoutSessionMapper;
        this.skuMapper = skuMapper;
        this.productMapper = productMapper;
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.buyerMapper = buyerMapper;
        this.cartMapper = cartMapper;
        this.acpCartMapper = acpCartMapper;
        this.acpCartItemMapper = acpCartItemMapper;
        this.idempotency = idempotency;
        this.objectMapper = objectMapper;
        this.acpProperties = acpProperties;
        this.passwordEncoder = passwordEncoder;
    }

    /** 服务层直接给出状态码与响应体，便于幂等快照原样回放。 */
    public record AcpResult(int status, String body, boolean replayed) {
    }

    // ============ A3-1 创建会话（201） ============

    @Transactional
    public AcpResult create(String idempotencyKey, AgentCheckoutDtos.CreateSessionRequest req) {
        AcpIdempotency.Hit hit = idempotency.begin(SCOPE_CREATE, idempotencyKey, req);
        if (hit != null) {
            return new AcpResult(hit.statusCode(), hit.body(), true);
        }
        String currency = req == null ? null : req.currency();
        if (currency != null && !currency.isBlank() && !"CNY".equalsIgnoreCase(currency)) {
            throw AcpException.invalidParams("currency 仅支持 CNY", "$.currency");
        }
        List<AgentCheckoutDtos.LineItemView> lineItems = resolveItems(req == null ? null : req.lineItems());

        LocalDateTime now = LocalDateTime.now();
        CheckoutSession session = new CheckoutSession();
        session.setId(nextSessionId());
        session.setStatus(IN_PROGRESS);
        session.setCurrency("CNY");
        if (req != null && req.buyer() != null) {
            session.setBuyerId(req.buyer().id());
            session.setBuyerName(req.buyer().name());
        }
        session.setLineItemsJson(toJson(lineItems));
        session.setTotalsJson(toJson(totals(lineItems)));
        session.setMessagesJson("[]");
        session.setExpiresAt(now.plusHours(acpProperties.getCheckoutTtlHours()));
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        insertSession(session);

        String body = toJson(view(session));
        idempotency.mark(SCOPE_CREATE, idempotencyKey, 201, body);
        return new AcpResult(201, body, false);
    }

    // ============ A3-3 检索会话（权威状态） ============

    public AgentCheckoutDtos.SessionView get(String sessionId) {
        CheckoutSession session = sessionId == null || sessionId.isBlank()
                ? null : checkoutSessionMapper.selectById(sessionId);
        if (session == null) {
            throw AcpException.sessionNotFound("结算会话不存在：" + sessionId);
        }
        ensureNotExpired(session);
        return view(session);
    }

    // ============ A3-2 更新会话（全量替换） ============

    @Transactional
    public AcpResult replace(String idempotencyKey, String sessionId,
                             AgentCheckoutDtos.UpdateSessionRequest req) {
        AcpIdempotency.Hit hit = idempotency.begin(SCOPE_UPDATE, idempotencyKey, req);
        if (hit != null) {
            return new AcpResult(hit.statusCode(), hit.body(), true);
        }
        CheckoutSession session = checkoutSessionMapper.selectByIdForUpdate(sessionId);
        if (session == null) {
            throw AcpException.sessionNotFound("结算会话不存在：" + sessionId);
        }
        ensureNotExpired(session);
        if (!IN_PROGRESS.equals(session.getStatus())) {
            idempotency.mark(SCOPE_UPDATE, idempotencyKey, 405, null);
            return new AcpResult(405, null, false);
        }
        List<AgentCheckoutDtos.LineItemView> lineItems = resolveItems(req == null ? null : req.lineItems());
        session.setLineItemsJson(toJson(lineItems));
        session.setTotalsJson(toJson(totals(lineItems)));
        session.setUpdatedAt(LocalDateTime.now());
        checkoutSessionMapper.updateById(session);

        String body = toJson(view(session));
        idempotency.mark(SCOPE_UPDATE, idempotencyKey, 200, body);
        return new AcpResult(200, body, false);
    }

    // ============ A3-4 完成下单：幂等回放 + 库存 CAS + 建单 ============

    @Transactional
    public AcpResult complete(String idempotencyKey, String sessionId,
                              AgentCheckoutDtos.CompleteRequest req) {
        AcpIdempotency.Hit hit = idempotency.begin(SCOPE_COMPLETE, idempotencyKey, req);
        if (hit != null) {
            return new AcpResult(hit.statusCode(), hit.body(), true);
        }
        CheckoutSession session = checkoutSessionMapper.selectByIdForUpdate(sessionId);
        if (session == null) {
            throw AcpException.sessionNotFound("结算会话不存在：" + sessionId);
        }
        ensureNotExpired(session);
        if (!IN_PROGRESS.equals(session.getStatus())) {
            idempotency.mark(SCOPE_COMPLETE, idempotencyKey, 405, null);
            return new AcpResult(405, null, false);
        }
        List<AgentCheckoutDtos.LineItemView> lineItems = readLineItems(session);

        // 1. 逐行 CAS 扣库存；任一行失败抛错，事务把已扣的行一起回滚
        Map<String, Sku> skuByNo = new LinkedHashMap<>();
        Set<Long> touchedProducts = new LinkedHashSet<>();
        for (int i = 0; i < lineItems.size(); i++) {
            AgentCheckoutDtos.LineItemView item = lineItems.get(i);
            String itemPath = "$.line_items[" + i + "]";
            Sku sku = findSku(item.id());
            if (sku == null) {
                throw AcpException.productNotFound("SKU 不存在：" + item.id(), itemPath + ".id");
            }
            if (skuMapper.deductStock(item.id(), item.quantity()) != 1) {
                if (sku.getStatus() == null || sku.getStatus() != 0) {
                    throw AcpException.productNotFound("SKU 已下架：" + item.id(), itemPath + ".id");
                }
                throw AcpException.stockNotEnough(
                        "库存不足：" + item.id() + " 仅剩 " + (sku.getStock() == null ? 0 : sku.getStock()),
                        itemPath + ".quantity");
            }
            skuByNo.put(item.id(), sku);
            touchedProducts.add(sku.getProductId());
        }
        // product.stock 是 SKU 库存的汇总镜像，重算后 Web 端不会继续显示旧库存
        for (Long productId : touchedProducts) {
            productMapper.syncStockFromSkus(productId);
        }

        // 2. 建订单：状态 15 待支付（与站内下单一致，PaymentService 只认 15），明细带 sku_no 快照
        String buyerId = req != null && req.buyer() != null && req.buyer().id() != null
                && !req.buyer().id().isBlank() ? req.buyer().id().trim() : session.getBuyerId();
        String buyerName = req != null && req.buyer() != null && req.buyer().name() != null
                && !req.buyer().name().isBlank() ? req.buyer().name().trim() : session.getBuyerName();
        Long customerId = ensureBuyerId(buyerId, buyerName);

        LocalDateTime now = LocalDateTime.now();
        Order order = new Order();
        order.setOrderNo(nextOrderNo());
        order.setCustomerId(customerId);
        order.setTotalAmount(toYuan(subtotal(lineItems)));
        order.setStatus(OrderStatus.WAIT_PAY.getCode());
        order.setPayDeadline(now.plusHours(PAY_TIMEOUT_HOURS));
        order.setCheckoutSessionId(session.getId());
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderMapper.insert(order);

        for (AgentCheckoutDtos.LineItemView item : lineItems) {
            Sku sku = skuByNo.get(item.id());
            OrderItem row = new OrderItem();
            row.setOrderId(order.getId());
            row.setProductId(sku.getProductId());
            row.setSkuNo(item.id());
            row.setProductName(item.name());
            row.setPrice(toYuan(item.unitPrice()));
            row.setQuantity(item.quantity());
            row.setSubtotal(toYuan(item.lineTotal()));
            orderItemMapper.insert(row);
        }

        // 3. 会话置 completed 并关联订单；GET 之后始终返回同一订单，不重复下单
        session.setStatus(COMPLETED);
        session.setOrderId(order.getId());
        session.setUpdatedAt(now);
        checkoutSessionMapper.updateById(session);

        // 4. 下单出车（口径 R-12）：本次下单的 SKU 从买家 Web 车与 ACP 车移除，未下单行保留。
        //    Web cart 是 acp_cart_item 的同步源，只清 ACP 车会在下一次 Web 购物车操作时被同步回来。
        clearCartAfterComplete(buyerId, customerId, skuByNo.keySet(), touchedProducts);

        String body = toJson(view(session));
        idempotency.mark(SCOPE_COMPLETE, idempotencyKey, 200, body);
        return new AcpResult(200, body, false);
    }

    // ============ A3-5 取消会话（创建时未扣库存，故无需释放） ============

    @Transactional
    public AcpResult cancel(String idempotencyKey, String sessionId) {
        AcpIdempotency.Hit hit = idempotency.begin(SCOPE_CANCEL, idempotencyKey, null);
        if (hit != null) {
            return new AcpResult(hit.statusCode(), hit.body(), true);
        }
        CheckoutSession session = checkoutSessionMapper.selectByIdForUpdate(sessionId);
        if (session == null) {
            throw AcpException.sessionNotFound("结算会话不存在：" + sessionId);
        }
        ensureNotExpired(session);
        if (!IN_PROGRESS.equals(session.getStatus())) {
            idempotency.mark(SCOPE_CANCEL, idempotencyKey, 405, null);
            return new AcpResult(405, null, false);
        }
        session.setStatus(CANCELED);
        session.setUpdatedAt(LocalDateTime.now());
        checkoutSessionMapper.updateById(session);

        String body = toJson(view(session));
        idempotency.mark(SCOPE_CANCEL, idempotencyKey, 200, body);
        return new AcpResult(200, body, false);
    }

    // ---------------- 明细校验与金额快照 ----------------

    /** 合并重复 SKU、校验存在与在售，生成「分」为单位的明细快照。 */
    private List<AgentCheckoutDtos.LineItemView> resolveItems(List<AgentCheckoutDtos.ItemInput> raw) {
        if (raw == null || raw.isEmpty()) {
            throw AcpException.invalidParams("line_items 不能为空", "$.line_items");
        }
        Map<String, Integer> merged = new LinkedHashMap<>();
        for (int i = 0; i < raw.size(); i++) {
            AgentCheckoutDtos.ItemInput item = raw.get(i);
            String itemPath = "$.line_items[" + i + "]";
            if (item == null || item.id() == null || item.id().isBlank()) {
                throw AcpException.invalidParams("商品 SKU 编码不能为空", itemPath + ".id");
            }
            if (item.quantity() == null || item.quantity() < 1) {
                throw AcpException.invalidParams("quantity 必须大于 0", itemPath + ".quantity");
            }
            if (item.quantity() > MAX_QUANTITY) {
                throw AcpException.invalidParams("单行数量不能超过 " + MAX_QUANTITY, itemPath + ".quantity");
            }
            merged.merge(item.id().trim(), item.quantity(), Integer::sum);
        }

        List<AgentCheckoutDtos.LineItemView> lineItems = new ArrayList<>(merged.size());
        merged.forEach((skuNo, quantity) -> {
            Sku sku = requirePurchasableSku(skuNo);
            Product product = productMapper.selectById(sku.getProductId());
            int unitPrice = toCents(sku.getPrice());
            lineItems.add(new AgentCheckoutDtos.LineItemView(
                    skuNo, withSpec(product.getName(), sku.getSpecJson()),
                    quantity, unitPrice, unitPrice * quantity));
        });
        return lineItems;
    }

    private Sku requirePurchasableSku(String skuNo) {
        Sku sku = findSku(skuNo);
        if (sku == null) {
            throw AcpException.productNotFound("SKU 不存在：" + skuNo, "$.line_items");
        }
        if (sku.getStatus() == null || sku.getStatus() != 0) {
            throw AcpException.productNotFound("SKU 已下架：" + skuNo, "$.line_items");
        }
        Product product = productMapper.selectById(sku.getProductId());
        if (product == null || product.getStatus() == null
                || product.getStatus() != ProductStatus.ON_SALE.getCode()) {
            throw AcpException.productNotFound("商品已下架：" + skuNo, "$.line_items");
        }
        return sku;
    }

    /**
     * 按 sku_no 找 SKU；仅当商品没有任何 SKU 行（存量单规格商品尚未生成默认 SKU）时，
     * 才允许按 P-{productId} 用 product 的价格/库存合成兜底。
     * 多规格商品只生成 P-{productId}-{规格码} 变体行，绝不能用 P-{productId} 静默兜底，
     * 否则会按商品默认价/库存把变体商品下单。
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
        // 该商品已有 SKU 行却查不到 P-{id}：说明它有 P-{id}-{规格码} 变体行，P-{id} 不是可售 SKU
        Long skuRows = skuMapper.selectCount(new LambdaQueryWrapper<Sku>().eq(Sku::getProductId, productId));
        if (skuRows != null && skuRows > 0) {
            return null;
        }
        Product product = productMapper.selectById(productId);
        if (product == null) {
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

    // ---------------- 响应组装 ----------------

    private AgentCheckoutDtos.SessionView view(CheckoutSession session) {
        List<AgentCheckoutDtos.LineItemView> lineItems = readLineItems(session);
        AgentCheckoutDtos.OrderRefView order = null;
        if (COMPLETED.equals(session.getStatus()) && session.getOrderId() != null) {
            Order entity = orderMapper.selectById(session.getOrderId());
            if (entity != null) {
                // permalink 指向买家端页面（前端 /orders/{orderNo}），不是后端 ACP 地址
                order = new AgentCheckoutDtos.OrderRefView(entity.getOrderNo(), session.getId(),
                        trimTrailingSlash(acpProperties.getWebBaseUrl()) + "/orders/" + entity.getOrderNo());
            }
        }
        String base = trimTrailingSlash(acpProperties.getPublicBaseUrl())
                + "/checkout_sessions/" + session.getId();
        List<AgentCheckoutDtos.LinkView> links = List.of(
                new AgentCheckoutDtos.LinkView("self", base),
                new AgentCheckoutDtos.LinkView("complete", base + "/complete"),
                new AgentCheckoutDtos.LinkView("cancel", base + "/cancel"));
        return new AgentCheckoutDtos.SessionView(session.getId(), session.getStatus(), session.getCurrency(),
                lineItems, readTotals(session), readMessages(session), links, order);
    }

    private List<AgentCheckoutDtos.TotalView> totals(List<AgentCheckoutDtos.LineItemView> lineItems) {
        return List.of(new AgentCheckoutDtos.TotalView("subtotal", subtotal(lineItems)));
    }

    private int subtotal(List<AgentCheckoutDtos.LineItemView> lineItems) {
        int total = 0;
        for (AgentCheckoutDtos.LineItemView item : lineItems) {
            total += item.lineTotal() == null ? 0 : item.lineTotal();
        }
        return total;
    }

    private List<AgentCheckoutDtos.LineItemView> readLineItems(CheckoutSession session) {
        return readList(session.getLineItemsJson(), new TypeReference<>() {
        });
    }

    private List<AgentCheckoutDtos.TotalView> readTotals(CheckoutSession session) {
        return readList(session.getTotalsJson(), new TypeReference<>() {
        });
    }

    private List<String> readMessages(CheckoutSession session) {
        return readList(session.getMessagesJson(), new TypeReference<>() {
        });
    }

    private <T> List<T> readList(String json, TypeReference<List<T>> type) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw AcpException.internalError("会话快照解析失败");
        }
    }

    // ---------------- 编号与买家映射 ----------------

    /** 过期会话一律按不存在处理（04 文档：24h 过期 → 404 SESSION_NOT_FOUND）。 */
    private void ensureNotExpired(CheckoutSession session) {
        if (session.getExpiresAt() == null || session.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw AcpException.sessionNotFound("结算会话不存在或已过期：" + session.getId());
        }
    }

    /** 会话号 cs_yyyyMMdd_####；并发撞号由主键兜底重试。 */
    private String nextSessionId() {
        String prefix = "cs_" + LocalDate.now().format(DAY) + "_";
        String max = checkoutSessionMapper.selectMaxIdOfDay(prefix);
        int seq = 1;
        if (max != null && max.length() > prefix.length()) {
            try {
                seq = Integer.parseInt(max.substring(prefix.length())) + 1;
            } catch (NumberFormatException ignored) {
                seq = 1;
            }
        }
        return prefix + String.format("%04d", seq);
    }

    private void insertSession(CheckoutSession session) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                checkoutSessionMapper.insert(session);
                return;
            } catch (DuplicateKeyException e) {
                session.setId(nextSessionId());
            }
        }
        throw AcpException.internalError("结算会话号生成失败，请重试");
    }

    /** 订单号沿用站内 yyyyMMdd-####，前端订单页与商家端可直接识别。 */
    private String nextOrderNo() {
        String prefix = LocalDate.now().format(DAY);
        String max = orderMapper.selectMaxOrderNoOfDay(prefix);
        int seq = 1;
        if (max != null && max.length() > prefix.length() + 1) {
            try {
                seq = Integer.parseInt(max.substring(prefix.length() + 1)) + 1;
            } catch (NumberFormatException ignored) {
                seq = 1;
            }
        }
        return prefix + "-" + String.format("%04d", seq);
    }

    /**
     * 智能体买家映射为站内 buyer：优先复用站内真实账号（buyer.id / username / phone 精确匹配），
     * 这样买家在 Web 端登录后能在「我的订单」里看到 Agent 下的单；
     * 匹配不到才建影子账号 username = acp-{sha256(外部标识) 前 12 位}，同一标识复用同一账号，
     * 密码为随机串，不可用于登录。
     */
    private Long ensureBuyerId(String buyerId, String buyerName) {
        String external = buyerId == null || buyerId.isBlank() ? "guest" : buyerId.trim();
        Long stationId = "guest".equals(external) ? null : matchStationBuyer(external);
        if (stationId != null) {
            return stationId;
        }
        String username = "acp-" + sha256(external).substring(0, 12);
        Buyer existing = buyerMapper.selectOne(new LambdaQueryWrapper<Buyer>()
                .eq(Buyer::getUsername, username));
        if (existing != null) {
            return existing.getId();
        }
        Buyer buyer = new Buyer();
        buyer.setUsername(username);
        buyer.setNickname(buyerName == null || buyerName.isBlank() ? "智能体顾客" : buyerName);
        buyer.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
        buyer.setCreatedAt(LocalDateTime.now());
        buyer.setUpdatedAt(LocalDateTime.now());
        try {
            buyerMapper.insert(buyer);
            return buyer.getId();
        } catch (DuplicateKeyException e) {
            Buyer concurrent = buyerMapper.selectOne(new LambdaQueryWrapper<Buyer>()
                    .eq(Buyer::getUsername, username));
            if (concurrent == null) {
                throw AcpException.internalError("买家账号创建失败");
            }
            return concurrent.getId();
        }
    }

    /** 站内账号匹配：纯数字按 buyer.id，其余按 username / phone 精确匹配；找不到返回 null。 */
    private Long matchStationBuyer(String external) {
        if (external.matches("\\d{1,18}")) {
            Buyer byId = buyerMapper.selectById(Long.valueOf(external));
            if (byId != null) {
                return byId.getId();
            }
        }
        Buyer byUsername = buyerMapper.selectOne(new LambdaQueryWrapper<Buyer>()
                .eq(Buyer::getUsername, external)
                .last("LIMIT 1"));
        if (byUsername != null) {
            return byUsername.getId();
        }
        Buyer byPhone = buyerMapper.selectOne(new LambdaQueryWrapper<Buyer>()
                .eq(Buyer::getPhone, external)
                .last("LIMIT 1"));
        return byPhone == null ? null : byPhone.getId();
    }

    // ---------------- 下单出车 ----------------

    /**
     * 下单出车（口径 R-12）：按本次订单的 SKU 删除买家购物车行，未下单的行保留。
     * 1) Web 车：cart 表目前是 (buyer_id, product_id) 粒度，按本次下单的商品删对应行；
     * 2) ACP 车：删该买家 acp_cart（Web 同步车 buyer_id=站内 id，智能体建车 buyer_id=外部标识，两种都覆盖）
     *    下 acp_cart_item 中对应 sku_no 的行。
     * 只清 ACP 车不保险：Web cart 是同步源，下次 Web 购物车操作会把已下单行同步回 acp_cart_item。
     */
    private void clearCartAfterComplete(String externalBuyerId, Long customerId,
                                        Set<String> skuNos, Set<Long> productIds) {
        if (productIds != null && !productIds.isEmpty()) {
            cartMapper.delete(new LambdaQueryWrapper<Cart>()
                    .eq(Cart::getBuyerId, customerId)
                    .in(Cart::getProductId, productIds));
        }
        if (skuNos == null || skuNos.isEmpty()) {
            return;
        }
        Set<String> buyerKeys = new LinkedHashSet<>();
        buyerKeys.add(String.valueOf(customerId));
        if (externalBuyerId != null && !externalBuyerId.isBlank()) {
            buyerKeys.add(externalBuyerId.trim());
        }
        List<AcpCart> carts = acpCartMapper.selectList(new LambdaQueryWrapper<AcpCart>()
                .in(AcpCart::getBuyerId, buyerKeys));
        if (carts.isEmpty()) {
            return;
        }
        List<String> cartIds = new ArrayList<>(carts.size());
        for (AcpCart cart : carts) {
            cartIds.add(cart.getId());
        }
        acpCartItemMapper.delete(new LambdaQueryWrapper<AcpCartItem>()
                .in(AcpCartItem::getCartId, cartIds)
                .in(AcpCartItem::getSkuNo, skuNos));
    }

    // ---------------- 金额与文本工具 ----------------

    private int toCents(BigDecimal yuan) {
        if (yuan == null) {
            return 0;
        }
        return yuan.multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP).intValueExact();
    }

    private BigDecimal toYuan(int cents) {
        return BigDecimal.valueOf(cents).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
    }

    /** 名称带规格：product.name + spec_json 的值，如「保温杯 黑色 500ml」。 */
    private String withSpec(String base, String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return base;
        }
        try {
            Map<String, String> spec = objectMapper.readValue(specJson,
                    new TypeReference<Map<String, String>>() {
                    });
            StringBuilder name = new StringBuilder(base == null ? "" : base);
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

    private String trimTrailingSlash(String url) {
        String value = url == null ? "" : url.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw AcpException.internalError("响应序列化失败");
        }
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw AcpException.internalError("SHA-256 不可用");
        }
    }
}
