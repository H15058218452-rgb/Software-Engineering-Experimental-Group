package com.example.shop.controller;

import com.example.shop.auth.JwtUtil;
import com.example.shop.common.ApiResponse;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.dto.FavoriteGroupDtos;
import com.example.shop.service.FavoriteGroupService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 收藏分组接口（迭代 6 · 个性化功能 1.2）：概览、新建、重命名、删除。全部要求买家登录。
 */
@RestController
@RequestMapping("/api/buyer/favorite-groups")
public class FavoriteGroupController {

    private final FavoriteGroupService favoriteGroupService;
    private final JwtUtil jwtUtil;

    public FavoriteGroupController(FavoriteGroupService favoriteGroupService, JwtUtil jwtUtil) {
        this.favoriteGroupService = favoriteGroupService;
        this.jwtUtil = jwtUtil;
    }

    /** 分组概览：总数 / 未分组数 / 降价数 + 分组列表 */
    @GetMapping
    public ApiResponse<FavoriteGroupDtos.FavoriteGroupOverview> overview(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        return ApiResponse.ok(favoriteGroupService.overview(requireBuyerId(authorization)));
    }

    /** 新建分组 */
    @PostMapping
    public ApiResponse<FavoriteGroupDtos.FavoriteGroupItem> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody FavoriteGroupDtos.GroupNameRequest req) {
        return ApiResponse.ok(favoriteGroupService.create(requireBuyerId(authorization),
                req == null ? null : req.name()));
    }

    /** 重命名分组 */
    @PutMapping("/{groupId}")
    public ApiResponse<FavoriteGroupDtos.FavoriteGroupItem> rename(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long groupId,
            @RequestBody FavoriteGroupDtos.GroupNameRequest req) {
        return ApiResponse.ok(favoriteGroupService.rename(requireBuyerId(authorization), groupId,
                req == null ? null : req.name()));
    }

    /** 删除分组：组内收藏回到未分组 */
    @DeleteMapping("/{groupId}")
    public ApiResponse<Void> delete(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long groupId) {
        favoriteGroupService.delete(requireBuyerId(authorization), groupId);
        return ApiResponse.ok();
    }

    private Long requireBuyerId(String authorization) {
        Long buyerId = null;
        if (authorization != null && authorization.startsWith("Bearer ")) {
            buyerId = jwtUtil.parse(authorization.substring(7));
        }
        if (buyerId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return buyerId;
    }
}
