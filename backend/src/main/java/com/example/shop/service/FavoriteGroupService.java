package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.common.TimeUtil;
import com.example.shop.dto.FavoriteGroupDtos;
import com.example.shop.entity.Favorite;
import com.example.shop.entity.FavoriteGroup;
import com.example.shop.entity.Product;
import com.example.shop.mapper.FavoriteGroupMapper;
import com.example.shop.mapper.FavoriteMapper;
import com.example.shop.mapper.ProductMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 收藏分组服务（迭代 6 · 个性化功能 1.2）。
 * 规则：分组名 1~20 字、不可用「全部」「未分组」、同买家内唯一、最多 20 个；
 * 删除分组只把组内收藏的 group_id 置空，不删收藏、不动快照价。
 */
@Service
public class FavoriteGroupService {

    /** 单个买家分组数上限（契约 2.2） */
    private static final int MAX_GROUPS = 20;
    private static final int NAME_MAX_LENGTH = 20;
    private static final Set<String> RESERVED_NAMES = Set.of("全部", "未分组");

    private final FavoriteGroupMapper groupMapper;
    private final FavoriteMapper favoriteMapper;
    private final ProductMapper productMapper;

    public FavoriteGroupService(FavoriteGroupMapper groupMapper, FavoriteMapper favoriteMapper,
                                ProductMapper productMapper) {
        this.groupMapper = groupMapper;
        this.favoriteMapper = favoriteMapper;
        this.productMapper = productMapper;
    }

    /** 分组概览：分组列表 + 总数 / 未分组数 / 降价数（跨全部收藏，不只当前页） */
    public FavoriteGroupDtos.FavoriteGroupOverview overview(Long buyerId) {
        List<Favorite> favorites = favoriteMapper.selectList(new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getBuyerId, buyerId));
        List<FavoriteGroup> groups = groupMapper.selectList(new LambdaQueryWrapper<FavoriteGroup>()
                .eq(FavoriteGroup::getBuyerId, buyerId)
                .orderByAsc(FavoriteGroup::getSortOrder)
                .orderByAsc(FavoriteGroup::getId));

        Map<Long, Long> countByGroup = favorites.stream()
                .filter(f -> f.getGroupId() != null)
                .collect(Collectors.groupingBy(Favorite::getGroupId, Collectors.counting()));
        int ungroupedCount = (int) favorites.stream().filter(f -> f.getGroupId() == null).count();
        int priceDroppedCount = countPriceDropped(favorites);

