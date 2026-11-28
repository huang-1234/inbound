package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.Context;
import com.workbuddy.inbound.common.TradeMetrics;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.repository.TradeRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IdempotencyServiceTest {
    private TradeRepository repo;
    private IdempotencyService service;

    @BeforeEach
    void setUp() {
        repo = Mockito.mock(TradeRepository.class);
        service = new IdempotencyService(repo,
                new TradeMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()), 30, 7);
        Context ctx = new Context();
        ctx.setUserId(42L);
        ctx.setIdempotencyKey("key-1");
        RequestContext.set(ctx);
    }

    @AfterEach
    void tearDown() {
        RequestContext.clear();
    }

    @Test
    void firstCallExecutesAndStoresResponse() {
        when(repo.findIdem("CREATE_ORDER", 42L, "key-1")).thenReturn(null);
        AtomicInteger calls = new AtomicInteger();

        Map<String, Object> result = service.execute("CREATE_ORDER", "hash-1", () -> {
            calls.incrementAndGet();
            return Map.of("orderId", "900000123");
        });

        assertEquals(1, calls.get());
        assertEquals("900000123", result.get("orderId"));
        verify(repo).insertIdem(eq("CREATE_ORDER"), eq(42L), eq("key-1"), eq("hash-1"), anyLong(), anyLong());
        verify(repo).finishIdem(eq("CREATE_ORDER"), eq(42L), eq("key-1"), any());
    }

    @Test
    void replayReturnsFirstResponseWithoutExecuting() {
        Map<String, Object> row = new HashMap<>();
        row.put("status", "DONE");
        row.put("request_hash", "hash-1");
        row.put("response_json", "{\"orderId\":\"900000123\"}");
        when(repo.findIdem("CREATE_ORDER", 42L, "key-1")).thenReturn(row);
        AtomicInteger calls = new AtomicInteger();

        @SuppressWarnings("unchecked")
        Map<String, Object> result = service.execute("CREATE_ORDER", "hash-1", () -> {
            calls.incrementAndGet();
            return Map.of();
        });

        assertEquals(0, calls.get());
        assertEquals("900000123", result.get("orderId"));
        verify(repo, never()).insertIdem(any(), anyLong(), any(), any(), anyLong(), anyLong());
    }

    @Test
    void sameKeyDifferentPayloadIsConflict() {
        Map<String, Object> row = new HashMap<>();
        row.put("status", "DONE");
        row.put("request_hash", "hash-1");
        when(repo.findIdem("CREATE_ORDER", 42L, "key-1")).thenReturn(row);

        BizException e = assertThrows(BizException.class,
                () -> service.execute("CREATE_ORDER", "hash-2", () -> Map.of()));

        assertEquals(ErrorCode.IDEMPOTENCY_CONFLICT, e.getErrorCode());
    }

    @Test
    void failedKeyRequiresNewKey() {
        Map<String, Object> row = new HashMap<>();
        row.put("status", "FAILED");
        row.put("request_hash", "hash-1");
        when(repo.findIdem("CREATE_ORDER", 42L, "key-1")).thenReturn(row);

        BizException e = assertThrows(BizException.class,
                () -> service.execute("CREATE_ORDER", "hash-1", () -> Map.of()));

        assertEquals(ErrorCode.IDEMPOTENCY_PROCESSING_FAILED, e.getErrorCode());
    }

    @Test
    void staleProcessingIsRejected() {
        Map<String, Object> row = new HashMap<>();
        row.put("status", "PROCESSING");
        row.put("request_hash", "hash-1");
        row.put("created_at", System.currentTimeMillis() - 60_000L);
        when(repo.findIdem("CREATE_ORDER", 42L, "key-1")).thenReturn(row);

        BizException e = assertThrows(BizException.class,
                () -> service.execute("CREATE_ORDER", "hash-1", () -> Map.of()));

        assertEquals(ErrorCode.IDEMPOTENCY_PROCESSING_FAILED, e.getErrorCode());
    }

    @Test
    void missingIdempotencyKeyIsRejected() {
        Context ctx = new Context();
        ctx.setUserId(42L);
        RequestContext.set(ctx);

        BizException e = assertThrows(BizException.class,
                () -> service.execute("CREATE_ORDER", "hash-1", () -> Map.of()));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertEquals("X-Idempotency-Key", e.getParams().get("field"));
    }

    @Test
    void failureMarksKeyFailedSoRetryNeedsNewKey() {
        when(repo.findIdem("CREATE_ORDER", 42L, "key-1")).thenReturn(null);

        assertThrows(BizException.class, () -> service.execute("CREATE_ORDER", "hash-1", () -> {
            throw new BizException(ErrorCode.PRICE_CHANGED);
        }));

        verify(repo).failIdem("CREATE_ORDER", 42L, "key-1");
    }
}
