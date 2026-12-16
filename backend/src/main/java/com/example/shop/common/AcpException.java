package com.example.shop.common;

import org.springframework.http.HttpStatus;

/**
 * ACP 协议错误（迭代 5）：携带 HTTP 状态码与对外错误对象 {type, code, message, param}。
 * 与站内 BizException 分开，避免被 GlobalExceptionHandler 包成 {code, message, data}。
 */
public class AcpException extends RuntimeException {

    private final HttpStatus status;
    private final String type;
    private final String code;
    private final String param;

    public AcpException(HttpStatus status, String type, String code, String message, String param) {
        super(message);
        this.status = status;
        this.type = type;
        this.code = code;
        this.param = param;
    }

    public static AcpException unauthorized(String message) {
        return new AcpException(HttpStatus.UNAUTHORIZED, "invalid_request", "UNAUTHORIZED",
                message, "$.header.Authorization");
    }

    public static AcpException invalidParams(String message, String param) {
        return new AcpException(HttpStatus.BAD_REQUEST, "invalid_request", "INVALID_PARAMS",
                message, param);
    }

    /** 同 Idempotency-Key 但请求体不同 / 首个请求仍在处理中（协议 G-04） */
    public static AcpException idempotencyConflict(String message) {
        return new AcpException(HttpStatus.CONFLICT, "invalid_request", "INVALID_PARAMS",
                message, "$.header.Idempotency-Key");
    }

    public static AcpException productNotFound(String message, String param) {
        return new AcpException(HttpStatus.NOT_FOUND, "invalid_request", "PRODUCT_NOT_FOUND",
                message, param);
    }

    public static AcpException cartNotFound(String message) {
        return new AcpException(HttpStatus.NOT_FOUND, "invalid_request", "CART_NOT_FOUND",
                message, null);
    }

    /** 结算会话不存在（ACP Checkout A3-3） */
    public static AcpException sessionNotFound(String message) {
        return new AcpException(HttpStatus.NOT_FOUND, "invalid_request", "SESSION_NOT_FOUND",
                message, null);
    }

    /** 库存不足（A3-5）：param 指向具体行数量字段，如 $.line_items[0].quantity */
    public static AcpException stockNotEnough(String message, String param) {
        return new AcpException(HttpStatus.CONFLICT, "invalid_request", "STOCK_NOT_ENOUGH",
                message, param);
    }

    public static AcpException internalError(String message) {
        return new AcpException(HttpStatus.INTERNAL_SERVER_ERROR, "processing_error", "INTERNAL_ERROR",
                message, null);
    }

    public HttpStatus getStatus() { return status; }
    public String getType() { return type; }
    public String getCode() { return code; }
    public String getParam() { return param; }

    /** 对外错误对象，禁止额外字段。 */
    public record ErrorBody(String type, String code, String message, String param) {
    }
}