        List<FavoriteGroupDtos.FavoriteGroupItem> list = groups.stream()
                .map(g -> toItem(g, countByGroup.getOrDefault(g.getId(), 0L).intValue()))
                .toList();
        return new FavoriteGroupDtos.FavoriteGroupOverview(
                favorites.size(), ungroupedCount, priceDroppedCount, list);
    }

    @Transactional
    public FavoriteGroupDtos.FavoriteGroupItem create(Long buyerId, String rawName) {
        String name = normalizeName(rawName);
        Long count = groupMapper.selectCount(new LambdaQueryWrapper<FavoriteGroup>()
                .eq(FavoriteGroup::getBuyerId, buyerId));
        if (count != null && count >= MAX_GROUPS) {
            throw paramError("分组数量已达上限（最多 20 个）");
        }
        if (existsName(buyerId, name, null)) {
            throw paramError("分组名称已存在");
        }
        LocalDateTime now = LocalDateTime.now();
        FavoriteGroup group = new FavoriteGroup();
        group.setBuyerId(buyerId);
        group.setName(name);
        group.setSortOrder(0);
        group.setCreatedAt(now);
        group.setUpdatedAt(now);
        try {
            groupMapper.insert(group);
        } catch (DuplicateKeyException e) {
            // 并发同名插入，唯一键兜底
            throw paramError("分组名称已存在");
        }
        return toItem(group, 0);
    }

    @Transactional
    public FavoriteGroupDtos.FavoriteGroupItem rename(Long buyerId, Long groupId, String rawName) {
        FavoriteGroup group = requireOwned(buyerId, groupId);
        String name = normalizeName(rawName);
        if (existsName(buyerId, name, groupId)) {
            throw paramError("分组名称已存在");
        }
        group.setName(name);
        group.setUpdatedAt(LocalDateTime.now());
        try {
            groupMapper.updateById(group);
        } catch (DuplicateKeyException e) {
            throw paramError("分组名称已存在");
        }
        int favoriteCount = Math.toIntExact(favoriteMapper.selectCount(new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getBuyerId, buyerId)
                .eq(Favorite::getGroupId, groupId)));
        return toItem(group, favoriteCount);
    }

    /** 删除分组：组内收藏回到未分组，收藏记录与快照价保留 */
    @Transactional
    public void delete(Long buyerId, Long groupId) {
        requireOwned(buyerId, groupId);
        favoriteMapper.update(null, new LambdaUpdateWrapper<Favorite>()
                .eq(Favorite::getBuyerId, buyerId)
                .eq(Favorite::getGroupId, groupId)
                .set(Favorite::getGroupId, null));
        groupMapper.deleteById(groupId);
    }

    /** 校验分组归属：不存在或非本人统一 40401「分组不存在」 */
    public FavoriteGroup requireOwned(Long buyerId, Long groupId) {
        FavoriteGroup group = groupId == null ? null : groupMapper.selectById(groupId);
        if (group == null || !Objects.equals(group.getBuyerId(), buyerId)) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "分组不存在");
        }
        return group;
    }

    /** 当前买家的分组 id → 名称，供收藏列表透出 groupName */
    public Map<Long, String> namesOf(Long buyerId) {
        List<FavoriteGroup> groups = groupMapper.selectList(new LambdaQueryWrapper<FavoriteGroup>()
                .eq(FavoriteGroup::getBuyerId, buyerId));
        if (groups.isEmpty()) {
            return Collections.emptyMap();
        }
        return groups.stream().collect(Collectors.toMap(FavoriteGroup::getId, FavoriteGroup::getName,
                (a, b) -> a, LinkedHashMap::new));
    }

    private boolean existsName(Long buyerId, String name, Long excludeGroupId) {
        LambdaQueryWrapper<FavoriteGroup> wrapper = new LambdaQueryWrapper<FavoriteGroup>()
                .eq(FavoriteGroup::getBuyerId, buyerId)
                .eq(FavoriteGroup::getName, name);
        if (excludeGroupId != null) {
            wrapper.ne(FavoriteGroup::getId, excludeGroupId);
        }
        return groupMapper.selectCount(wrapper) > 0;
    }

    private String normalizeName(String rawName) {
        if (rawName == null) {
            throw paramError("分组名称长度需为 1~20 个字符");
        }
        String name = rawName.trim();
        if (name.isEmpty() || name.length() > NAME_MAX_LENGTH) {
            throw paramError("分组名称长度需为 1~20 个字符");
        }
        if (RESERVED_NAMES.contains(name)) {
            throw paramError("分组名称不可使用「全部」或「未分组」");
        }
        return name;
    }

    /** 统计降价收藏数：有快照且当前价低于快照，商品已删除的收藏不计入 */
    private int countPriceDropped(List<Favorite> favorites) {
        List<Favorite> candidates = favorites.stream()
                .filter(f -> f.getSnapshotPrice() != null)
                .toList();
        if (candidates.isEmpty()) {
            return 0;
        }
        List<Long> productIds = candidates.stream().map(Favorite::getProductId).distinct().toList();
        Map<Long, Product> products = productMapper.selectBatchIds(productIds).stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a));
        int count = 0;
        for (Favorite f : candidates) {
            Product p = products.get(f.getProductId());
            if (p == null || p.getPrice() == null) {
                continue;
            }
            if (p.getPrice().compareTo(f.getSnapshotPrice()) < 0) {
                count++;
            }
        }
        return count;
    }

    private FavoriteGroupDtos.FavoriteGroupItem toItem(FavoriteGroup group, int favoriteCount) {
        return new FavoriteGroupDtos.FavoriteGroupItem(
                group.getId(),
                group.getName(),
                favoriteCount,
                group.getSortOrder() == null ? 0 : group.getSortOrder(),
                TimeUtil.format(group.getCreatedAt()),
                TimeUtil.format(group.getUpdatedAt()));
    }

    private BizException paramError(String message) {
        return new BizException(ErrorCode.PARAM_ERROR.getCode(), message);
    }

    /** 收藏项降价判断：快照存在且当前价低于快照 */
    static boolean isPriceDropped(BigDecimal price, BigDecimal snapshotPrice) {
        return price != null && snapshotPrice != null && price.compareTo(snapshotPrice) < 0;
    }
}
