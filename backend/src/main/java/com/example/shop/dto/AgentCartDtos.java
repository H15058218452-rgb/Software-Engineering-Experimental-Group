package com.example.shop.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * ACP Cart DTO（迭代 5 · 阶段2 · 任务 22778 / 22779）。
 *
 * 字段名严格照 ACP 协议：
 * - 金额一律整数「分」，字段名 unit_amount / amount，禁止 *_cents；
 * - GET/PUT 的行元素为 id(=sku_no) / name / quantity / unit_amount / amount；
 * - totals 元素为 {type, amount}（注意与 Checkout 的 label 区分）。
 */
public interface AgentCartDtos {

    /** 请求行：id 是 SKU 编码，quantity >= 1 */
    record ItemInput(String id, Integer quantity) {
    }

    /** 智能体可传匿名买家标识，用于后续结算归属 */
    record BuyerInput(String id, String name) {
    }

    /** POST /carts 请求体：兼容 items / line_items 两种字段名 */
    record CreateCartRequest(
            @JsonAlias("line_items") List<ItemInput> items,
            BuyerInput buyer,
            String currency) {
    }

    /** PUT /carts/{id} 请求体：全量替换；兼容 items 别名 */
    record ReplaceCartRequest(
            @JsonAlias("items") @JsonProperty("line_items") List<ItemInput> lineItems) {
    }

    /** 购物车行（响应）：id = sku_no，amount = unit_amount × quantity */
    record LineItemView(
            String id,
            String name,
            Integer quantity,
            @JsonProperty("unit_amount") Integer unitAmount,
            Integer amount) {
    }

    /** Cart 的 totals 元素：type + amount（Checkout 用 label，不复用本对象） */
    record TotalView(String type, Integer amount) {
    }

    /** 买家信息（响应，可空） */
    record BuyerView(String id, String name) {
    }

    /** 协议 links：rel + href */
    record LinkView(String rel, String href) {
    }

    /** 购物车视图：金额单位为整数分，currency 固定 CNY */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CartView(
            String id,
            String status,
            String currency,
            @JsonProperty("line_items") List<LineItemView> lineItems,
            List<TotalView> totals,
            BuyerView buyer,
            List<LinkView> links,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("updated_at") String updatedAt,
            @JsonProperty("expires_at") String expiresAt) {
    }
}