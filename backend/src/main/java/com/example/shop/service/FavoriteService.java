package com.example.shop.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.common.TimeUtil;
import com.example.shop.dto.CommonDtos;
import com.example.shop.dto.FavoriteDtos;
import com.example.shop.entity.Favorite;
import com.example.shop.entity.Product;
import com.example.shop.enums.ProductStatus;
import com.example.shop.mapper.FavoriteMapper;
import com.example.shop.mapper.ProductMapper;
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
 * 收藏夹服务（需求 B2-2）：添加收藏、取消收藏、收藏列表。
 * 同一买家对同一商品只保留一条记录，重复添加视为幂等成功。
 * 迭代 6 增加：分组归属、价格快照与降价透出（个性化 1.2 / 1.3）。
 */
@Service
public class FavoriteService {

    private final FavoriteMapper favoriteMapper;
    private final ProductMapper productMapper;
    private final FavoriteGroupService favoriteGroupService;

    public FavoriteService(FavoriteMapper favoriteMapper, ProductMapper productMapper,
                           FavoriteGroupService favoriteGroupService) {
        this.favoriteMapper = favoriteMapper;
        this.productMapper = productMapper;
        this.favoriteGroupService = favoriteGroupService;
    }

    @Transactional
    public FavoriteDtos.FavoriteItem add(Long buyerId, Long productId, Long groupId) {
        Product p = productMapper.selectById(productId);
        if (p == null) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "商品不存在");
        }
        // 非空分组须为本人分组，否则 40401「分组不存在」
        String groupName = groupId == null ? null : favoriteGroupService.requireOwned(buyerId, groupId).getName();
        Favorite exist = favoriteMapper.selectOne(new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getBuyerId, buyerId)
                .eq(Favorite::getProductId, productId));
        if (exist != null) {
            // 幂等：不修改已有分组、快照价与收藏时间
            String existGroupName = exist.getGroupId() == null
                    ? null : favoriteGroupService.requireOwned(buyerId, exist.getGroupId()).getName();
            return toItem(exist, p, existGroupName);
        }
        Favorite f = new Favorite();
        f.setBuyerId(buyerId);
        f.setProductId(productId);
        f.setGroupId(groupId);
        f.setSnapshotPrice(p.getPrice());
        f.setCreatedAt(LocalDateTime.now());
        favoriteMapper.insert(f);
        return toItem(f, p, groupName);
    }

    /** 添加收藏（不带分组），兼容既有调用方 */
    @Transactional
    public FavoriteDtos.FavoriteItem add(Long buyerId, Long productId) {
        return add(buyerId, productId, null);
    }

    @Transactional
    public void remove(Long buyerId, Long productId) {
        int rows = favoriteMapper.delete(new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getBuyerId, buyerId)
                .eq(Favorite::getProductId, productId));
        if (rows == 0) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "未收藏该商品");
        }
    }

    /** 移动收藏到分组：groupId 为 null 表示移到未分组，只改组归属，不动快照与收藏时间 */
    @Transactional
    public FavoriteDtos.FavoriteItem moveGroup(Long buyerId, Long productId, Long groupId) {
        Favorite f = favoriteMapper.selectOne(new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getBuyerId, buyerId)
                .eq(Favorite::getProductId, productId));
        if (f == null) {
            throw new BizException(ErrorCode.NOT_FOUND.getCode(), "未收藏该商品");
        }
        String groupName = groupId == null ? null : favoriteGroupService.requireOwned(buyerId, groupId).getName();
        // group_id 置 null 时 updateById 会跳过 null 字段，这里显式 set
        favoriteMapper.update(null, new LambdaUpdateWrapper<Favorite>()
                .eq(Favorite::getId, f.getId())
                .set(Favorite::getGroupId, groupId));
        f.setGroupId(groupId);
        return toItem(f, productMapper.selectById(productId), groupName);
    }

    /**
     * 收藏列表：不传 groupId = 全部；0 = 未分组；>0 = 指定分组（非本人 / 不存在 → 40401）。
     */
    public CommonDtos.PageResult<FavoriteDtos.FavoriteItem> list(Long buyerId, int page, int pageSize, Long groupId) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        LambdaQueryWrapper<Favorite> wrapper = new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getBuyerId, buyerId);
        if (groupId != null) {
            if (groupId == 0L) {
                wrapper.isNull(Favorite::getGroupId);
            } else {
                favoriteGroupService.requireOwned(buyerId, groupId);
                wrapper.eq(Favorite::getGroupId, groupId);
            }
        }
        wrapper.orderByDesc(Favorite::getCreatedAt).orderByDesc(Favorite::getId);
        Page<Favorite> result = favoriteMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        Map<Long, Product> products = loadProducts(result.getRecords());
        Map<Long, String> groupNames = favoriteGroupService.namesOf(buyerId);
        List<FavoriteDtos.FavoriteItem> items = result.getRecords().stream()
                .map(f -> toItem(f, products.get(f.getProductId()),
                        f.getGroupId() == null ? null : groupNames.get(f.getGroupId())))
                .toList();
        return new CommonDtos.PageResult<>(safePage, safeSize, result.getTotal(), items);
    }

    private Map<Long, Product> loadProducts(List<Favorite> records) {
        List<Long> ids = records.stream()
                .map(Favorite::getProductId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return productMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a));
    }

    private FavoriteDtos.FavoriteItem toItem(Favorite f, Product p, String groupName) {
        Integer status = p == null ? null : p.getStatus();
        boolean available = status != null && status == ProductStatus.ON_SALE.getCode()
                && p.getStock() != null && p.getStock() > 0;
        BigDecimal price = p == null ? null : p.getPrice();
        BigDecimal snapshotPrice = f.getSnapshotPrice();
        boolean dropped = price != null && snapshotPrice != null && price.compareTo(snapshotPrice) < 0;
        return new FavoriteDtos.FavoriteItem(
                f.getId(),
                f.getProductId(),
                p == null ? null : p.getName(),
                p == null ? null : p.getImageUrl(),
                price,
                status,
                ProductStatus.textOf(status),
                available,
                TimeUtil.format(f.getCreatedAt()),
                f.getGroupId(),
                groupName,
                snapshotPrice,
                dropped,
                dropped ? snapshotPrice.subtract(price) : null);
    }
}
