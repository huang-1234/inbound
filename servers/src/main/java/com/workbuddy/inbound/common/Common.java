package com.workbuddy.inbound.common;

import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

public final class Common {
    private Common() {}

    public static class ApiResponse<T> {
        private String code;
        private String requestId;
        private T data;
        private Map<String, Object> params;

        public ApiResponse() {}

        public static <T> ApiResponse<T> ok(T data) {
            ApiResponse<T> r = new ApiResponse<>();
            r.code = "OK";
            r.requestId = Ids.requestId();
            r.data = data;
            return r;
        }

        public static <T> ApiResponse<T> fail(ErrorCode error, Map<String, Object> params) {
            ApiResponse<T> r = new ApiResponse<>();
            r.code = error.getCode();
            r.requestId = Ids.requestId();
            r.params = params == null ? new HashMap<>() : params;
            return r;
        }

        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getRequestId() { return requestId; }
        public void setRequestId(String requestId) { this.requestId = requestId; }
        public T getData() { return data; }
        public void setData(T data) { this.data = data; }
        public Map<String, Object> getParams() { return params; }
        public void setParams(Map<String, Object> params) { this.params = params; }
    }

    public enum ErrorCode {
        INVALID_PARAM(HttpStatus.BAD_REQUEST, "INVALID_PARAM"),
        UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED"),
        FORBIDDEN(HttpStatus.FORBIDDEN, "FORBIDDEN"),
        QUOTE_EXPIRED(HttpStatus.BAD_REQUEST, "QUOTE_EXPIRED"),
        PRICE_CHANGED(HttpStatus.BAD_REQUEST, "PRICE_CHANGED"),
        ROOM_UNAVAILABLE(HttpStatus.BAD_REQUEST, "ROOM_UNAVAILABLE"),
        HOTEL_NOT_ELIGIBLE(HttpStatus.BAD_REQUEST, "HOTEL_NOT_ELIGIBLE"),
        GUEST_DOC_INVALID(HttpStatus.BAD_REQUEST, "GUEST_DOC_INVALID"),
        TERMS_VERSION_EXPIRED(HttpStatus.BAD_REQUEST, "TERMS_VERSION_EXPIRED"),
        TERMS_LANG_UNAVAILABLE(HttpStatus.BAD_REQUEST, "TERMS_LANG_UNAVAILABLE"),
        FX_RATE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "FX_RATE_UNAVAILABLE"),
        AMOUNT_MISMATCH(HttpStatus.CONFLICT, "AMOUNT_MISMATCH"),
        IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT"),
        IDEMPOTENCY_PROCESSING(HttpStatus.CONFLICT, "IDEMPOTENCY_PROCESSING"),
        IDEMPOTENCY_PROCESSING_FAILED(HttpStatus.CONFLICT, "IDEMPOTENCY_PROCESSING_FAILED"),
        PAYMENT_FAILED(HttpStatus.BAD_REQUEST, "PAYMENT_FAILED"),
        ORDER_STATUS_CONFLICT(HttpStatus.CONFLICT, "ORDER_STATUS_CONFLICT"),
        ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND"),
        // CANCEL_DEADLINE_PASSED 已收敛移除：免费取消截止已过由试算 isFreeCancel=false 表达（契约 v1.3 §8.2）。
        PENALTY_CHANGED(HttpStatus.CONFLICT, "PENALTY_CHANGED"),
        REFUND_IN_PROGRESS(HttpStatus.CONFLICT, "REFUND_IN_PROGRESS"),
        DOWNSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "DOWNSTREAM_UNAVAILABLE"),
        RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED"),
        PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE"),
        URI_TOO_LONG(HttpStatus.URI_TOO_LONG, "URI_TOO_LONG"),
        REQUEST_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "REQUEST_TIMEOUT"),
        RISK_REJECTED(HttpStatus.BAD_REQUEST, "RISK_REJECTED"),
        INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");

        private final HttpStatus status;
        private final String code;

        ErrorCode(HttpStatus status, String code) { this.status = status; this.code = code; }
        public HttpStatus getStatus() { return status; }
        public String getCode() { return code; }
    }

    public static class BizException extends RuntimeException {
        private final ErrorCode errorCode;
        private final Map<String, Object> params;

        public BizException(ErrorCode errorCode) { this(errorCode, new HashMap<>()); }
        public BizException(ErrorCode errorCode, Map<String, Object> params) {
            super(errorCode.getCode());
            this.errorCode = errorCode;
            this.params = params == null ? new HashMap<>() : params;
        }

        public static BizException of(ErrorCode code, String key, Object value) {
            Map<String, Object> p = new HashMap<>();
            p.put(key, value);
            return new BizException(code, p);
        }

        public ErrorCode getErrorCode() { return errorCode; }
        public Map<String, Object> getParams() { return params; }
    }

    public static final class Money {
        private Money() {}

        public static long exchange(long minor, BigDecimal rate) {
            if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BizException(ErrorCode.FX_RATE_UNAVAILABLE);
            }
            return BigDecimal.valueOf(minor).divide(rate, 0, RoundingMode.HALF_UP).longValueExact();
        }

        public static long subtractNonNegative(long a, long b) {
            return Math.max(0L, a - b);
        }

        /**
         * 方案 §7.3：退款额 = 支付币种实付额 − 折算到支付币种的罚金（HALF_UP）。
         * 不能用「CNY 退款额再折算」，两者舍入顺序不同会产生尾差。
         */
        public static long refundInPayCurrency(long paidMinor, long penaltyCnyMinor, BigDecimal rate) {
            return subtractNonNegative(paidMinor, exchange(penaltyCnyMinor, rate));
        }
    }

    public static final class Ids {
        private Ids() {}
        private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
                .withZone(ZoneId.of("Asia/Shanghai"));

        public static String uuid(String prefix) { return prefix + "_" + UUID.randomUUID().toString().replace("-", ""); }
        public static String requestId() { return "req_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20); }
        public static String orderNo(long seq) { return "INB" + TS.format(Instant.now()) + String.format("%06d", seq % 1000000); }
        public static String refundNo(long seq) { return "RF" + TS.format(Instant.now()) + String.format("%06d", seq % 1000000); }
    }

    public static final class RequestContext {
        private static final ThreadLocal<Context> LOCAL = new ThreadLocal<>();
        private RequestContext() {}

        public static void set(Context c) { LOCAL.set(c); }
        public static Context get() {
            Context c = LOCAL.get();
            if (c == null) throw new BizException(ErrorCode.UNAUTHORIZED);
            return c;
        }
        public static void clear() { LOCAL.remove(); }
    }

    public static class Context {
        private long userId;
        private String displayLang;
        private String displayTz;
        private String clientVersion;
        private String traceId;
        private String idempotencyKey;

        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getDisplayLang() { return displayLang; }
        public void setDisplayLang(String displayLang) { this.displayLang = displayLang; }
        public String getDisplayTz() { return displayTz; }
        public void setDisplayTz(String displayTz) { this.displayTz = displayTz; }
        public String getClientVersion() { return clientVersion; }
        public void setClientVersion(String clientVersion) { this.clientVersion = clientVersion; }
        public String getTraceId() { return traceId; }
        public void setTraceId(String traceId) { this.traceId = traceId; }
        public String getIdempotencyKey() { return idempotencyKey; }
        public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    }

    public static final class Validate {
        private static final Pattern LANG = Pattern.compile("^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$");
        private Validate() {}

        public static void lang(String value) {
            if (value == null || !LANG.matcher(value).matches()) {
                throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Display-Lang");
            }
        }

        public static void timezone(String value) {
            if (value == null) throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Display-Tz");
            try { ZoneId.of(value); }
            catch (RuntimeException e) { throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Display-Tz"); }
        }

        public static void notBlank(String value, String field) {
            if (value == null || value.trim().isEmpty()) throw BizException.of(ErrorCode.INVALID_PARAM, "field", field);
        }

        public static void positive(long value, String field) {
            if (value <= 0) throw BizException.of(ErrorCode.INVALID_PARAM, "field", field);
        }
    }
}
