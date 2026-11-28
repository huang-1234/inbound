package com.workbuddy.inbound.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.gateway.Gateways;
import com.workbuddy.inbound.gateway.MessagePublisher;
import com.workbuddy.inbound.repository.TradeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class OutboxProcessor {
    private static final Logger log = LoggerFactory.getLogger(OutboxProcessor.class);
    private static final int MAX_ATTEMPTS = 3;

    private final TradeRepository repo;
    private final Gateways.InventoryGateway inventory;
    private final Gateways.RefundGateway refundGateway;
    private final Gateways.PoliceRegistrationGateway policeGateway;
    private final MessagePublisher publisher;
    private final ObjectMapper mapper = new ObjectMapper();
    private final long idemTimeoutMs;

    public OutboxProcessor(TradeRepository repo,
                           Gateways.InventoryGateway inventory,
                           Gateways.RefundGateway refundGateway,
                           Gateways.PoliceRegistrationGateway policeGateway,
                           MessagePublisher publisher,
                           @Value("${app.idempotency-processing-timeout-seconds:30}") long idemTimeoutSeconds) {
        this.repo = repo;
        this.inventory = inventory;
        this.refundGateway = refundGateway;
        this.policeGateway = policeGateway;
        this.publisher = publisher;
        this.idemTimeoutMs = idemTimeoutSeconds * 1000L;
    }

    @Scheduled(initialDelay = 2000, fixedDelay = 1000)
    public void drain() {
        List<Map<String, Object>> events = repo.findPendingOutbox(20);
        for (Map<String, Object> event : events) {
            long id = ((Number) event.get("id")).longValue();
            int attempts = ((Number) event.get("attempts")).intValue();
            String type = String.valueOf(event.get("event_type"));
            try {
                Map<String, Object> payload = mapper.readValue(String.valueOf(event.get("payload_json")),
                        new TypeReference<Map<String, Object>>() {});
                switch (type) {
                    case "ORDER_CREATED" -> publisher.publish(type, String.valueOf(event.get("payload_json")));
                    case "ORDER_PAID" -> handleOrderPaid(payload);
                    case "REFUND_REQUESTED" -> handleRefund(payload, attempts);
                    case "INVENTORY_RELEASE" -> handleInventoryRelease(payload);
                    case "POLICE_REGISTRATION" -> handlePolice(payload);
                    default -> log.warn("unknown outbox event type={}", type);
                }
                repo.markOutboxSent(id, System.currentTimeMillis());
            } catch (Exception e) {
                repo.bumpOutboxAttempt(id);
                // 最多重试 3 次后进死信，不无限静默重试（方案 §4.1）。
                if (attempts + 1 >= MAX_ATTEMPTS) {
                    repo.markOutboxDead(id);
                    log.error("outbox event dead id={} type={} attempts={}", id, type, attempts + 1, e);
                } else {
                    log.error("outbox event failed id={} type={} attempts={}", id, type, attempts + 1, e);
                }
            }
        }
    }

    private void handleOrderPaid(Map<String, Object> p) {
        String orderNo = String.valueOf(p.get("orderNo"));
        Model.Order order = repo.findOrderByNo(orderNo);
        if (order == null || !"PAID".equals(order.getStatus())) return;
        long at = System.currentTimeMillis();
        repo.markConfirmed(order.getId(), at);
        repo.insertOrderEvent(order.getId(), "HOTEL_CONFIRMED", at);
        repo.insertOutbox("ORDER", orderNo, "POLICE_REGISTRATION", Map.of("orderNo", orderNo), at);
    }

    /** 退款：INIT → PROCESSING → SUCCESS | FAILED；订单 CANCELLING → CANCELLED | REFUND_FAILED。 */
    private void handleRefund(Map<String, Object> p, int attempts) {
        long refundId = Long.parseLong(String.valueOf(p.get("refundId")));
        Model.Refund refund = repo.findRefundById(refundId);
        if (refund == null || "SUCCESS".equals(refund.getStatus()) || "FAILED".equals(refund.getStatus())) return;

        long at = System.currentTimeMillis();
        if ("INIT".equals(refund.getStatus())) {
            int rows = repo.casRefundStatus(refundId, "INIT", refund.getVersion(), "PROCESSING", at);
            if (rows == 0) return;
            repo.insertRefundEvent(refundId, "REFUND_ACCEPTED", at);
            refund = repo.findRefundById(refundId);
        }
        if (!"PROCESSING".equals(refund.getStatus())) return;

        boolean accepted = refundGateway.request(refund.getRefundNo(), refund.getPayAmountMinor(),
                refund.getPayCurrency());
        if (!accepted) {
            if (attempts + 1 >= MAX_ATTEMPTS) {
                markRefundFailed(refund, at);
            }
            throw new IllegalStateException("refund gateway rejected refundNo=" + refund.getRefundNo());
        }

        int rows = repo.casRefundStatus(refundId, "PROCESSING", refund.getVersion(), "SUCCESS", at);
        if (rows == 0) return;
        repo.insertRefundEvent(refundId, "REFUND_SUCCEEDED", at);
        settleOrder(refund.getOrderId(), "CANCELLED", "ORDER_CANCELLED", at);
    }

    private void markRefundFailed(Model.Refund refund, long at) {
        int rows = repo.casRefundStatus(refund.getId(), "PROCESSING", refund.getVersion(), "FAILED", at);
        if (rows == 0) return;
        repo.insertRefundEvent(refund.getId(), "REFUND_FAILED", at);
        settleOrder(refund.getOrderId(), "REFUND_FAILED", "REFUND_FAILED", at);
        log.error("refund failed, manual intervention required refundNo={} orderId={}",
                refund.getRefundNo(), refund.getOrderId());
    }

    private void settleOrder(long orderId, String toStatus, String eventCode, long at) {
        Model.Order order = repo.findOrderById(orderId);
        if (order == null || !"CANCELLING".equals(order.getStatus())) return;
        int rows = repo.casOrderStatus(orderId, "CANCELLING", order.getVersion(), toStatus, at);
        if (rows > 0) repo.insertOrderEvent(orderId, eventCode, at);
    }

    private void handleInventoryRelease(Map<String, Object> p) {
        String quoteId = String.valueOf(p.get("quoteId"));
        Model.Quote quote = repo.findQuote(quoteId);
        if (quote != null) inventory.release(quote.getHoldToken());
    }

    private void handlePolice(Map<String, Object> p) {
        String orderNo = String.valueOf(p.get("orderNo"));
        Model.Order order = repo.findOrderByNo(orderNo);
        if (order == null) return;
        policeGateway.register(order, repo.findGuests(order.getId()));
    }

    @Scheduled(fixedDelay = 60000)
    public void cleanupIdempotency() {
        long before = System.currentTimeMillis() - idemTimeoutMs;
        for (Map<String, Object> row : repo.findStaleProcessing(before)) {
            String scope = String.valueOf(row.get("scope"));
            long userId = ((Number) row.get("user_id")).longValue();
            String key = String.valueOf(row.get("idempotency_key"));
            repo.failIdem(scope, userId, key);
        }
    }
}
