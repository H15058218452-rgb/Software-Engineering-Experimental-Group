package com.example.shop.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * ACP Checkout DTO（迭代 5 · A3-1 ~ A3-5）。
 *
 * 字段名严格照协议：
 * - 金额一律整数「分」，明细字段 unit_price / line_total；
 * - totals 元素为 {label, amount}，与 Cart 的 {type, amount} 刻意分开，不共用对象；
 * - messages / links / totals 三个数组在检索响应中恒存在，无内容给 []。
 */
public interface AgentCheckoutDtos {

    /** 智能体传入的匿名买家标识，用于订单归属 */
    record BuyerInput(String id, String name) {
    }

    /** 结算行：id 是 SKU 编码，quantity >= 1 */
    record ItemInput(String id, Integer quantity) {
    }

    /** POST /checkout_sessions 请求体 */
    record CreateSessionRequest(
            BuyerInput buyer,
            @JsonAlias("items") @JsonProperty("line_items") List<ItemInput> lineItems,
            String currency) {
    }

    /** POST /checkout_sessions/{id} 请求体：全量替换明细 */
    record UpdateSessionRequest(
            @JsonAlias("items") @JsonProperty("line_items") List<ItemInput> lineItems) {
    }

    /** POST /checkout_sessions/{id}/complete 请求体（课程不碰真钱，无 payment_data） */
    record CompleteRequest(BuyerInput buyer) {
    }

    /** 结算行（响应/快照）：unit_price = 单价分，line_total = 单价 × 数量 */
    record LineItemView(
            String id,
            String name,
            Integer quantity,
            @JsonProperty("unit_price") Integer unitPrice,
            @JsonProperty("line_total") Integer lineTotal) {
    }

    /** Checkout 的 totals 元素：label + amount（注意与 Cart 的 type 区分） */
    record TotalView(String label, Integer amount) {
    }

    /** 协议 links：rel + href */
    record LinkView(String rel, String href) {
    }

    /** 下单成功后返回的订单引用，id 即站内订单号 */
    record OrderRefView(
            String id,
            @JsonProperty("checkout_session_id") String checkoutSessionId,
            @JsonProperty("permalink_url") String permalinkUrl) {
    }

    /** 会话视图：order 仅 completed 时出现，其余情况不出该字段 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SessionView(
            String id,
            String status,
            String currency,
            @JsonProperty("line_items") List<LineItemView> lineItems,
            List<TotalView> totals,
            List<String> messages,
            List<LinkView> links,
            OrderRefView order) {
    }
}
