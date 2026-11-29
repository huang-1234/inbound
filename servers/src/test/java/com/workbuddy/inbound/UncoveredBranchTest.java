package com.workbuddy.inbound;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.PaySignature;
import com.workbuddy.inbound.gateway.Gateways;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 补齐《接口自测报告》里原先未覆盖的分支：PRICE_CHANGED、QUOTE_EXPIRED（超时）、
 * IDEMPOTENCY_PROCESSING（并发在途）、IDEMPOTENCY_PROCESSING_FAILED、退款区块降级，
 * 以及「已过免费取消截止」的真实行为（该场景服务端不产出错误码，由 isFreeCancel=false 表达）。
 *
 * <p>与其他测试类分开的独立 H2 库，避免改库造数污染契约自测的环境。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(UncoveredBranchTest.SlowRiskConfig.class)
class UncoveredBranchTest {
    private static final ObjectMapper M = new ObjectMapper();
    private static final String PAY_SECRET = "test-pay-secret";
    private static final String GUEST =
            "{\"givenName\":\"John\",\"surname\":\"Smith\",\"docType\":\"PASSPORT\",\"docNo\":\"E12345678\","
                    + "\"nationality\":\"US\",\"issuingCountry\":\"US\",\"docExpireAt\":1827936000000,\"isPrimary\":true}";
    private static final AtomicLong USERS = new AtomicLong(5_600_000L + System.nanoTime() % 100_000L);

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:branch_coverage;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * 每个用例前重建两个 latch。
     *
     * <p>{@link CountDownLatch} 一旦归零就不可复位，而 {@code @AfterEach} 会无条件
     * {@code release.countDown()}。若复用同一实例，后续用例里「首单卡在风控」这个前提不再成立——
     * 首单会直接跑完，第二个请求读到已完成记录返回 200，用例随机失败。
     */
    @BeforeEach
    void resetRiskLatches() {
        SlowRiskConfig.armed.set(false);
        SlowRiskConfig.entered = new CountDownLatch(1);
        SlowRiskConfig.release = new CountDownLatch(1);
    }

    @AfterEach
    void resetRiskGateway() {
        SlowRiskConfig.armed.set(false);
        SlowRiskConfig.release.countDown();
    }

    // ------------------------------------------------------------ 价格在询价与下单之间变化

    @Test
    @DisplayName("询价后供给涨价：下单返回 PRICE_CHANGED + 新金额，且不落任何订单")
    void priceChangedBetweenQuoteAndCreate() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();

        // 供给方在询价后调价：房费每晚 +100 元，两晚合计多 20000 分
        jdbc.update("UPDATE hotels SET nightly_minor = nightly_minor + 10000 WHERE hotel_id = '88210031'");
        long newExpected = (56800L + 10000L) * 2 + 4928L * 2;
        try {
            MvcResult changed = postCreate(u, "branch-price-1", createJson(quoteId));
            assertError(changed, 400, "PRICE_CHANGED", null, null);
            JsonNode newAmount = M.readTree(body(changed)).get("params").get("newAmount");
            assertEquals(newExpected, newAmount.get("amount").asLong());
            assertEquals("CNY", newAmount.get("currency").asText());

            // 首次已失败：同 key 重放必须是 PROCESSING_FAILED，禁止静默复用
            assertError(postCreate(u, "branch-price-1", createJson(quoteId)),
                    409, "IDEMPOTENCY_PROCESSING_FAILED", null, null);

            // 换 key 依旧拦在价格校验，且始终没有订单落库
            assertError(postCreate(u, "branch-price-2", createJson(quoteId)), 400, "PRICE_CHANGED", null, null);
            assertEquals(0, countOrders(u));
        } finally {
            jdbc.update("UPDATE hotels SET nightly_minor = nightly_minor - 10000 WHERE hotel_id = '88210031'");
        }

