package com.workbuddy.inbound;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.PaySignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 接口契约自测：覆盖 8 个对外/内部接口的全部响应字段、请求字段反例、公共头部、
 * 幂等、越权、304、限流与请求大小上限。运行时不依赖真实数据库（H2 内存库 + MockMvc）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiContractConformanceTest {
    private static final ObjectMapper M = new ObjectMapper();
    private static final String PAY_SECRET = "test-pay-secret";
    private static final Pattern ORDER_NO = Pattern.compile("^INB\\d{20}$");
    private static final Pattern REFUND_NO = Pattern.compile("^RF\\d{20}$");
    private static final Pattern ETAG = Pattern.compile("^W/\"\\d+-\\d+\"$");
    private static final String DEFAULT_GUEST =
            "{\"givenName\":\"John\",\"surname\":\"Smith\",\"docType\":\"PASSPORT\",\"docNo\":\"E12345678\","
                    + "\"nationality\":\"US\",\"issuingCountry\":\"US\",\"docExpireAt\":1827936000000,\"isPrimary\":true}";
    private static final AtomicLong USERS = new AtomicLong(4_200_000L + System.nanoTime() % 100_000L);

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:api_conformance;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }

    @Autowired
    private MockMvc mvc;

    // ---------------------------------------------------------------- 询价

    @Test
    @DisplayName("POST /orders/quotes 响应字段与取值全部符合契约")
    void quoteReturnsAllContractFields() throws Exception {
        JsonNode d = quoteData(user());

        assertFields(d, "quoteId", "quoteExpireAt", "hotel", "amounts", "cancelPolicy", "terms",
                "holdToken", "holdExpireAt", "serverTime");
        assertTrue(d.get("quoteId").asText().startsWith("q_"));
        assertTrue(d.get("quoteExpireAt").asLong() > System.currentTimeMillis());
        assertEquals(d.get("quoteExpireAt").asLong(), d.get("holdExpireAt").asLong());
        assertTrue(d.get("holdToken").asText().startsWith("hold_"));
        assertTrue(d.get("serverTime").asLong() > 0);

        JsonNode hotel = d.get("hotel");
        assertFields(hotel, "hotelId", "nameOriginal", "addressOriginal", "nameEn", "timezone",
                "acceptsForeignGuest", "allowedDocTypes", "phoneIntl");
        assertEquals("88210031", hotel.get("hotelId").asText());
        assertEquals("北京王府井半岛酒店", hotel.get("nameOriginal").asText());
        assertEquals("The Peninsula Beijing", hotel.get("nameEn").asText());
        assertEquals("Asia/Shanghai", hotel.get("timezone").asText());
        assertTrue(hotel.get("acceptsForeignGuest").asBoolean());
        assertEquals(List.of("PASSPORT", "HKMO_PERMIT", "TW_PERMIT"), texts(hotel.get("allowedDocTypes")));
        assertTrue(hotel.get("phoneIntl").asText().startsWith("+86"));

        JsonNode amounts = d.get("amounts");
        assertFields(amounts, "total", "display", "items");
        assertFields(amounts.get("total"), "amount", "currency");
        assertFields(amounts.get("display"), "amount", "currency", "fxRateId", "rate", "lockedAt");
        assertMoney(amounts.get("total"), 123_456L, "CNY");
        assertMoney(amounts.get("display"), usd(123_456L), "USD");
        assertEquals("fx_001", amounts.get("display").get("fxRateId").asText());
        assertEquals(7.21, amounts.get("display").get("rate").asDouble(), 1e-9);
        assertEquals(1764000000000L, amounts.get("display").get("lockedAt").asLong());

        JsonNode items = amounts.get("items");
        assertEquals(2, items.size());
        for (JsonNode item : items) assertFields(item, "itemType", "amount", "currency", "descriptionCode");
        assertMoney(items.get(0), 113_600L, "CNY");
        assertEquals("ROOM", items.get(0).get("itemType").asText());
        assertEquals("ROOM_NIGHTS", items.get(0).get("descriptionCode").asText());
        assertMoney(items.get(1), 9_856L, "CNY");
        assertEquals("TAX", items.get(1).get("itemType").asText());
        assertEquals("CITY_TAX", items.get(1).get("descriptionCode").asText());

        JsonNode policy = d.get("cancelPolicy");
        assertFields(policy, "policyId", "version", "deadlineRuleCode", "freeCancelDeadlineAt", "rules");
        assertEquals("cp_8821", policy.get("policyId").asText());
        assertEquals(3, policy.get("version").asInt());
        assertEquals("HOTEL_LOCAL_DAY_18:00", policy.get("deadlineRuleCode").asText());
        assertTrue(policy.get("freeCancelDeadlineAt").asLong() > System.currentTimeMillis());
        assertEquals(2, policy.get("rules").size());
        for (JsonNode rule : policy.get("rules")) {
            assertFields(rule, "penaltyType", "beforeHours", "fee");
            assertMoney(rule.get("fee"), rule.get("fee").get("amount").asLong(), "CNY");
        }
        assertEquals("FREE", policy.get("rules").get(0).get("penaltyType").asText());
        assertEquals(48, policy.get("rules").get(0).get("beforeHours").asInt());
        assertEquals(0L, policy.get("rules").get(0).get("fee").get("amount").asLong());
        assertFields(policy.get("rules").get(0).get("fee"), "amount", "currency");
        assertEquals("FIXED", policy.get("rules").get(1).get("penaltyType").asText());
        assertEquals(56_800L, policy.get("rules").get(1).get("fee").get("amount").asLong());

        JsonNode terms = d.get("terms");
        assertFields(terms, "scene", "version", "recommendedLang");
        assertEquals("BOOKING", terms.get("scene").asText());
        assertEquals("cn-2026-11-01", terms.get("version").asText());
        assertEquals("en-US", terms.get("recommendedLang").asText());

        assertNoDisplayCopy(d);
    }

    @Test
    @DisplayName("POST /orders/quotes 每个必填字段缺失/非法都返回对应 params.field")
    void quoteValidatesEveryRequestField() throws Exception {
        long u = user();
        long in = checkIn();
        long out = checkOut();

        assertError(postQuote(user(), quoteJson(null, "55201", in, out, 1, "USD")),
                400, "INVALID_PARAM", "field", "hotelId");
        assertError(postQuote(user(), quoteJson("88210031", "", in, out, 1, "USD")),
                400, "INVALID_PARAM", "field", "roomTypeId");
        assertError(postQuote(user(), quoteJson("88210031", "55201", null, out, 1, "USD")),
                400, "INVALID_PARAM", "field", "checkInAt");
        assertError(postQuote(user(), quoteJson("88210031", "55201", in, null, 1, "USD")),
                400, "INVALID_PARAM", "field", "checkOutAt");
        assertError(postQuote(user(), quoteJson("88210031", "55201", in, in, 1, "USD")),
                400, "INVALID_PARAM", "field", "checkOutAt");
        assertError(postQuote(user(), quoteJson("88210031", "55201", in, out, 0, "USD")),
                400, "INVALID_PARAM", "field", "guestCount");
        assertError(postQuote(user(), quoteJson("88210031", "55201", in, out, 21, "USD")),
                400, "INVALID_PARAM", "field", "guestCount");
        assertError(postQuote(user(), quoteJson("88210031", "55201", in, out, 1, "US")),
                400, "INVALID_PARAM", "field", "displayCurrency");

        // 供给查不到按下游不可用处理，不能当成参数错误或 500。
        assertError(postQuote(user(), quoteJson("00000000", "55201", in, out, 1, "USD")),
                503, "DOWNSTREAM_UNAVAILABLE", null, null);

        // 不接待外宾的酒店必须在询价阶段就被拦掉，不能等下单后失败。
        assertError(postQuote(user(), quoteJson("88210032", "55201", in, out, 1, "USD")),
                400, "HOTEL_NOT_ELIGIBLE", null, null);

        // 展示币种无可用汇率时阻断并提示，不静默降级。
        assertError(postQuote(user(), quoteJson("88210031", "55201", in, out, 1, "EUR")),
                503, "FX_RATE_UNAVAILABLE", null, null);

        // 公共头部
        MvcResult noAuth = mvc.perform(post("/api/v1/orders/quotes")
                        .header("X-Display-Lang", "en-US").header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1")
                        .contentType(MediaType.APPLICATION_JSON).content(quoteJson("88210031", "55201", in, out, 1, "USD")))
                .andReturn();
        assertError(noAuth, 401, "UNAUTHORIZED", null, null);

        MvcResult badLang = mvc.perform(post("/api/v1/orders/quotes")
                        .header("Authorization", "Bearer u_" + u).header("X-Display-Lang", "chinese")
                        .header("X-Display-Tz", "America/New_York").header("X-Client-Version", "h5.3.2.1")
                        .contentType(MediaType.APPLICATION_JSON).content(quoteJson("88210031", "55201", in, out, 1, "USD")))
                .andReturn();
        assertError(badLang, 400, "INVALID_PARAM", "field", "X-Display-Lang");

        MvcResult badTz = mvc.perform(post("/api/v1/orders/quotes")
                        .header("Authorization", "Bearer u_" + u).header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "Mars/Olympus").header("X-Client-Version", "h5.3.2.1")
                        .contentType(MediaType.APPLICATION_JSON).content(quoteJson("88210031", "55201", in, out, 1, "USD")))
                .andReturn();
        assertError(badTz, 400, "INVALID_PARAM", "field", "X-Display-Tz");

        MvcResult noVersion = mvc.perform(post("/api/v1/orders/quotes")
                        .header("Authorization", "Bearer u_" + u).header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .contentType(MediaType.APPLICATION_JSON).content(quoteJson("88210031", "55201", in, out, 1, "USD")))
                .andReturn();
        assertError(noVersion, 400, "INVALID_PARAM", "field", "X-Client-Version");

        MvcResult nullBody = mvc.perform(authed(post("/api/v1/orders/quotes"), u)
                        .contentType(MediaType.APPLICATION_JSON).content("null"))
                .andReturn();
        assertError(nullBody, 400, "INVALID_PARAM", "field", "body");
    }

    @Test
    @DisplayName("POST /orders/quotes 同一用户超过 3 次/分钟返回 429 RATE_LIMITED")
    void quoteIsRateLimitedPerUser() throws Exception {
        long u = user();
        for (int i = 0; i < 3; i++) quoteData(u);
        MvcResult limited = postQuote(u, quoteJson("88210031", "55201", checkIn(), checkOut(), 1, "USD"));
        assertError(limited, 429, "RATE_LIMITED", null, null);
        assertEquals(60_000L, M().readTree(body(limited)).get("params").get("retryAfterMs").asLong());
    }

    // ---------------------------------------------------------------- 创建订单

    @Test
    @DisplayName("POST /orders 响应字段与取值全部符合契约")
    void createOrderReturnsAllContractFields() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode d = createData(u, quoteId, "conf-create-1");

        assertFields(d, "orderId", "orderNo", "orderStatus", "payParams", "total", "display",
                "createdAt", "serverTime");
        assertTrue(d.get("orderId").isTextual());
        assertTrue(d.get("orderId").asText().matches("\\d+"));
        assertTrue(ORDER_NO.matcher(d.get("orderNo").asText()).matches());
        assertEquals("PENDING_PAY", d.get("orderStatus").asText());
        assertFields(d.get("payParams"), "channelCode", "token");
        assertEquals("CARD_3DS", d.get("payParams").get("channelCode").asText());
        assertEquals("pay_tok_" + d.get("orderNo").asText(), d.get("payParams").get("token").asText());
        assertFields(d.get("total"), "amount", "currency");
        assertFields(d.get("display"), "amount", "currency", "fxRateId");
        assertMoney(d.get("total"), 123_456L, "CNY");
        assertMoney(d.get("display"), usd(123_456L), "USD");
        assertEquals("fx_001", d.get("display").get("fxRateId").asText());
        assertTrue(d.get("createdAt").asLong() > 0);
        assertTrue(d.get("serverTime").asLong() > 0);
        assertNoDisplayCopy(d);
    }

    @Test
    @DisplayName("POST /orders 幂等：同 key 同参返回同一单，同 key 异参冲突")
    void createOrderIdempotency() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();

        JsonNode first = createData(u, quoteId, "conf-idem-1");
        JsonNode replay = createData(u, quoteId, "conf-idem-1");
        assertEquals(first.get("orderId").asText(), replay.get("orderId").asText());
        assertEquals(first.get("orderNo").asText(), replay.get("orderNo").asText());
        assertEquals(first.get("createdAt").asLong(), replay.get("createdAt").asLong());

        MvcResult conflict = mvc.perform(authed(post("/api/v1/orders"), u)
                        .header("X-Idempotency-Key", "conf-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(quoteId, DEFAULT_GUEST, termsJson(), "EUR")))
                .andReturn();
        assertError(conflict, 409, "IDEMPOTENCY_CONFLICT", null, null);

        MvcResult missingKey = mvc.perform(authed(post("/api/v1/orders"), u)
                        .contentType(MediaType.APPLICATION_JSON).content(createJson(quoteId, DEFAULT_GUEST, termsJson(), "USD")))
                .andReturn();
        assertError(missingKey, 400, "INVALID_PARAM", "field", "X-Idempotency-Key");

        // 同一报价换 key 再下单：预占已转成订单，必须判房量不可用，不能一价多单。
        assertError(postCreate(u, "conf-idem-2", createJson(quoteId, DEFAULT_GUEST, termsJson(), "USD")),
                400, "ROOM_UNAVAILABLE", null, null);
    }

    @Test
    @DisplayName("POST /orders 每个请求字段与业务前置条件都有明确错误码")
    void createOrderValidatesEveryRequestField() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        String key = "conf-create-invalid";

        assertError(postCreate(u, key + "-q", createJson(null, DEFAULT_GUEST, termsJson(), "USD")),
                400, "INVALID_PARAM", "field", "quoteId");
        assertError(postCreate(u, key + "-c", createJson(quoteId, DEFAULT_GUEST, termsJson(), "EUR")),
                400, "INVALID_PARAM", "field", "displayCurrency");
        assertError(postCreate(u, key + "-g0", createJson(quoteId, null, termsJson(), "USD")),
                400, "INVALID_PARAM", "field", "guests");
        assertError(postCreate(u, key + "-t", createJson(quoteId, DEFAULT_GUEST, null, "USD")),
                400, "INVALID_PARAM", "field", "termsAccepted");

        // 入住人数与询价不一致
        MvcResult mismatch = postCreate(u, key + "-count",
                createJson(quoteId, DEFAULT_GUEST + "," + DEFAULT_GUEST, termsJson(), "USD"));
        assertError(mismatch, 400, "INVALID_PARAM", "field", "guests");
        assertEquals(1, M().readTree(body(mismatch)).get("params").get("expected").asInt());

        // 每位入住人逐字段校验
        assertGuestError(u, quoteId, key + "-given", guest("\"\"", "\"Smith\"", "\"PASSPORT\"", "\"E12345678\"",
                "\"US\"", "\"US\"", 1827936000000L), "givenName");
        assertGuestError(u, quoteId, key + "-surname", guest("\"John\"", null, "\"PASSPORT\"", "\"E12345678\"",
                "\"US\"", "\"US\"", 1827936000000L), "surname");
        assertGuestError(u, quoteId, key + "-doctype", guest("\"John\"", "\"Smith\"", "\"ID_CARD\"", "\"E12345678\"",
                "\"US\"", "\"US\"", 1827936000000L), "docType");
        assertGuestError(u, quoteId, key + "-docno", guest("\"John\"", "\"Smith\"", "\"PASSPORT\"", "\"E 123\"",
                "\"US\"", "\"US\"", 1827936000000L), "docNo");
        assertGuestError(u, quoteId, key + "-expire", guest("\"John\"", "\"Smith\"", "\"PASSPORT\"", "\"E12345678\"",
                "\"US\"", "\"US\"", 1L), "docExpireAt");
        assertGuestError(u, quoteId, key + "-nat", guest("\"John\"", "\"Smith\"", "\"PASSPORT\"", "\"E12345678\"",
                "\"USA\"", "\"US\"", 1827936000000L), "nationality");
        assertGuestError(u, quoteId, key + "-issuing", guest("\"John\"", "\"Smith\"", "\"PASSPORT\"", "\"E12345678\"",
                "\"US\"", "\"U\"", 1827936000000L), "issuingCountry");

        // 条款版本失效
        MvcResult termsExpired = postCreate(u, key + "-terms",
                createJson(quoteId, DEFAULT_GUEST, "{\"version\":\"cn-2020-01-01\",\"lang\":\"en-US\"}", "USD"));
        assertError(termsExpired, 400, "TERMS_VERSION_EXPIRED", null, null);
        assertEquals("cn-2026-11-01",
                M().readTree(body(termsExpired)).get("params").get("currentVersion").asText());

        // 别人的 quoteId 视为已失效，不泄露他人数据
        long other = user();
        String otherQuote = quoteData(other).get("quoteId").asText();
        assertError(postCreate(u, key + "-other", createJson(otherQuote, DEFAULT_GUEST, termsJson(), "USD")),
                400, "QUOTE_EXPIRED", null, null);
    }

    // ---------------------------------------------------------------- 详情

    @Test
    @DisplayName("GET /orders/{id} 响应字段、ETag、304 与脱敏全部符合契约")
    void orderDetailFieldsAndEtag() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode created = createData(u, quoteId, "conf-detail-1");
        String orderId = created.get("orderId").asText();

        MvcResult first = mvc.perform(authed(get("/api/v1/orders/" + orderId), u)
                        .header("X-Trace-Id", "trace-fixed-001"))
                .andReturn();
        assertEquals(200, first.getResponse().getStatus());
        assertEquals("trace-fixed-001", first.getResponse().getHeader("X-Trace-Id"));
        String etag = first.getResponse().getHeader("ETag");
        assertNotNull(etag);
        assertTrue(ETAG.matcher(etag).matches(), etag);
        assertTrue(Long.parseLong(first.getResponse().getHeader("X-Server-Time")) > 0);

        JsonNode envelope = M().readTree(body(first));
        assertFields(envelope, "code", "requestId", "data", "params");
        assertEquals("OK", envelope.get("code").asText());
        assertTrue(envelope.get("requestId").asText().startsWith("req_"));
        assertFalse(envelope.has("message"));

        JsonNode d = envelope.get("data");
        assertFields(d, "orderId", "orderNo", "orderStatus", "updatedAt", "version", "hotel", "stay",
                "guests", "amounts", "cancelPolicy", "timeline", "refund", "refundUnavailable",
                "serviceLanguage", "termsSnapshot", "serverTime");
        assertEquals(orderId, d.get("orderId").asText());
        assertEquals("PENDING_PAY", d.get("orderStatus").asText());
        assertTrue(d.get("version").isIntegralNumber());
        assertTrue(d.get("updatedAt").asLong() > 0);

        assertFields(d.get("hotel"), "hotelId", "nameOriginal", "addressOriginal", "nameEn",
                "phoneIntl", "timezone");
        assertEquals("Asia/Shanghai", d.get("hotel").get("timezone").asText());

        assertFields(d.get("stay"), "checkInAt", "checkOutAt", "hotelTimezone", "displayTimezone");
        assertEquals("Asia/Shanghai", d.get("stay").get("hotelTimezone").asText());
        assertEquals("America/New_York", d.get("stay").get("displayTimezone").asText());

        assertEquals(1, d.get("guests").size());
        JsonNode guest = d.get("guests").get(0);
        assertFields(guest, "givenName", "surname", "docType", "docNoMask", "nationality");
        assertEquals("E12****78", guest.get("docNoMask").asText());
        assertEquals("US", guest.get("nationality").asText());

        assertFields(d.get("amounts"), "total", "display", "items");
        assertMoney(d.get("amounts").get("total"), 123_456L, "CNY");
        assertMoney(d.get("amounts").get("display"), usd(123_456L), "USD");
        assertEquals(2, d.get("amounts").get("items").size());
        for (JsonNode item : d.get("amounts").get("items")) {
            assertFields(item, "itemType", "amount", "currency", "descriptionCode");
        }
        assertEquals(113_600L, d.get("amounts").get("items").get(0).get("amount").asLong());
        assertEquals(9_856L, d.get("amounts").get("items").get(1).get("amount").asLong());

        assertFields(d.get("cancelPolicy"), "policyId", "version", "termsVersion", "rules",
                "freeCancelDeadlineAt");
        assertEquals(2, d.get("cancelPolicy").get("rules").size());

        assertTrue(d.get("timeline").size() >= 1);
        for (JsonNode event : d.get("timeline")) {
            assertFields(event, "eventCode", "at", "params");
            assertTrue(event.get("params").isObject());
        }
        assertEquals("ORDER_CREATED", d.get("timeline").get(0).get("eventCode").asText());

        assertTrue(d.has("refund"));
        assertTrue(d.get("refund").isNull());
        assertFalse(d.get("refundUnavailable").asBoolean());
        assertFields(d.get("serviceLanguage"), "languages", "hoursCode");
        assertFalse(d.get("serviceLanguage").get("languages").isEmpty());
        assertFields(d.get("termsSnapshot"), "version", "acceptedLang");
        assertEquals("cn-2026-11-01", d.get("termsSnapshot").get("version").asText());
        assertEquals("en-US", d.get("termsSnapshot").get("acceptedLang").asText());

        // 304：body 为空，校时改从 X-Server-Time 头读取
        MvcResult notModified = mvc.perform(authed(get("/api/v1/orders/" + orderId), u)
                        .header("If-None-Match", etag))
                .andReturn();
        assertEquals(304, notModified.getResponse().getStatus());
        assertEquals("", body(notModified));
        assertTrue(Long.parseLong(notModified.getResponse().getHeader("X-Server-Time")) > 0);
    }

    // ---------------------------------------------------------------- 支付结果

    @Test
    @DisplayName("GET /orders/{id}/pay-result 未支付 paidAt=null、支付后返回 PAID 与 paidAt")
    void payResultFields() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode created = createData(u, quoteId, "conf-payresult-1");
        String orderId = created.get("orderId").asText();

        JsonNode unpaid = data(getJson("/api/v1/orders/" + orderId + "/pay-result", u));
        assertFields(unpaid, "orderId", "orderStatus", "paidAt", "serverTime");
        assertEquals("PENDING_PAY", unpaid.get("orderStatus").asText());
        assertTrue(unpaid.has("paidAt") && unpaid.get("paidAt").isNull());
        assertTrue(unpaid.get("serverTime").asLong() > 0);

        long paidAt = System.currentTimeMillis() - 1_000L;
        callback(payBody(created.get("orderNo").asText(), 123_456L, "pay-conf-1", paidAt));

        JsonNode paid = data(getJson("/api/v1/orders/" + orderId + "/pay-result", u));
        assertEquals("PAID", paid.get("orderStatus").asText());
        assertEquals(paidAt, paid.get("paidAt").asLong());

        assertError(getRaw("/api/v1/orders/999999999/pay-result", u), 404, "ORDER_NOT_FOUND", null, null);
        assertError(getRaw("/api/v1/orders/abc/pay-result", u), 404, "ORDER_NOT_FOUND", null, null);
        long other = user();
        assertError(getRaw("/api/v1/orders/" + orderId + "/pay-result", other), 403, "FORBIDDEN", null, null);
    }

    // ---------------------------------------------------------------- 订单引用

    @Test
    @DisplayName("{orderId} 同时接受内部 id 与订单号：4 个端点解析一致，越权与非法入参不放松")
    void orderRefAcceptsIdAndOrderNo() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode created = createData(u, quoteId, "conf-orderref-1");
        String orderId = created.get("orderId").asText();
        String orderNo = created.get("orderNo").asText();
        assertTrue(orderNo.startsWith("INB"), orderNo);

        // 详情：id / 订单号 / 小写订单号 三种写法同一份数据
        JsonNode byId = data(getJson("/api/v1/orders/" + orderId, u));
        JsonNode byNo = data(getJson("/api/v1/orders/" + orderNo, u));
        JsonNode byLower = data(getJson("/api/v1/orders/" + orderNo.toLowerCase(Locale.ROOT), u));
        assertEquals(orderId, byNo.get("orderId").asText());
        assertEquals(orderId, byLower.get("orderId").asText());
        assertEquals(orderNo, byNo.get("orderNo").asText());
        assertEquals(byId.get("orderStatus").asText(), byNo.get("orderStatus").asText());
        assertEquals(byId.get("version").asInt(), byNo.get("version").asInt());

        // 支付结果查询、取消试算同样支持订单号
        assertEquals("PENDING_PAY",
                data(getJson("/api/v1/orders/" + orderNo + "/pay-result", u)).get("orderStatus").asText());
        assertEquals(orderId,
                data(getJson("/api/v1/orders/" + orderNo + "/cancel-preview", u)).get("orderId").asText());

        // 执行取消：订单号提交后，用同一 key + 主键重放，命中同一条幂等记录
        callback(payBody(orderNo, 123_456L, "pay-conf-orderref", System.currentTimeMillis()));
        String cancelBody = "{\"cancelReasonCode\":\"FLIGHT_CHANGED\",\"expectedPenalty\":{\"amount\":0,"
                + "\"currency\":\"CNY\"},\"termsAccepted\":{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}}";
        JsonNode cancelled = data(postCancel(u, orderNo, "conf-orderref-cancel", cancelBody));
        assertEquals(orderId, cancelled.get("orderId").asText());
        assertEquals("CANCELLING", cancelled.get("orderStatus").asText());
        JsonNode replay = data(postCancel(u, orderId, "conf-orderref-cancel", cancelBody));
        assertEquals(cancelled.get("refundNo").asText(), replay.get("refundNo").asText());

        // 不放松：他人订单号 403；查不到的一律 404（不再按「像不像数字」判 400）
        long other = user();
        assertError(getRaw("/api/v1/orders/" + orderNo, other), 403, "FORBIDDEN", null, null);
        assertError(getRaw("/api/v1/orders/INB99999999999999999999", u), 404, "ORDER_NOT_FOUND", null, null);
        assertError(getRaw("/api/v1/orders/abc", u), 404, "ORDER_NOT_FOUND", null, null);
        // 20 位数字段：超出 long 上限，当不了主键，也不是任何订单号 → 只是"不存在"
        assertError(getRaw("/api/v1/orders/20261128161742862084", u), 404, "ORDER_NOT_FOUND", null, null);
        assertError(getRaw("/api/v1/orders/20261128161742862084/pay-result", u), 404, "ORDER_NOT_FOUND", null, null);
        assertError(getRaw("/api/v1/orders/20261128161742862084/cancel-preview", u), 404, "ORDER_NOT_FOUND", null, null);
        // 400 只保留给超长入参（长度上限 64）
        assertError(getRaw("/api/v1/orders/" + "a".repeat(65), u), 400, "INVALID_PARAM", "field", "orderId");
    }

    // ---------------------------------------------------------------- 取消与退款

    @Test
    @DisplayName("取消试算 → 执行取消 → 退款进度：字段、罚金口径、幂等与重复提交全覆盖")
    void cancelAndRefundFields() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode created = createData(u, quoteId, "conf-cancel-1");
        String orderId = created.get("orderId").asText();
        callback(payBody(created.get("orderNo").asText(), 123_456L, "pay-conf-2", System.currentTimeMillis()));

        // 试算
        JsonNode preview = data(getJson("/api/v1/orders/" + orderId + "/cancel-preview", u));
        assertFields(preview, "orderId", "calculatedAt", "freeCancelDeadlineAt", "isFreeCancel",
                "penalty", "refundCny", "refundDisplay", "fxMode", "refundEtaWorkdays",
                "termsVersion", "policyVersion");
        assertEquals(orderId, preview.get("orderId").asText());
        assertTrue(preview.get("isFreeCancel").asBoolean());
        assertFields(preview.get("penalty"), "amount", "currency", "penaltyType");
        assertEquals("FREE", preview.get("penalty").get("penaltyType").asText());
        assertEquals(0L, preview.get("penalty").get("amount").asLong());
        assertEquals("CNY", preview.get("penalty").get("currency").asText());
        assertMoney(preview.get("refundCny"), 123_456L, "CNY");
        assertMoney(preview.get("refundDisplay"), usd(123_456L), "USD");
        assertEquals("fx_001", preview.get("refundDisplay").get("fxRateId").asText());
        assertEquals("ORIGINAL_AMOUNT", preview.get("fxMode").asText());
        assertEquals("7_15", preview.get("refundEtaWorkdays").asText());
        assertEquals("cn-2026-11-01", preview.get("termsVersion").asText());
        assertEquals(3, preview.get("policyVersion").asInt());

        // 越权与非法入参
        long other = user();
        assertError(getRaw("/api/v1/orders/" + orderId + "/cancel-preview", other), 403, "FORBIDDEN", null, null);
        assertError(postCancel(u, orderId, "conf-cancel-bad-reason",
                "{\"cancelReasonCode\":\"NOT_A_REASON\",\"expectedPenalty\":{\"amount\":0,\"currency\":\"CNY\"}}"),
                400, "INVALID_PARAM", "field", "cancelReasonCode");
        assertError(postCancel(u, orderId, "conf-cancel-no-penalty",
                "{\"cancelReasonCode\":\"FLIGHT_CHANGED\"}"),
                400, "INVALID_PARAM", "field", "expectedPenalty");

        // 罚金与试算不一致必须中断
        MvcResult penaltyChanged = postCancel(u, orderId, "conf-cancel-penalty",
                "{\"cancelReasonCode\":\"FLIGHT_CHANGED\",\"expectedPenalty\":{\"amount\":1,\"currency\":\"CNY\"}}");
        assertError(penaltyChanged, 409, "PENALTY_CHANGED", null, null);
        assertEquals(0L, M().readTree(body(penaltyChanged))
                .get("params").get("newPenalty").get("amount").asLong());

        // 正常提交
        String cancelBody = "{\"cancelReasonCode\":\"FLIGHT_CHANGED\",\"expectedPenalty\":{\"amount\":0,"
                + "\"currency\":\"CNY\"},\"termsAccepted\":{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}}";
        JsonNode cancelled = data(postCancel(u, orderId, "conf-cancel-ok", cancelBody));
        assertFields(cancelled, "orderId", "orderStatus", "refundId", "refundNo", "refundStatus",
                "penalty", "refundCny", "refundDisplay", "fxMode", "refundEtaWorkdays",
                "requestedAt", "serverTime");
        assertEquals("CANCELLING", cancelled.get("orderStatus").asText());
        assertTrue(cancelled.get("refundId").isTextual());
        assertTrue(REFUND_NO.matcher(cancelled.get("refundNo").asText()).matches());
        assertEquals("INIT", cancelled.get("refundStatus").asText());
        assertMoney(cancelled.get("refundCny"), 123_456L, "CNY");
        assertMoney(cancelled.get("refundDisplay"), usd(123_456L), "USD");
        assertTrue(cancelled.get("requestedAt").asLong() > 0);
        String refundId = cancelled.get("refundId").asText();

        // 同 key 重放返回同一退款单
        JsonNode replay = data(postCancel(u, orderId, "conf-cancel-ok", cancelBody));
        assertEquals(refundId, replay.get("refundId").asText());

        // 换 key 再提交：不允许产生第二张退款单
        assertError(postCancel(u, orderId, "conf-cancel-second", cancelBody),
                409, "REFUND_IN_PROGRESS", null, null);

        // 退款进度
        MvcResult refundResult = mvc.perform(authed(get("/api/v1/refunds/" + refundId), u)).andReturn();
        assertEquals(200, refundResult.getResponse().getStatus());
        String etag = refundResult.getResponse().getHeader("ETag");
        assertNotNull(etag);
        assertTrue(ETAG.matcher(etag).matches());
        JsonNode refund = M().readTree(body(refundResult)).get("data");
        assertFields(refund, "refundId", "refundNo", "orderId", "refundStatus", "refundCny",
                "refundDisplay", "fxMode", "refundEtaWorkdays", "events", "serverTime");
        assertEquals(refundId, refund.get("refundId").asText());
        assertEquals(orderId, refund.get("orderId").asText());
        assertEquals("INIT", refund.get("refundStatus").asText());
        assertMoney(refund.get("refundCny"), 123_456L, "CNY");
        assertMoney(refund.get("refundDisplay"), usd(123_456L), "USD");
        assertEquals("ORIGINAL_AMOUNT", refund.get("fxMode").asText());
        assertEquals("7_15", refund.get("refundEtaWorkdays").asText());
        assertFalse(refund.get("events").isEmpty());
        for (JsonNode event : refund.get("events")) assertFields(event, "eventCode", "at", "params");
        assertEquals("REFUND_REQUESTED", refund.get("events").get(0).get("eventCode").asText());

        MvcResult notModified = mvc.perform(authed(get("/api/v1/refunds/" + refundId), u)
                        .header("If-None-Match", etag))
                .andReturn();
        assertEquals(304, notModified.getResponse().getStatus());
        assertEquals("", body(notModified));

        assertError(getRaw("/api/v1/refunds/" + refundId, user()), 403, "FORBIDDEN", null, null);
        assertError(getRaw("/api/v1/refunds/999999999", u), 404, "ORDER_NOT_FOUND", null, null);

        // 取消后详情页的退款区块
        JsonNode afterCancel = data(getJson("/api/v1/orders/" + orderId, u));
        assertEquals("CANCELLING", afterCancel.get("orderStatus").asText());
        assertFalse(afterCancel.get("refundUnavailable").asBoolean());
        JsonNode refundBlock = afterCancel.get("refund");
        assertTrue(refundBlock.isObject());
        assertFields(refundBlock, "refundId", "refundNo", "refundStatus", "refundCny", "refundDisplay", "fxMode");
        assertEquals(refundId, refundBlock.get("refundId").asText());
        assertEquals("INIT", refundBlock.get("refundStatus").asText());
        assertMoney(refundBlock.get("refundCny"), 123_456L, "CNY");
        assertMoney(refundBlock.get("refundDisplay"), usd(123_456L), "USD");
        assertEquals("ORIGINAL_AMOUNT", refundBlock.get("fxMode").asText());
    }

    // ---------------------------------------------------------------- 条款

    @Test
    @DisplayName("GET /terms 返回定稿文本与元数据，语言无定稿时明确报错")
    void termsFields() throws Exception {
        JsonNode en = data(getJson("/api/v1/terms?scene=BOOKING&lang=en-US", user()));
        assertFields(en, "scene", "lang", "version", "effectiveAt", "approvedBy", "sections", "serverTime");
        assertEquals("BOOKING", en.get("scene").asText());
        assertEquals("en-US", en.get("lang").asText());
        assertEquals("cn-2026-11-01", en.get("version").asText());
        assertEquals(1761907200000L, en.get("effectiveAt").asLong());
        assertEquals("legal-en-01", en.get("approvedBy").asText());
        assertEquals(2, en.get("sections").size());
        for (JsonNode section : en.get("sections")) {
            assertFields(section, "sectionCode", "content");
            assertTrue(section.get("content").asText().length() > 10);
        }
        assertEquals("CANCEL_POLICY", en.get("sections").get(0).get("sectionCode").asText());
        assertTrue(en.get("sections").get(0).get("content").asText().startsWith("Free cancellation"));

        JsonNode zh = data(getJson("/api/v1/terms?scene=BOOKING&lang=zh-CN", user()));
        assertEquals("zh-CN", zh.get("lang").asText());
        assertTrue(zh.get("sections").get(0).get("content").asText().contains("免费取消"));

        assertError(getRaw("/api/v1/terms?scene=BOOKING&lang=fr-FR", user()),
                400, "TERMS_LANG_UNAVAILABLE", null, null);
        assertError(getRaw("/api/v1/terms?scene=CANCELLATION&lang=en-US", user()),
                400, "TERMS_LANG_UNAVAILABLE", null, null);
        assertError(getRaw("/api/v1/terms?scene=BOOKING", user()),
                400, "INVALID_PARAM", "field", "lang");
    }

    // ---------------------------------------------------------------- 支付回调

    @Test
    @DisplayName("POST /internal/payments/callback 成功/重复/金额不符/验签失败/订单不存在/缺字段")
    void paymentCallbackMatrix() throws Exception {
        long u = user();
        String quoteId = quoteData(u).get("quoteId").asText();
        JsonNode created = createData(u, quoteId, "conf-callback-1");
        String orderNo = created.get("orderNo").asText();

        // 金额不符
        assertError(callback(payBody(orderNo, 1L, "pay-conf-bad-amount", System.currentTimeMillis())),
                409, "AMOUNT_MISMATCH", null, null);

        // 验签失败
        MvcResult badSign = mvc.perform(post("/api/v1/internal/payments/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payBody(orderNo, 123_456L, "pay-conf-bad-sign", System.currentTimeMillis())
                                .replace("\"sign\":\"", "\"sign\":\"deadbeef")))
                .andReturn();
        assertError(badSign, 401, "UNAUTHORIZED", null, null);

        // 订单不存在
        assertError(callback(payBody("INB202601010000000001", 123_456L, "pay-conf-no-order",
                System.currentTimeMillis())), 404, "ORDER_NOT_FOUND", null, null);

        // 缺字段
        assertCallbackFieldError("{\"orderNo\":\"" + orderNo + "\",\"payAmount\":123456,\"currency\":\"CNY\","
                + "\"paidAt\":1764172800000,\"sign\":\"x\"}", "payNo");
        assertCallbackFieldError("{\"payNo\":\"p1\",\"payAmount\":123456,\"currency\":\"CNY\","
                + "\"paidAt\":1764172800000,\"sign\":\"x\"}", "orderNo");
        assertCallbackFieldError("{\"payNo\":\"p1\",\"orderNo\":\"" + orderNo + "\",\"currency\":\"CNY\","
                + "\"paidAt\":1764172800000,\"sign\":\"x\"}", "payAmount");
        assertCallbackFieldError("{\"payNo\":\"p1\",\"orderNo\":\"" + orderNo + "\",\"payAmount\":123456,"
                + "\"paidAt\":1764172800000,\"sign\":\"x\"}", "currency");
        assertCallbackFieldError("{\"payNo\":\"p1\",\"orderNo\":\"" + orderNo + "\",\"payAmount\":123456,"
                + "\"currency\":\"CNY\",\"sign\":\"x\"}", "paidAt");

        // 畸形 body
        MvcResult broken = mvc.perform(post("/api/v1/internal/payments/callback")
                        .contentType(MediaType.APPLICATION_JSON).content("{not-json"))
                .andReturn();
        assertError(broken, 400, "INVALID_PARAM", "field", "body");

        // 成功与重复回调都返回固定 {"code":"OK"}
        long paidAt = System.currentTimeMillis();
        String okBody = payBody(orderNo, 123_456L, "pay-conf-ok", paidAt);
        for (int i = 0; i < 2; i++) {
            MvcResult ok = callback(okBody);
            assertEquals(200, ok.getResponse().getStatus());
            JsonNode node = M().readTree(body(ok));
            assertFields(node, "code");
            assertEquals("OK", node.get("code").asText());
        }

        JsonNode detail = data(getJson("/api/v1/orders/" + created.get("orderId").asText(), u));
        assertEquals("PAID", detail.get("orderStatus").asText());
        boolean paidEvent = false;
        for (JsonNode event : detail.get("timeline")) {
            if ("PAY_SUCCEEDED".equals(event.get("eventCode").asText())) paidEvent = true;
        }
        assertTrue(paidEvent);
    }

    // ---------------------------------------------------------------- 公共边界

    @Test
    @DisplayName("公共边界：body 64KB / header 8KB / URL 2KB 上限与统一错误包")
    void requestLimitBoundaries() throws Exception {
        long u = user();
        String big = "a".repeat(70_000);
        MvcResult bigBody = mvc.perform(authed(post("/api/v1/orders/quotes"), u)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pad\":\"" + big + "\"}"))
                .andReturn();
        assertError(bigBody, 413, "PAYLOAD_TOO_LARGE", "limit", "body:64KB");

        MvcResult bigHeader = mvc.perform(authed(post("/api/v1/orders/quotes"), u)
                        .header("X-Pad", "b".repeat(9_000))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn();
        assertError(bigHeader, 413, "PAYLOAD_TOO_LARGE", "limit", "header:8KB");

        MvcResult longUrl = mvc.perform(authed(get("/api/v1/terms?scene=BOOKING&lang=en-US&pad="
                + "c".repeat(2_100)), u)).andReturn();
        assertError(longUrl, 414, "URI_TOO_LONG", null, null);

        // 成功响应不含 message / msg，失败响应带 requestId
        JsonNode ok = M().readTree(body(mvc.perform(authed(get("/api/v1/terms?scene=BOOKING&lang=en-US"), u))
                .andReturn()));
        assertFalse(ok.has("message"));
        assertFalse(ok.has("msg"));
        assertTrue(ok.get("requestId").asText().startsWith("req_"));
    }

    @Test
    @DisplayName("公共头部与 404：版本逐段比较、Bearer 格式、缺失 token、路径参数类型")
    void headerAndNotFoundBoundaries() throws Exception {
        long u = user();
        long in = checkIn();
        long out = checkOut();

        // h5.10.0.0 按数字段比较应高于 h5.3.0.0，不能被字符串比较误判
        MvcResult high = mvc.perform(post("/api/v1/orders/quotes")
                        .header("Authorization", "Bearer u_" + u)
                        .header("X-Display-Lang", "en-US").header("X-Display-Tz", "Asia/Tokyo")
                        .header("X-Client-Version", "h5.10.0.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteJson("88210031", "55201", in, out, 1, "USD")))
                .andReturn();
        assertEquals(200, high.getResponse().getStatus(), body(high));
        assertEquals("OK", M().readTree(body(high)).get("code").asText());

        MvcResult badBearer = mvc.perform(get("/api/v1/orders/1")
                        .header("Authorization", "Bearer u_abc")
                        .header("X-Display-Lang", "en-US").header("X-Display-Tz", "Asia/Tokyo")
                        .header("X-Client-Version", "h5.3.2.1"))
                .andReturn();
        assertError(badBearer, 401, "UNAUTHORIZED", null, null);

        MvcResult noToken = mvc.perform(get("/api/v1/orders/1")
                        .header("X-Display-Lang", "en-US").header("X-Display-Tz", "Asia/Tokyo")
                        .header("X-Client-Version", "h5.3.2.1"))
                .andReturn();
        assertError(noToken, 401, "UNAUTHORIZED", null, null);

        long owner = user();
        JsonNode created = createData(owner, quoteData(owner).get("quoteId").asText(), "conf-header-1");
        assertError(getRaw("/api/v1/orders/999999999", owner), 404, "ORDER_NOT_FOUND", null, null);
        assertError(getRaw("/api/v1/orders/abc", owner), 404, "ORDER_NOT_FOUND", null, null);

        // 未传 X-Trace-Id 时服务端生成，并回写响应头
        MvcResult detail = mvc.perform(authed(get("/api/v1/orders/" + created.get("orderId").asText()), owner))
                .andReturn();
        assertNotNull(detail.getResponse().getHeader("X-Trace-Id"));
        assertTrue(detail.getResponse().getHeader("X-Trace-Id").startsWith("req_"));

        // scene 默认 BOOKING
        JsonNode defaultScene = data(getJson("/api/v1/terms?lang=en-US", user()));
        assertEquals("BOOKING", defaultScene.get("scene").asText());
    }


    @Test
    @DisplayName("GET /orders 当前用户订单列表：字段、游标分页、状态过滤、跨用户隔离与参数反例")
    void orderListFieldsAndPagination() throws Exception {
        long a = user();
        long b = user();
        String firstId = createData(a, quoteData(a).get("quoteId").asText(), "list-a-1")
                .get("orderId").asText();
        String secondId = createData(a, quoteData(a).get("quoteId").asText(), "list-a-2")
                .get("orderId").asText();
        String otherId = createData(b, quoteData(b).get("quoteId").asText(), "list-b-1")
                .get("orderId").asText();

        // 第一页：limit=1，必须给出下一页游标
        JsonNode page1 = data(getJson("/api/v1/orders?limit=1", a));
        assertEquals(1, page1.get("orders").size(), page1.toString());
        assertTrue(page1.get("hasMore").asBoolean());
        String cursor = page1.get("nextCursor").asText();
        assertFalse(cursor.isBlank());
        JsonNode first = page1.get("orders").get(0);
        assertListOrderFields(first);
        assertEquals(secondId, first.get("orderId").asText()); // id 倒序，最新在前

        // 第二页：不重复、不再有游标
        JsonNode page2 = data(getJson("/api/v1/orders?limit=1&cursor=" + cursor, a));
        assertEquals(1, page2.get("orders").size());
        assertFalse(page2.get("hasMore").asBoolean());
        assertTrue(page2.get("nextCursor").isNull());
        assertEquals(firstId, page2.get("orders").get(0).get("orderId").asText());
        assertListOrderFields(page2.get("orders").get(0));

        // 默认 limit 返回全部自己的订单，且不混入他人订单
        JsonNode all = data(getJson("/api/v1/orders", a));
        assertEquals(2, all.get("orders").size());
        assertFalse(all.get("hasMore").asBoolean());
        for (JsonNode item : all.get("orders")) {
            assertFalse(otherId.equals(item.get("orderId").asText()));
        }
        JsonNode other = data(getJson("/api/v1/orders", b));
        assertEquals(1, other.get("orders").size());
        assertEquals(otherId, other.get("orders").get(0).get("orderId").asText());
        assertEquals(0, data(getJson("/api/v1/orders", user())).get("orders").size());

        // 状态过滤（大小写不敏感）
        assertEquals(2, data(getJson("/api/v1/orders?status=pending_pay", a)).get("orders").size());
        assertEquals(0, data(getJson("/api/v1/orders?status=CANCELLED", a)).get("orders").size());

        // 参数反例：三态与边界
        assertError(getJson("/api/v1/orders?limit=0", a), 400, "INVALID_PARAM", "field", "limit");
        assertError(getJson("/api/v1/orders?limit=101", a), 400, "INVALID_PARAM", "field", "limit");
        assertError(getJson("/api/v1/orders?limit=abc", a), 400, "INVALID_PARAM", "field", "limit");
        assertError(getJson("/api/v1/orders?cursor=!!!", a), 400, "INVALID_PARAM", "field", "cursor");
        assertError(getJson("/api/v1/orders?status=BOGUS", a), 400, "INVALID_PARAM", "field", "status");
    }

    private void assertListOrderFields(JsonNode item) {
        assertEquals(123_456L, item.get("total").get("amount").asLong());
        assertEquals("CNY", item.get("total").get("currency").asText());
        assertEquals(usd(123_456L), item.get("display").get("amount").asLong());
        assertEquals("USD", item.get("display").get("currency").asText());
        assertEquals("fx_001", item.get("display").get("fxRateId").asText());
        assertTrue(item.get("display").get("rate").asDouble() > 0);
        assertTrue(item.get("display").get("lockedAt").asLong() > 0);
        assertEquals("88210031", item.get("hotel").get("hotelId").asText());
        assertEquals("The Peninsula Beijing", item.get("hotel").get("nameEn").asText());
        assertFalse(item.get("hotel").get("nameOriginal").asText().isBlank());
        assertTrue(item.get("stay").get("checkInAt").asLong() > 0);
        assertTrue(item.get("stay").get("checkOutAt").asLong() > item.get("stay").get("checkInAt").asLong());
        assertEquals("Asia/Shanghai", item.get("stay").get("hotelTz").asText());
        assertEquals("PENDING_PAY", item.get("orderStatus").asText());
        assertTrue(item.get("orderNo").asText().startsWith("INB"));
        assertTrue(item.get("createdAt").asLong() > 0);
        assertTrue(item.get("updatedAt").asLong() > 0);
        assertEquals(1, item.get("version").asInt());
        assertFalse(item.has("guests"));          // 列表不返回入住人证件
        assertFalse(item.has("refund"));
        assertFalse(item.has("termsSnapshot"));
    }

    // ---------------------------------------------------------------- helpers

    private long user() { return USERS.incrementAndGet(); }

    private long checkIn() { return System.currentTimeMillis() + 3 * 86_400_000L; }

    private long checkOut() { return checkIn() + 2 * 86_400_000L; }

    private long usd(long cnyMinor) {
        return BigDecimal.valueOf(cnyMinor).divide(new BigDecimal("7.21"), 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    private MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder builder, long userId) {
        return builder.header("Authorization", "Bearer u_" + userId)
                .header("X-Display-Lang", "en-US")
                .header("X-Display-Tz", "America/New_York")
                .header("X-Client-Version", "h5.3.2.1");
    }

    private String quoteJson(String hotelId, String roomTypeId, Long in, Long out, Integer guests, String currency) {
        List<String> parts = new ArrayList<>();
        if (hotelId != null) parts.add("\"hotelId\":\"" + hotelId + "\"");
        if (roomTypeId != null) parts.add("\"roomTypeId\":\"" + roomTypeId + "\"");
        if (in != null) parts.add("\"checkInAt\":" + in);
        if (out != null) parts.add("\"checkOutAt\":" + out);
        if (guests != null) parts.add("\"guestCount\":" + guests);
        if (currency != null) parts.add("\"displayCurrency\":\"" + currency + "\"");
        return "{" + String.join(",", parts) + "}";
    }

    private String createJson(String quoteId, String guestJson, String termsJson, String currency) {
        List<String> parts = new ArrayList<>();
        if (quoteId != null) parts.add("\"quoteId\":\"" + quoteId + "\"");
        if (currency != null) parts.add("\"displayCurrency\":\"" + currency + "\"");
        parts.add("\"guests\":" + (guestJson == null ? "[]" : "[" + guestJson + "]"));
        parts.add("\"contact\":{\"email\":\"john@example.com\",\"phoneIntl\":\"+12125550123\"}");
        if (termsJson != null) parts.add("\"termsAccepted\":" + termsJson);
        return "{" + String.join(",", parts) + "}";
    }

    private String termsJson() { return "{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}"; }

    private String guest(String given, String surname, String docType, String docNo, String nat,
                         String issuing, Long expire) {
        List<String> parts = new ArrayList<>();
        if (given != null) parts.add("\"givenName\":" + given);
        if (surname != null) parts.add("\"surname\":" + surname);
        if (docType != null) parts.add("\"docType\":" + docType);
        if (docNo != null) parts.add("\"docNo\":" + docNo);
        if (nat != null) parts.add("\"nationality\":" + nat);
        if (issuing != null) parts.add("\"issuingCountry\":" + issuing);
        if (expire != null) parts.add("\"docExpireAt\":" + expire);
        parts.add("\"isPrimary\":true");
        return "{" + String.join(",", parts) + "}";
    }

    private MvcResult postQuote(long userId, String json) throws Exception {
        return mvc.perform(authed(post("/api/v1/orders/quotes"), userId)
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private JsonNode quoteData(long userId) throws Exception {
        MvcResult result = postQuote(userId, quoteJson("88210031", "55201", checkIn(), checkOut(), 1, "USD"));
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return M().readTree(body(result)).get("data");
    }

    private MvcResult postCreate(long userId, String key, String json) throws Exception {
        return mvc.perform(authed(post("/api/v1/orders"), userId)
                .header("X-Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private JsonNode createData(long userId, String quoteId, String key) throws Exception {
        MvcResult result = postCreate(userId, key, createJson(quoteId, DEFAULT_GUEST, termsJson(), "USD"));
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return M().readTree(body(result)).get("data");
    }

    private MvcResult getRaw(String path, long userId) throws Exception {
        return mvc.perform(authed(get(path), userId)).andReturn();
    }

    private MvcResult getJson(String path, long userId) throws Exception {
        return getRaw(path, userId);
    }

    private JsonNode data(MvcResult result) throws Exception {
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return M().readTree(body(result)).get("data");
    }

    private MvcResult postCancel(long userId, String orderId, String key, String json) throws Exception {
        return mvc.perform(authed(post("/api/v1/orders/" + orderId + "/cancel"), userId)
                .header("X-Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private MvcResult callback(String json) throws Exception {
        return mvc.perform(post("/api/v1/internal/payments/callback")
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private void assertCallbackFieldError(String json, String field) throws Exception {
        assertError(callback(json), 400, "INVALID_PARAM", "field", field);
    }

    private String payBody(String orderNo, long amount, String payNo, long paidAt) {
        String unsigned = "{\"payNo\":\"" + payNo + "\",\"orderNo\":\"" + orderNo + "\",\"payAmount\":" + amount
                + ",\"currency\":\"CNY\",\"paidAt\":" + paidAt + "}";
        return unsigned.substring(0, unsigned.length() - 1) + ",\"sign\":\""
                + PaySignature.sign(PaySignature.canonical(unsigned), PAY_SECRET) + "\"}";
    }

    private void assertGuestError(long userId, String quoteId, String key, String guestJson, String field)
            throws Exception {
        MvcResult result = postCreate(userId, key, createJson(quoteId, guestJson, termsJson(), "USD"));
        assertError(result, 400, "GUEST_DOC_INVALID", null, null);
        JsonNode params = M().readTree(body(result)).get("params");
        assertEquals(0, params.get("guestIndex").asInt());
        assertEquals("FIELD_INVALID", params.get("reasonCode").asText());
        assertEquals(field, params.get("field").asText());
    }

    private void assertError(MvcResult result, int status, String code, String paramKey, String paramValue)
            throws Exception {
        assertEquals(status, result.getResponse().getStatus(), body(result));
        JsonNode node = M().readTree(body(result));
        assertEquals(code, node.get("code").asText(), body(result));
        assertTrue(node.get("requestId").asText().startsWith("req_"));
        assertFalse(node.has("message"));
        assertFalse(node.has("msg"));
        if (paramKey != null) {
            assertEquals(paramValue, node.get("params").get(paramKey).asText(), body(result));
        }
    }

    private void assertFields(JsonNode node, String... expected) {
        assertNotNull(node, "node is null");
        TreeSet<String> actual = new TreeSet<>();
        node.fieldNames().forEachRemaining(actual::add);
        assertEquals(new TreeSet<>(Arrays.asList(expected)), actual, "字段集合不一致: " + node);
    }

    private void assertMoney(JsonNode node, long amount, String currency) {
        assertTrue(node.get("amount").isIntegralNumber(), "amount 必须是整数最小单位");
        assertEquals(amount, node.get("amount").asLong());
        assertEquals(currency, node.get("currency").asText());
    }

    private List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    /** 后端禁止下发展示文案（§2.3 / §6），只允许 code 与结构化参数。 */
    private void assertNoDisplayCopy(JsonNode node) {
        assertFalse(hasKey(node, "message"), "响应不应包含 message");
        assertFalse(hasKey(node, "msg"), "响应不应包含 msg");
        assertFalse(hasKey(node, "statusText"), "响应不应包含展示文案");
        assertFalse(hasKey(node, "displayText"), "响应不应包含展示文案");
    }

    private boolean hasKey(JsonNode node, String key) {
        if (node == null) return false;
        if (node.isObject()) {
            if (node.has(key)) return true;
            for (JsonNode child : node) if (hasKey(child, key)) return true;
        } else if (node.isArray()) {
            for (JsonNode child : node) if (hasKey(child, key)) return true;
        }
        return false;
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private ObjectMapper M() { return M; }
}
