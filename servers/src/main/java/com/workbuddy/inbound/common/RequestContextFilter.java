package com.workbuddy.inbound.common;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.Context;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.common.Common.Validate;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@Component("tradeRequestContextFilter")
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class RequestContextFilter extends OncePerRequestFilter {

    private static final String INTERNAL_CALLBACK = "/api/v1/internal/";
    /** 探针与指标端点走内网采集，不带用户身份，也不占业务限频。 */
    private static final String ACTUATOR = "/actuator";
    /** Swagger UI 的资源与 OpenAPI 文档同样不带用户身份，必须放行，否则页面打不开。 */
    private static final String[] DOC_PATHS = {
            "/swagger-ui", "/v3/api-docs", "/swagger-resources", "/webjars", "/doc.html"
    };
    private static final long BODY_LIMIT = 64 * 1024;
    private static final int HEADER_LIMIT = 8 * 1024;
    private static final int URL_LIMIT = 2 * 1024;
    private static final String MIN_CLIENT_VERSION = "h5.3.0.0";

    private final HandlerExceptionResolver resolver;

    public RequestContextFilter(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri.startsWith(INTERNAL_CALLBACK) || uri.startsWith(ACTUATOR)) return true;
        for (String prefix : DOC_PATHS) {
            if (uri.startsWith(prefix)) return true;
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            validateSize(request);
            Context ctx = buildContext(request);
            RequestContext.set(ctx);
            response.setHeader("X-Trace-Id", ctx.getTraceId());
            chain.doFilter(request, response);
        } catch (BizException e) {
            RequestContext.clear();
            resolver.resolveException(request, response, null, e);
        } finally {
            RequestContext.clear();
        }
    }

    private void validateSize(HttpServletRequest request) {
        if (request.getContentLengthLong() > BODY_LIMIT) {
            throw new BizException(ErrorCode.PAYLOAD_TOO_LARGE, param("limit", "body:64KB"));
        }
        int headerBytes = 0;
        var names = request.getHeaderNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            headerBytes += name.length();
            var values = request.getHeaders(name);
            while (values.hasMoreElements()) headerBytes += values.nextElement().length();
        }
        if (headerBytes > HEADER_LIMIT) {
            throw new BizException(ErrorCode.PAYLOAD_TOO_LARGE, param("limit", "header:8KB"));
        }
        String url = request.getRequestURI();
        if (request.getQueryString() != null) url = url + "?" + request.getQueryString();
        if (url.length() > URL_LIMIT) {
            throw new BizException(ErrorCode.URI_TOO_LONG);
        }
    }

    private Context buildContext(HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer u_")) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        long userId;
        try {
            userId = Long.parseLong(auth.substring("Bearer u_".length()));
        } catch (RuntimeException e) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }

        String lang = request.getHeader("X-Display-Lang");
        String tz = request.getHeader("X-Display-Tz");
        String clientVersion = request.getHeader("X-Client-Version");
        Validate.lang(lang);
        Validate.timezone(tz);
        if (clientVersion == null || clientVersion.isBlank()) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Client-Version");
        }
        if (compareVersion(clientVersion, MIN_CLIENT_VERSION) < 0) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Client-Version");
        }

        Context ctx = new Context();
        ctx.setUserId(userId);
        ctx.setDisplayLang(lang);
        ctx.setDisplayTz(tz);
        ctx.setClientVersion(clientVersion);
        String trace = request.getHeader("X-Trace-Id");
        ctx.setTraceId(trace == null ? Common.Ids.requestId() : trace);
        String idem = request.getHeader("X-Idempotency-Key");
        ctx.setIdempotencyKey(idem == null || idem.isBlank() ? null : idem);
        return ctx;
    }

    private static Map<String, Object> param(String key, Object value) {
        Map<String, Object> m = new HashMap<>();
        m.put(key, value);
        return m;
    }

    /** 按 `h5.3.0.0` 的数字段逐位比较，避免字符串比较把 h5.10 判成低于 h5.3。 */
    static int compareVersion(String left, String right) {
        String[] a = left.replaceAll("^[^0-9]*", "").split("\\.");
        String[] b = right.replaceAll("^[^0-9]*", "").split("\\.");
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int x = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }
}
