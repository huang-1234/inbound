package com.workbuddy.inbound.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.common.TradeMetrics;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.function.Supplier;

@Service
public class IdempotencyService {
    private final TradeRepository repo;
    private final TradeMetrics metrics;
    private final ObjectMapper mapper = new ObjectMapper();
    private final long processingTimeoutMs;
    private final long ttlMs;

    public IdempotencyService(TradeRepository repo, TradeMetrics metrics,
                              @Value("${app.idempotency-processing-timeout-seconds:30}") long timeoutSeconds,
                              @Value("${app.idempotency-ttl-days:7}") long ttlDays) {
        this.repo = repo;
        this.metrics = metrics;
        this.processingTimeoutMs = timeoutSeconds * 1000L;
        this.ttlMs = ttlDays * 24 * 3600_000L;
    }

    public static String hash(Object request) {
        try {
            String raw = mapper().writeValueAsString(request);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
    }

    private static ObjectMapper mapper() { return new ObjectMapper(); }

    @SuppressWarnings("unchecked")
    public <T> T execute(String scope, String requestHash, Supplier<T> action) {
        String key = RequestContext.get().getIdempotencyKey();
        if (key == null || key.isBlank()) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "X-Idempotency-Key");
        }
        Map<String, Object> existing = repo.findIdem(scope, RequestContext.get().getUserId(), key);
        if (existing != null) {
            String status = String.valueOf(existing.get("status"));
            String savedHash = String.valueOf(existing.get("request_hash"));
            if (!requestHash.equals(savedHash)) {
                metrics.idempotency("conflict");
                throw new BizException(ErrorCode.IDEMPOTENCY_CONFLICT);
            }
            if ("DONE".equals(status)) {
                metrics.idempotency("done");
                try {
                    Object body = existing.get("response_json") == null ? null
                            : mapper.readValue(String.valueOf(existing.get("response_json")), Object.class);
                    return (T) body;
                } catch (Exception e) {
                    throw new BizException(ErrorCode.INTERNAL_ERROR);
                }
            }
            if ("FAILED".equals(status)) {
                metrics.idempotency("failed");
                throw new BizException(ErrorCode.IDEMPOTENCY_PROCESSING_FAILED);
            }
            long created = ((Number) existing.get("created_at")).longValue();
            if (System.currentTimeMillis() - created > processingTimeoutMs) {
                metrics.idempotency("failed");
                throw new BizException(ErrorCode.IDEMPOTENCY_PROCESSING_FAILED);
            }
            metrics.idempotency("processing");
            throw new BizException(ErrorCode.IDEMPOTENCY_PROCESSING);
        }

        long now = System.currentTimeMillis();
        try {
            repo.insertIdem(scope, RequestContext.get().getUserId(), key, requestHash, now, now + ttlMs);
        } catch (DuplicateKeyException e) {
            // 并发插入失败即当作命中处理，不重复计 new
            return execute(scope, requestHash, action);
        }
        metrics.idempotency("new");

        try {
            T result = action.get();
            repo.finishIdem(scope, RequestContext.get().getUserId(), key, mapper.writeValueAsString(result));
            return result;
        } catch (BizException e) {
            repo.failIdem(scope, RequestContext.get().getUserId(), key);
            throw e;
        } catch (RuntimeException e) {
            repo.failIdem(scope, RequestContext.get().getUserId(), key);
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        } catch (Exception e) {
            repo.failIdem(scope, RequestContext.get().getUserId(), key);
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
    }
}
