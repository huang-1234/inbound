package com.workbuddy.inbound.service;

import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

@Service
public class RefundService {
    private final TradeRepository repo;
    private final String refundEtaCode;

    public RefundService(TradeRepository repo, @Value("${app.refund-eta-code:7_15}") String refundEtaCode) {
        this.repo = repo;
        this.refundEtaCode = refundEtaCode;
    }

    public Model.Refund refund(long refundId, long userId) {
        return repo.findRefundByIdAndUser(refundId, userId);
    }

    public Map<String, Object> progress(Model.Refund r) {
        Map<String, Object> data = new HashMap<>();
        data.put("refundId", String.valueOf(r.getId()));
        data.put("refundNo", r.getRefundNo());
        data.put("orderId", String.valueOf(r.getOrderId()));
        data.put("refundStatus", r.getStatus());
        data.put("refundCny", new Model.MoneyAmount(r.getRefundCnyMinor(), "CNY"));
        Model.MoneyAmount display = new Model.MoneyAmount(r.getRefundDisplayMinor(), r.getDisplayCurrency());
        display.setFxRateId(r.getFxRateId());
        data.put("refundDisplay", display);
        data.put("fxMode", r.getFxMode());
        data.put("refundEtaWorkdays", refundEtaCode);
        data.put("events", repo.findRefundEvents(r.getId()));
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }

    public String etag(Model.Refund r) {
        return "W/\"" + r.getUpdatedAt() + "-" + r.getVersion() + "\"";
    }
}
