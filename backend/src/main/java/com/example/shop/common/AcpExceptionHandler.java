package com.example.shop.common;

import com.example.shop.controller.AgentCartController;
import com.example.shop.controller.AgentCheckoutController;
import com.example.shop.controller.AgentFeedController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * ACP 接口专用异常处理（迭代 5）：
 * 只作用于 AgentCartController，返回协议要求的 HTTP 状态码与 {type, code, message, param}。
 * 必须高于 GlobalExceptionHandler，否则会被站内 {code, message, data} 结构覆盖。
 */
@RestControllerAdvice(assignableTypes = {AgentCartController.class, AgentFeedController.class,
        AgentCheckoutController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AcpExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AcpExceptionHandler.class);

    @ExceptionHandler(AcpException.class)
    public ResponseEntity<AcpException.ErrorBody> handleAcp(AcpException e) {
        return ResponseEntity.status(e.getStatus())
                .body(new AcpException.ErrorBody(e.getType(), e.getCode(), e.getMessage(), e.getParam()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<AcpException.ErrorBody> handleBadRequest(Exception e) {
        return ResponseEntity.badRequest()
                .body(new AcpException.ErrorBody("invalid_request", "INVALID_PARAMS",
                        "请求体不是合法的 JSON 或字段类型错误", "$.body"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<AcpException.ErrorBody> handleOther(Exception e) {
        log.error("ACP 接口异常", e);
        return ResponseEntity.status(500)
                .body(new AcpException.ErrorBody("processing_error", "INTERNAL_ERROR",
                        "服务器内部错误", null));
    }
}