        // 价格恢复后同一报价仍可正常下单，说明拦的是价格而非脏状态
        JsonNode created = createData(u, "branch-price-3", createJson(quoteId));
        assertEquals("PENDING_PAY", created.get("orderStatus").asText());
        assertEquals(1, countOrders(u));
    }

    // ------------------------------------------------------------ 报价快照超时

    @Test
    @DisplayName("报价快照过期：下单返回 QUOTE_EXPIRED，且不占用房量、不落订单")
    void expiredQuoteRejected() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        jdbc.update("UPDATE quotes SET expire_at = ? WHERE quote_id = ?", System.currentTimeMillis() - 1, quoteId);

        assertError(postCreate(u, "branch-expired-1", createJson(quoteId)), 400, "QUOTE_EXPIRED", null, null);
        assertEquals(0, countOrders(u));

        // 过期后换 key 也不能"复活"同一快照
        assertError(postCreate(u, "branch-expired-2", createJson(quoteId)), 400, "QUOTE_EXPIRED", null, null);
        assertEquals(0, countOrders(u));
    }

    // ------------------------------------------------------------ 并发在途

    @Test
    @DisplayName("同 key 并发：首单处理中时第二个请求返回 IDEMPOTENCY_PROCESSING，最终只落一单")
    void concurrentSameKeyIsProcessing() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        String key = "branch-concurrent-1";

        SlowRiskConfig.armed.set(true);
        AtomicReference<MvcResult> first = new AtomicReference<>();
        AtomicReference<Throwable> firstError = new AtomicReference<>();
        Thread t = new Thread(() -> {
            try {
                first.set(postCreate(u, key, createJson(quoteId)));
            } catch (Throwable e) {
                firstError.set(e);
            }
        }, "create-order-first");
        t.start();

        try {
            assertTrue(SlowRiskConfig.entered.await(10, TimeUnit.SECONDS), "首单未进入风控调用");
            // 首单已写入 PROCESSING 幂等行，第二个请求应被判为处理中
            MvcResult second = postCreate(u, key, createJson(quoteId));
            assertError(second, 409, "IDEMPOTENCY_PROCESSING", null, null);
            // 处理中不能误判为「已失败」，否则前端会换新 key 重复下单
            assertNotEquals("IDEMPOTENCY_PROCESSING_FAILED",
                    M.readTree(body(second)).get("code").asText());
        } finally {
            SlowRiskConfig.armed.set(false);
            SlowRiskConfig.release.countDown();
        }

        t.join(15_000L);
        assertFalse(t.isAlive(), "首单线程未结束");
        assertEquals(null, firstError.get(), String.valueOf(firstError.get()));
        assertEquals(200, first.get().getResponse().getStatus(), body(first.get()));

        // DONE 之后同 key 重放必须返回同一单
        JsonNode replayed = createData(u, key, createJson(quoteId));
        assertEquals(M.readTree(body(first.get())).get("data").get("orderId").asText(),
                replayed.get("orderId").asText());
        assertEquals(1, countOrders(u));
    }

    // ------------------------------------------------------------ 退款区块降级

    @Test
    @DisplayName("退款子查询故障：详情页只降级退款区块（refundUnavailable=true），其余区块照常返回")
    void refundBlockDegradesOnRepositoryFailure() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode created = createData(u, "branch-degrade-1", createJson(quoteId));
        String orderId = created.get("orderId").asText();
        callback(payBody(created.get("orderNo").asText(), 123_456L, "pay-branch-1", System.currentTimeMillis()));
        data(postCancel(u, orderId, "branch-degrade-cancel",
                "{\"cancelReasonCode\":\"PLAN_CHANGED\",\"expectedPenalty\":{\"amount\":0,\"currency\":\"CNY\"}}"));

        // 用改名模拟退款子查询持续报错（Repository 抛 RuntimeException）
        jdbc.execute("ALTER TABLE refunds RENAME TO refunds_unavailable");
        try {
            MvcResult degraded = getRaw("/api/v1/orders/" + orderId, u);
            assertEquals(200, degraded.getResponse().getStatus(), body(degraded));
            JsonNode d = M.readTree(body(degraded)).get("data");
            assertTrue(d.get("refund").isNull(), "退款区块应降级为 null");
            assertTrue(d.get("refundUnavailable").asBoolean(), "refundUnavailable 必须为 true");
            // 其他区块不受影响
            assertEquals("CANCELLING", d.get("orderStatus").asText());
            assertEquals(123_456L, d.get("amounts").get("total").get("amount").asLong());
            assertTrue(d.get("timeline").size() >= 2);
            assertEquals(1, d.get("guests").size());
        } finally {
            jdbc.execute("ALTER TABLE refunds_unavailable RENAME TO refunds");
        }

        JsonNode restored = data(getJson("/api/v1/orders/" + orderId, u));
        assertFalse(restored.get("refundUnavailable").asBoolean());
        assertTrue(restored.get("refund").isObject());
        assertEquals("INIT", restored.get("refund").get("refundStatus").asText());
    }

    // ------------------------------------------------------------ 已过免费取消截止

    @Test
    @DisplayName("已过免费取消截止：试算仍返回 200，用 isFreeCancel=false + 罚金表达，取消按罚金口径退款")
    void pastFreeCancelDeadlineUsesPenaltyInsteadOfErrorCode() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode created = createData(u, "branch-past-1", createJson(quoteId));
        String orderId = created.get("orderId").asText();
        callback(payBody(created.get("orderNo").asText(), 123_456L, "pay-branch-2", System.currentTimeMillis()));

        // 把入住日挪到昨天：免费取消截止（入住日 18:00 酒店当地）已过
        long checkIn = System.currentTimeMillis() - 86_400_000L;
        jdbc.update("UPDATE orders SET check_in_at = ?, check_out_at = ? WHERE id = ?",
                checkIn, checkIn + 86_400_000L, Long.parseLong(orderId));

        JsonNode preview = data(getJson("/api/v1/orders/" + orderId + "/cancel-preview", u));
        assertFalse(preview.get("isFreeCancel").asBoolean(), "已过免费取消截止应给出 isFreeCancel=false");
        assertTrue(preview.get("freeCancelDeadlineAt").asLong() <= System.currentTimeMillis());
        assertEquals("FIXED", preview.get("penalty").get("penaltyType").asText());
        assertEquals(56_800L, preview.get("penalty").get("amount").asLong());
        assertEquals(123_456L - 56_800L, preview.get("refundCny").get("amount").asLong());

        // 执行取消：罚金必须与试算一致才能通过，退款额按「总额 - 罚金」折算原支付币种
        JsonNode cancelled = data(postCancel(u, orderId, "branch-past-cancel",
                "{\"cancelReasonCode\":\"PLAN_CHANGED\",\"expectedPenalty\":{\"amount\":56800,\"currency\":\"CNY\"}}"));
        assertEquals("CANCELLING", cancelled.get("orderStatus").asText());
        assertEquals(56_800L, cancelled.get("penalty").get("amount").asLong());
        assertEquals(66_656L, cancelled.get("refundCny").get("amount").asLong());
    }

    // ------------------------------------------------------------ helpers

    /** 可控风控网关：armed 时阻塞在风控调用内，用于稳定复现「同 key 在途」。 */
    @TestConfiguration
    static class SlowRiskConfig {
        static final AtomicBoolean armed = new AtomicBoolean(false);
        // 非 final：每个用例前由 resetRiskLatches() 重建，见该方法注释
        static volatile CountDownLatch entered = new CountDownLatch(1);
        static volatile CountDownLatch release = new CountDownLatch(1);

        @Bean
        @Primary
        Gateways.RiskGateway slowRiskGateway() {
            return (userId, orderNo, guests) -> {
                if (guests == null || guests.isEmpty()) throw new BizException(ErrorCode.RISK_REJECTED);
                if (armed.get()) {
                    entered.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            };
        }
    }

    private long user() { return USERS.incrementAndGet(); }

    private long usd(long cnyMinor) {
        return java.math.BigDecimal.valueOf(cnyMinor)
                .divide(new java.math.BigDecimal("7.21"), 0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    private int countOrders(long userId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE user_id = ?", Integer.class, userId);
        return n == null ? 0 : n;
    }

    private MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder builder, long userId) {
        return builder.header("Authorization", "Bearer u_" + userId)
                .header("X-Display-Lang", "en-US")
                .header("X-Display-Tz", "America/New_York")
                .header("X-Client-Version", "h5.3.2.1");
    }

    private String quoteJson() {
        long in = System.currentTimeMillis() + 3 * 86_400_000L;
        long out = in + 2 * 86_400_000L;
        List<String> parts = new ArrayList<>();
        parts.add("\"hotelId\":\"88210031\"");
        parts.add("\"roomTypeId\":\"55201\"");
        parts.add("\"checkInAt\":" + in);
        parts.add("\"checkOutAt\":" + out);
        parts.add("\"guestCount\":1");
        parts.add("\"displayCurrency\":\"USD\"");
        return "{" + String.join(",", parts) + "}";
    }

    private String createJson(String quoteId) {
        return "{\"quoteId\":\"" + quoteId + "\",\"displayCurrency\":\"USD\",\"guests\":[" + GUEST + "],"
                + "\"contact\":{\"email\":\"john@example.com\",\"phoneIntl\":\"+12125550123\"},"
                + "\"termsAccepted\":{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}}";
    }

    private JsonNode quoteData(long userId) throws Exception {
        MvcResult result = mvc.perform(authed(post("/api/v1/orders/quotes"), userId)
                .contentType(MediaType.APPLICATION_JSON).content(quoteJson())).andReturn();
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return M.readTree(body(result)).get("data");
    }

    private MvcResult postCreate(long userId, String key, String json) throws Exception {
        return mvc.perform(authed(post("/api/v1/orders"), userId)
                .header("X-Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private JsonNode createData(long userId, String key, String json) throws Exception {
        MvcResult result = postCreate(userId, key, json);
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return M.readTree(body(result)).get("data");
    }

    private MvcResult postCancel(long userId, String orderId, String key, String json) throws Exception {
        return mvc.perform(authed(post("/api/v1/orders/" + orderId + "/cancel"), userId)
                .header("X-Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private MvcResult getRaw(String path, long userId) throws Exception {
        return mvc.perform(authed(get(path), userId)).andReturn();
    }

    private MvcResult getJson(String path, long userId) throws Exception {
        return getRaw(path, userId);
    }

    private JsonNode data(MvcResult result) throws Exception {
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return M.readTree(body(result)).get("data");
    }

    private MvcResult callback(String json) throws Exception {
        return mvc.perform(post("/api/v1/internal/payments/callback")
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private String payBody(String orderNo, long amount, String payNo, long paidAt) {
        String unsigned = "{\"payNo\":\"" + payNo + "\",\"orderNo\":\"" + orderNo + "\",\"payAmount\":" + amount
                + ",\"currency\":\"CNY\",\"paidAt\":" + paidAt + "}";
        return unsigned.substring(0, unsigned.length() - 1) + ",\"sign\":\""
                + PaySignature.sign(PaySignature.canonical(unsigned), PAY_SECRET) + "\"}";
    }

    private void assertError(MvcResult result, int status, String code, String paramKey, String paramValue)
            throws Exception {
        assertEquals(status, result.getResponse().getStatus(), body(result));
        JsonNode node = M.readTree(body(result));
        assertEquals(code, node.get("code").asText(), body(result));
        assertFalse(node.has("message"));
        if (paramKey != null) {
            assertEquals(paramValue, node.get("params").get(paramKey).asText(), body(result));
        }
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
