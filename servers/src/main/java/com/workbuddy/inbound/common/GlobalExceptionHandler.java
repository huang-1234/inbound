package com.workbuddy.inbound.common;

import com.workbuddy.inbound.common.Common.ApiResponse;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final TradeMetrics metrics;

    public GlobalExceptionHandler(TradeMetrics metrics) { this.metrics = metrics; }

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBiz(BizException e) {
        metrics.apiError(e.getErrorCode().getCode());
        return ResponseEntity.status(e.getErrorCode().getStatus())
                .body(ApiResponse.fail(e.getErrorCode(), e.getParams()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException e) {
        String field = e.getBindingResult().getFieldErrors().isEmpty()
                ? "body" : e.getBindingResult().getFieldErrors().get(0).getField();
        metrics.apiError(ErrorCode.INVALID_PARAM.getCode());
        return ResponseEntity.badRequest().body(ApiResponse.fail(ErrorCode.INVALID_PARAM, param("field", field)));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiResponse<Void>> handleHeader(MissingRequestHeaderException e) {
        metrics.apiError(ErrorCode.INVALID_PARAM.getCode());
        return ResponseEntity.badRequest().body(ApiResponse.fail(ErrorCode.INVALID_PARAM, param("field", e.getHeaderName())));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadable(HttpMessageNotReadableException e) {
        metrics.apiError(ErrorCode.INVALID_PARAM.getCode());
        return ResponseEntity.badRequest().body(ApiResponse.fail(ErrorCode.INVALID_PARAM, param("field", "body")));
    }

    /** query/path 参数缺失也必须是 400 + params.field，不能落成 500（契约 §2.6）。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        metrics.apiError(ErrorCode.INVALID_PARAM.getCode());
        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(ErrorCode.INVALID_PARAM, param("field", e.getParameterName())));
    }

    /** 路径参数类型不匹配（如 refundId=abc）同样是参数错误，不是内部错误。注意 orderId 已改字符串接收，不在此列。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        metrics.apiError(ErrorCode.INVALID_PARAM.getCode());
        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(ErrorCode.INVALID_PARAM, param("field", e.getName())));
    }

    /**
     * 路径没有对应端点（拼错 / 接口未注册 / 服务版本落后）是 404，不是 500。
     *
     * <p>Spring Boot 3.2 起，未匹配的请求会落到静态资源处理链并抛 {@code NoResourceFoundException}；
     * 若被最后的 {@code Exception} 兜底捕获，就会把「接口不存在」伪装成「服务异常 500」，
     * 排障时极易误判成后端挂了。这里单独接住，用 warn 记录路径但不打堆栈。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException e) {
        log.warn("route not found: {} {}", e.getHttpMethod(), e.getResourcePath());
        metrics.apiError(ErrorCode.ROUTE_NOT_FOUND.getCode());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.fail(ErrorCode.ROUTE_NOT_FOUND, new HashMap<>()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnknown(Exception e) {
        log.error("unhandled exception", e);
        metrics.apiError(ErrorCode.INTERNAL_ERROR.getCode());
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.getStatus())
                .body(ApiResponse.fail(ErrorCode.INTERNAL_ERROR, new HashMap<>()));
    }

    private static Map<String, Object> param(String key, Object value) {
        Map<String, Object> m = new HashMap<>();
        m.put(key, value);
        return m;
    }
}
