package com.example.shop.service;

import com.example.shop.config.AcpProperties;
import com.example.shop.dto.AgentFeedDtos;
import com.example.shop.dto.AgentFeedRow;
import com.example.shop.entity.Category;
import com.example.shop.mapper.AgentFeedMapper;
import com.example.shop.mapper.CategoryMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * ACP Feed 组装（迭代 5 · Agent.2.2）。
 *
 * 数据源按李炫苇的约定：直接读 sku 表，一个 SKU 一条输出；
 * 只出 product.status=0 且 sku.status=0 的行，金额由元转整数分。
 */
@Service
public class AgentFeedService {

    /** 富文本描述转纯文本后的长度上限（02-接口约定 §2.1）。 */
    private static final int DESCRIPTION_MAX = 800;
    private static final Pattern HTML_TAG = Pattern.compile("(?s)<[^>]*>");
    private static final Pattern BLANK = Pattern.compile("[\\s\\u00A0]+");

    private final AgentFeedMapper feedMapper;
    private final CategoryMapper categoryMapper;
    private final ObjectMapper objectMapper;
    private final AcpProperties acpProperties;

    public AgentFeedService(AgentFeedMapper feedMapper,
                            CategoryMapper categoryMapper,
                            ObjectMapper objectMapper,
                            AcpProperties acpProperties) {
        this.feedMapper = feedMapper;
        this.categoryMapper = categoryMapper;
        this.objectMapper = objectMapper;
        this.acpProperties = acpProperties;
    }

    public AgentFeedDtos.FeedResponse feed(int page, int size) {
        long total = feedMapper.countOnSale();
        long offset = (long) (page - 1) * size;
        List<AgentFeedRow> rows = offset >= total
                ? List.of()
                : feedMapper.selectPage((int) Math.min(offset, Integer.MAX_VALUE), size);
        Map<Long, String> categoryPaths = categoryPaths();
        List<AgentFeedDtos.Item> items = rows.stream()
                .map(row -> toItem(row, categoryPaths))
                .toList();
        return new AgentFeedDtos.FeedResponse(page, size, total, items);
    }

    private AgentFeedDtos.Item toItem(AgentFeedRow row, Map<Long, String> categoryPaths) {
        Map<String, String> spec = readSpec(row.getSpecJson());
        String category = row.getCategoryId() == null ? null : categoryPaths.get(row.getCategoryId());

        Map<String, String> attributes = new LinkedHashMap<>();
        if (spec != null) {
            attributes.putAll(spec);
        }
        if (category != null && !category.isBlank()) {
            attributes.put("类别", category);
        }

        return new AgentFeedDtos.Item(
                row.getSkuNo(),
                row.getSkuNo(),
                displayName(row.getProductName(), spec),
                toCents(row.getPrice()),
                row.getStock() == null ? 0 : row.getStock(),
                category,
                plainText(row.getDescription()),
                absoluteImages(row),
                attributes);
    }

    /** 有规格时把规格值拼到名称后面，智能体读名称即可区分款式。 */
    private String displayName(String productName, Map<String, String> spec) {
        String base = productName == null ? "" : productName;
        if (spec == null || spec.isEmpty()) {
            return base;
        }
        return base + " " + String.join(" ", spec.values());
    }

    /** 元 → 整数分，四舍五入，避免 0.1 这类小数误差。 */
    private long toCents(BigDecimal price) {
        if (price == null) {
            return 0L;
        }
        return price.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private String plainText(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String text = HTML_TAG.matcher(html).replaceAll(" ");
        text = text.replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&");
        text = BLANK.matcher(text).replaceAll(" ").trim();
        return text.length() <= DESCRIPTION_MAX ? text : text.substring(0, DESCRIPTION_MAX);
    }

    private List<String> absoluteImages(AgentFeedRow row) {
        List<String> raw = readImages(row.getImagesJson());
        if (raw.isEmpty() && row.getImageUrl() != null && !row.getImageUrl().isBlank()) {
            raw = List.of(row.getImageUrl());
        }
        String base = trimTrailingSlash(acpProperties.getPublicBaseUrl());
        List<String> images = new ArrayList<>(raw.size());
        for (String url : raw) {
            if (url == null || url.isBlank()) {
                continue;
            }
            if (url.startsWith("http://") || url.startsWith("https://")) {
                images.add(url);
            } else {
                images.add(base + (url.startsWith("/") ? url : "/" + url));
            }
            if (images.size() == 9) {
                break;
            }
        }
        return images;
    }

    private Map<Long, String> categoryPaths() {
        List<Category> all = categoryMapper.selectList(null);
        Map<Long, Category> byId = new HashMap<>();
        for (Category c : all) {
            byId.put(c.getId(), c);
        }
        Map<Long, String> paths = new HashMap<>();
        for (Category c : all) {
            Category parent = c.getParentId() == null ? null : byId.get(c.getParentId());
            paths.put(c.getId(), parent == null ? c.getName() : parent.getName() + "/" + c.getName());
        }
        return paths;
    }

    private Map<String, String> readSpec(String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return null;
        }
        try {
            Map<String, String> spec = objectMapper.readValue(specJson,
                    new TypeReference<Map<String, String>>() {
                    });
            return spec == null || spec.isEmpty() ? null : spec;
        } catch (Exception e) {
            return null;
        }
    }

    private List<String> readImages(String imagesJson) {
        if (imagesJson == null || imagesJson.isBlank()) {
            return List.of();
        }
        try {
            List<String> images = objectMapper.readValue(imagesJson,
                    new TypeReference<List<String>>() {
                    });
            return images == null ? List.of() : images;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
