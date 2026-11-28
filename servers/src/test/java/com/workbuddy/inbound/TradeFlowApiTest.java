package com.workbuddy.inbound;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.PaySignature;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TradeFlowApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String PAY_SECRET = "test-pay-secret";

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:trade_flow;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void quoteAndCreateOrderFollowContract() throws Exception {
        JsonNode quote = quote("u_1001");
        assertTrue(quote.get("amounts").get("total").get("amount").asLong() > 0);
        assertTrue(quote.get("cancelPolicy").get("freeCancelDeadlineAt").asLong() > 0);
        assertEquals("Asia/Shanghai", quote.get("hotel").get("timezone").asText());

        JsonNode created = createOrder("u_1001", quote.get("quoteId").asText(), "flow-create-1");
        assertTrue(created.get("orderId").isTextual());
        assertEquals("PENDING_PAY", created.get("orderStatus").asText());

        mockMvc.perform(get("/api/v1/orders/" + created.get("orderId").asText())
                        .header("Authorization", "Bearer u_1001")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1"))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(header().exists("X-Server-Time"))
                .andExpect(jsonPath("$.data.orderStatus").value("PENDING_PAY"))
                .andExpect(jsonPath("$.data.guests[0].docNoMask").value("E12****78"))
                .andExpect(jsonPath("$.data.guests[0].docNo").doesNotExist())
                .andExpect(jsonPath("$.data.refundUnavailable").value(false))
                .andExpect(jsonPath("$.message").doesNotExist());
    }

    @Test
    void sameIdempotencyKeyReturnsSameOrder() throws Exception {
        String quoteId = quote("u_1002").get("quoteId").asText();

        JsonNode first = createOrder("u_1002", quoteId, "flow-create-2");
        JsonNode second = createOrder("u_1002", quoteId, "flow-create-2");

        assertEquals(first.get("orderId").asText(), second.get("orderId").asText());
    }

    @Test
    void versionBelowMinimumIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/orders/quotes")
                        .header("Authorization", "Bearer u_1003")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.2.9.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"))
                .andExpect(jsonPath("$.params.field").value("X-Client-Version"));
    }

    @Test
    void missingDisplayTimezoneIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/orders/quotes")
                        .header("Authorization", "Bearer u_1004")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Client-Version", "h5.3.2.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"))
                .andExpect(jsonPath("$.params.field").value("X-Display-Tz"));
    }

    @Test
    void otherUsersOrderIsForbidden() throws Exception {
        String quoteId = quote("u_1005").get("quoteId").asText();
        JsonNode created = createOrder("u_1005", quoteId, "flow-create-5");

        mockMvc.perform(get("/api/v1/orders/" + created.get("orderId").asText())
                        .header("Authorization", "Bearer u_9999")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void repeatedPayCallbackIsIdempotent() throws Exception {
        JsonNode created = createOrder("u_1007", quote("u_1007").get("quoteId").asText(), "flow-create-7");
        String body = payBody(created.get("orderNo").asText(), 123456L, "pay-7");

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/internal/payments/callback")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("OK"));
        }

        mockMvc.perform(get("/api/v1/orders/" + created.get("orderId").asText())
                        .header("Authorization", "Bearer u_1007")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1"))
                .andExpect(jsonPath("$.data.orderStatus").value("PAID"))
                .andExpect(jsonPath("$.data.timeline[?(@.eventCode=='PAY_SUCCEEDED')]").exists());
    }

    @Test
    void payCallbackWithWrongAmountIsRejected() throws Exception {
        JsonNode created = createOrder("u_1008", quote("u_1008").get("quoteId").asText(), "flow-create-8");

        mockMvc.perform(post("/api/v1/internal/payments/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payBody(created.get("orderNo").asText(), 1L, "pay-8")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AMOUNT_MISMATCH"));
    }

    @Test
    void cancelPreviewAndSubmitProduceRefund() throws Exception {
        JsonNode created = createOrder("u_1006", quote("u_1006").get("quoteId").asText(), "flow-create-6");
        String orderId = created.get("orderId").asText();
        String orderNo = created.get("orderNo").asText();

        mockMvc.perform(post("/api/v1/internal/payments/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payBody(orderNo, 123456L, "pay-6")))
                .andExpect(status().isOk());

        MvcResult preview = mockMvc.perform(get("/api/v1/orders/" + orderId + "/cancel-preview")
                        .header("Authorization", "Bearer u_1006")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.penalty.currency").value("CNY"))
                .andExpect(jsonPath("$.data.fxMode").value("ORIGINAL_AMOUNT"))
                .andExpect(jsonPath("$.data.refundEtaWorkdays").value("7_15"))
                .andReturn();
        long penalty = MAPPER.readTree(preview.getResponse().getContentAsString())
                .get("data").get("penalty").get("amount").asLong();

        String cancelBody = "{\"cancelReasonCode\":\"FLIGHT_CHANGED\",\"expectedPenalty\":{\"amount\":" + penalty
                + ",\"currency\":\"CNY\"},\"termsAccepted\":{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}}";

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/cancel")
                        .header("Authorization", "Bearer u_1006")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1")
                        .header("X-Idempotency-Key", "flow-cancel-6")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("CANCELLING"))
                .andExpect(jsonPath("$.data.refundStatus").value("INIT"))
                .andExpect(jsonPath("$.data.refundId").isString());

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/cancel")
                        .header("Authorization", "Bearer u_1006")
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1")
                        .header("X-Idempotency-Key", "flow-cancel-6-second")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_IN_PROGRESS"));
    }

    private JsonNode quote(String userId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/orders/quotes")
                        .header("Authorization", "Bearer " + userId)
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andReturn();
        return MAPPER.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private JsonNode createOrder(String userId, String quoteId, String idempotencyKey) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + userId)
                        .header("X-Display-Lang", "en-US")
                        .header("X-Display-Tz", "America/New_York")
                        .header("X-Client-Version", "h5.3.2.1")
                        .header("X-Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(quoteId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andReturn();
        return MAPPER.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private String payBody(String orderNo, long amount, String payNo) {
        String unsigned = "{\"payNo\":\"" + payNo + "\",\"orderNo\":\"" + orderNo + "\",\"payAmount\":" + amount
                + ",\"currency\":\"CNY\",\"paidAt\":" + System.currentTimeMillis() + "}";
        return unsigned.substring(0, unsigned.length() - 1) + ",\"sign\":\""
                + PaySignature.sign(PaySignature.canonical(unsigned), PAY_SECRET) + "\"}";
    }

    private String quoteBody() {
        long checkIn = System.currentTimeMillis() + 3 * 86_400_000L;
        long checkOut = checkIn + 2 * 86_400_000L;
        return "{\"hotelId\":\"88210031\",\"roomTypeId\":\"55201\",\"checkInAt\":" + checkIn
                + ",\"checkOutAt\":" + checkOut + ",\"guestCount\":1,\"displayCurrency\":\"USD\"}";
    }

    private String createBody(String quoteId) {
        return "{\"quoteId\":\"" + quoteId + "\",\"displayCurrency\":\"USD\","
                + "\"guests\":[{\"givenName\":\"John\",\"surname\":\"Smith\",\"docType\":\"PASSPORT\","
                + "\"docNo\":\"E12345678\",\"nationality\":\"US\",\"issuingCountry\":\"US\","
                + "\"docExpireAt\":1827936000000,\"isPrimary\":true}],"
                + "\"contact\":{\"email\":\"john@example.com\",\"phoneIntl\":\"+12125550123\"},"
                + "\"termsAccepted\":{\"version\":\"cn-2026-11-01\",\"lang\":\"en-US\"}}";
    }
}
