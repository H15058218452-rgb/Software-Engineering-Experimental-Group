package com.example.shop.dto;

import com.example.shop.common.PlainLongSerializer;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.util.List;
import java.util.Map;

/**
 * ACP Feed 出参（迭代 5 · Agent.2.2）：字段与 02-接口约定 §2.1 一一对应。
 * 一个 SKU 一条记录；price 为整数分。
 *
 * price / total 必须序列化成数字（站内全局把 Long 写成字符串，这里逐字段覆盖）。
 */
public final class AgentFeedDtos {

    private AgentFeedDtos() {
    }

    public record FeedResponse(
            int page,
            int size,
            @JsonSerialize(using = PlainLongSerializer.class) long total,
            List<Item> items) {

        @JsonProperty("products")
        public List<Item> products() {
            return items;
        }
    }

    public record Item(
            String id,
            String sku,
            String name,
            @JsonSerialize(using = PlainLongSerializer.class) long price,
            int stock,
            String category,
            String description,
            List<String> images,
            Map<String, String> attributes) {

        @JsonProperty("merchant_sku")
        public String merchantSku() {
            return sku;
        }
    }
}