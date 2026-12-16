package com.example.shop.common;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;

import java.io.IOException;

/**
 * 把 Long 写成 JSON 数字，而不是字符串。
 *
 * 站内接口为了让前端避开 JS 精度问题，全局把 Long 序列化成字符串（JacksonConfig）；
 * 但 ACP 协议要求 price / total 是数字，对外 DTO 用本序列化器逐个字段覆盖。
 */
public class PlainLongSerializer extends JsonSerializer<Long> {

    @Override
    public void serialize(Long value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
        if (value == null) {
            gen.writeNull();
        } else {
            gen.writeNumber(value);
        }
    }
}
