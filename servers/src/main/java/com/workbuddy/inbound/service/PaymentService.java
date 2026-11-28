package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.TradeMetrics;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.gateway.Gateways;
import com.workbuddy.inbound.repository.TradeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.Map;

@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final TradeRepository repo;
    private final Gateways.PaymentGateway payment;
    private final TransactionTemplate tx;
    private final TradeMetrics metrics;
    private final String secret;

    public PaymentService(TradeRepository repo, Gateways.PaymentGateway payment, TransactionTemplate tx,
                          TradeMetrics metrics,
                          @Value("${app.pay-sign-secret:dev-pay-secret}") String secret) {
        this.repo = repo;
        this.payment = payment;
        this.tx = tx;
        this.metrics = metrics;
        this.secret = secret;
    }

    /** 验签 → 幂等（pay_no 唯一）→ 金额比对 → 状态机 CAS；重复与乱序回调一律返回成功。 */
    public Map<String, Object> callback(Dtos.PayCallbackRequest req, String rawBody) {
        try {
            return doCallback(req, rawBody);
        } catch (BizException e) {
            metrics.payCallback("fail", e.getErrorCode().getCode());
            throw e;
        }
    }

    private Map<String, Object> doCallback(Dtos.PayCallbackRequest req, String rawBody) {
        requireText(req.payNo(), "payNo");
        requireText(req.orderNo(), "orderNo");
        requireText(req.currency(), "currency");
        requireText(req.sign(), "sign");
        if (req.payAmount() == null) throw BizException.of(ErrorCode.INVALID_PARAM, "field", "payAmount");
        if (req.paidAt() == null) throw BizException.of(ErrorCode.INVALID_PARAM, "field", "paidAt");

        if (!payment.verifySign(rawBody, req.sign(), secret)) throw new BizException(ErrorCode.UNAUTHORIZED);
        if (repo.findPayment(req.payNo()) != null) {
            metrics.payCallback("duplicate", "none");
            return ok();
        }

        Model.Order order = repo.findOrderByNo(req.orderNo());
        if (order == null) throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        if (order.getTotalAmountMinor() != req.payAmount() || !order.getTotalCurrency().equals(req.currency())) {
            throw new BizException(ErrorCode.AMOUNT_MISMATCH);
        }

        long paidAt = req.paidAt() == null ? System.currentTimeMillis() : req.paidAt();
        Boolean applied = tx.execute(status -> {
            int rows = repo.casOrderPaid(order.getId(), order.getVersion(), paidAt);
            if (rows == 0) return false;
            repo.insertPayment(req.payNo(), req.orderNo(), req.payAmount(), req.currency(), paidAt, rawBody);
            repo.insertOrderEvent(order.getId(), "PAY_SUCCEEDED", paidAt);
            repo.insertOutbox("ORDER", order.getOrderNo(), "ORDER_PAID",
                    Map.of("orderNo", order.getOrderNo()), paidAt);
            return true;
        });
        if (!Boolean.TRUE.equals(applied)) {
            log.warn("payment callback stale orderNo={} payNo={} status={}", req.orderNo(), req.payNo(), order.getStatus());
            metrics.payCallback("duplicate", "ORDER_STATUS_CONFLICT");
            return ok();
        }
        metrics.payCallback("ok", "none");
        return ok();
    }

    public Map<String, Object> payResult(long orderId, long userId) {
        Model.Order order = repo.findOrderByIdAndUser(orderId, userId);
        Map<String, Object> data = new HashMap<>();
        data.put("orderId", String.valueOf(order.getId()));
        data.put("orderStatus", order.getStatus());
        data.put("paidAt", order.getPaidAt());
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }

    private Map<String, Object> ok() {
        Map<String, Object> m = new HashMap<>();
        m.put("code", "OK");
        return m;
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) throw BizException.of(ErrorCode.INVALID_PARAM, "field", field);
    }
}
