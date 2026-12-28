package com.example.shop.controller;

import com.example.shop.auth.JwtUtil;
import com.example.shop.common.ApiResponse;
import com.example.shop.common.BizException;
import com.example.shop.common.ErrorCode;
import com.example.shop.dto.CommonDtos;
import com.example.shop.dto.StockNotifyDtos;
import com.example.shop.service.StockNotifyService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 到货提醒接口（迭代 6 · 个性化功能 2.1）：订阅、取消、列表、状态查询。全部要求买家登录。
 */
@RestController
@RequestMapping("/api/buyer/stock-notifies")
public class StockNotifyController {

    private final StockNotifyService stockNotifyService;
    private final JwtUtil jwtUtil;

    public StockNotifyController(StockNotifyService stockNotifyService, JwtUtil jwtUtil) {
        this.stockNotifyService = stockNotifyService;
        this.jwtUtil = jwtUtil;
    }

    /** 订阅到货提醒（当前规格有库存时返回 40001） */
    @PostMapping
    public ApiResponse<StockNotifyDtos.StockNotifyItem> subscribe(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody StockNotifyDtos.SubscribeRequest req) {
        return ApiResponse.ok(stockNotifyService.subscribe(requireBuyerId(authorization),
                req == null ? null : req.productId(),
                req == null ? null : req.skuNo()));
    }

    /** 查询当前规格订阅状态 */
    @GetMapping("/check")
    public ApiResponse<StockNotifyDtos.CheckResponse> check(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam Long productId,
            @RequestParam(required = false) String skuNo) {
        return ApiResponse.ok(stockNotifyService.check(requireBuyerId(authorization), productId, skuNo));
    }

    /** 我的到货提醒列表；status 不传=全部，0=待到货，1=已到货 */
    @GetMapping
    public ApiResponse<CommonDtos.PageResult<StockNotifyDtos.StockNotifyItem>> list(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(stockNotifyService.list(requireBuyerId(authorization), status, page, pageSize));
    }

    /** 取消到货提醒（可选 query skuNo） */
    @DeleteMapping("/{productId}")
    public ApiResponse<Void> cancel(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long productId,
            @RequestParam(required = false) String skuNo) {
        stockNotifyService.cancel(requireBuyerId(authorization), productId, skuNo);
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
