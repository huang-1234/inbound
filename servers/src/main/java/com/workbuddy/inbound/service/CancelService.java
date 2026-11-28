package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.Ids;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.domain.CancelPolicyEngine;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.domain.OrderStateMachine;
import com.workbuddy.inbound.domain.OrderStatus;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

@Service
public class CancelService {
    private static final Set<String> REASONS =
            Set.of("PLAN_CHANGED", "FLIGHT_CHANGED", "BOOKED_ELSEWHERE", "PRICE_ISSUE", "OTHER");

    private final TradeRepository repo;
    private final IdempotencyService idem;
    private final CancelPolicyEngine engine;
    private final OrderStateMachine stateMachine;
    private final TransactionTemplate tx;
    private final String refundEtaCode;

    public CancelService(TradeRepository repo, IdempotencyService idem, CancelPolicyEngine engine,
                         OrderStateMachine stateMachine, TransactionTemplate tx,
                         @Value("${app.refund-eta-code:7_15}") String refundEtaCode) {
        this.repo = repo;
        this.idem = idem;
        this.engine = engine;
        this.stateMachine = stateMachine;
        this.tx = tx;
        this.refundEtaCode = refundEtaCode;
    }

    public Map<String, Object> preview(long orderId, long userId) {
        Model.Order order = repo.findOrderByIdAndUser(orderId, userId);
        Model.CancelPreview p = buildPreview(order);
        Map<String, Object> data = previewMap(order, p);
        data.put("isFreeCancel", p.isFreeCancel());
        return data;
    }

    private Model.CancelPreview buildPreview(Model.Order order) {
        Model.CancelPolicy policy = loadPolicy(order);
        return engine.preview(policy, order, System.currentTimeMillis());
    }

    private Model.CancelPolicy loadPolicy(Model.Order order) {
        Model.CancelPolicy p = repo.findPolicy("cp_8821", order.getCancelPolicyVersion());
        if (p == null) throw new BizException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        p.setRules(engine.parseRules(p.getRulesJson()));
        return p;
    }

    public Map<String, Object> cancel(long orderId, Dtos.CancelRequest req) {
        Common.Context ctx = RequestContext.get();
        String hash = IdempotencyService.hash(req.toString() + "|" + orderId + "|" + ctx.getUserId());
        return idem.execute("ORDER_CANCEL", hash, () -> doCancel(orderId, req, ctx));
    }

    private Map<String, Object> doCancel(long orderId, Dtos.CancelRequest req, Common.Context ctx) {
        long now = System.currentTimeMillis();
        if (req.cancelReasonCode() == null || !REASONS.contains(req.cancelReasonCode())) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "cancelReasonCode");
        }
        Model.Order order = repo.findOrderByIdAndUser(orderId, ctx.getUserId());
        OrderStatus current;
        try { current = OrderStatus.valueOf(order.getStatus()); }
        catch (RuntimeException e) { throw new BizException(ErrorCode.ORDER_STATUS_CONFLICT); }
        if (!current.canTransitionTo(OrderStatus.CANCELLING)) {
            if (current == OrderStatus.CANCELLING || current == OrderStatus.CANCELLED) {
                throw new BizException(ErrorCode.REFUND_IN_PROGRESS);
            }
            throw BizException.of(ErrorCode.ORDER_STATUS_CONFLICT, "currentStatus", order.getStatus());
        }

        Model.CancelPreview p = buildPreview(order);
        if (req.expectedPenalty() == null) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "expectedPenalty");
        }
        long expected = req.expectedPenalty().amount() == null ? -1L : req.expectedPenalty().amount();
        if (expected != p.getPenaltyMinor()) {
            Map<String, Object> params = new HashMap<>();
            params.put("newPenalty", new Model.MoneyAmount(p.getPenaltyMinor(), "CNY"));
            throw new BizException(ErrorCode.PENALTY_CHANGED, params);
        }

        if (req.termsAccepted() != null) {
            String active = repo.findActiveTermsVersion("BOOKING", req.termsAccepted().lang());
            if (active == null || !active.equals(req.termsAccepted().version())) {
                Map<String, Object> params = new HashMap<>();
                params.put("currentVersion", active == null ? "" : active);
                throw new BizException(ErrorCode.TERMS_VERSION_EXPIRED, params);
            }
        }

        Model.Refund refund = new Model.Refund();
        refund.setRefundNo(Ids.refundNo(now));
        refund.setOrderId(order.getId());
        refund.setUserId(ctx.getUserId());
        refund.setStatus("INIT");
        refund.setVersion(0);
        refund.setPenaltyMinor(p.getPenaltyMinor());
        refund.setRefundCnyMinor(p.getRefundCnyMinor());
        refund.setRefundDisplayMinor(p.getRefundDisplayMinor());
        refund.setDisplayCurrency(order.getDisplayCurrency());
        refund.setPayAmountMinor(p.getRefundPayMinor());
        refund.setPayCurrency(order.getPayCurrency());
        refund.setFxRateId(order.getFxRateId());
        refund.setFxMode("ORIGINAL_AMOUNT");
        refund.setCancelReasonCode(req.cancelReasonCode());
        refund.setRequestedAt(now);
        refund.setUpdatedAt(now);

        tx.executeWithoutResult(status -> {
            int rows = repo.casOrderStatus(order.getId(), current.name(), order.getVersion(),
                    OrderStatus.CANCELLING.name(), now);
            if (rows == 0) throw new BizException(ErrorCode.ORDER_STATUS_CONFLICT);
            stateMachine.transition(order, current, OrderStatus.CANCELLING, "CANCEL_REQUESTED", now);
            repo.insertRefund(refund);
            repo.insertSnapshot(order.getId(), "CANCEL", snapshot(refund, p), ctx.getDisplayLang(),
                    order.getTermsVersion(), now);
            repo.insertOrderEvent(order.getId(), "CANCEL_REQUESTED", now);
            repo.insertRefundEvent(refund.getId(), "REFUND_REQUESTED", now);
            repo.insertOutbox("REFUND", refund.getRefundNo(), "REFUND_REQUESTED",
                    Map.of("refundId", String.valueOf(refund.getId()), "orderId", String.valueOf(order.getId())), now);
            repo.insertOutbox("ORDER", order.getOrderNo(), "INVENTORY_RELEASE",
                    Map.of("quoteId", order.getQuoteId()), now);
        });

        // 响应字段严格对齐契约 §5.5；试算专属字段（calculatedAt / isFreeCancel 等）不在执行取消响应里。
        Map<String, Object> data = new HashMap<>();
        data.put("orderId", String.valueOf(order.getId()));
        data.put("orderStatus", OrderStatus.CANCELLING.name());
        data.put("refundId", String.valueOf(refund.getId()));
        data.put("refundNo", refund.getRefundNo());
        data.put("refundStatus", refund.getStatus());
        Map<String, Object> penalty = new HashMap<>();
        penalty.put("amount", p.getPenaltyMinor());
        penalty.put("currency", "CNY");
        data.put("penalty", penalty);
        data.put("refundCny", new Model.MoneyAmount(p.getRefundCnyMinor(), "CNY"));
        Model.MoneyAmount display = new Model.MoneyAmount(p.getRefundDisplayMinor(), order.getDisplayCurrency());
        display.setFxRateId(p.getFxRateId());
        data.put("refundDisplay", display);
        data.put("fxMode", p.getFxMode());
        data.put("refundEtaWorkdays", refundEtaCode);
        data.put("requestedAt", now);
        data.put("serverTime", now);
        return data;
    }

    private Map<String, Object> previewMap(Model.Order order, Model.CancelPreview p) {
        Map<String, Object> data = new HashMap<>();
        data.put("orderId", String.valueOf(order.getId()));
        data.put("calculatedAt", p.getCalculatedAt());
        data.put("freeCancelDeadlineAt", p.getFreeCancelDeadlineAt());
        Map<String, Object> penalty = new HashMap<>();
        penalty.put("amount", p.getPenaltyMinor());
        penalty.put("currency", "CNY");
        penalty.put("penaltyType", p.getPenaltyType());
        data.put("penalty", penalty);
        data.put("refundCny", new Model.MoneyAmount(p.getRefundCnyMinor(), "CNY"));
        Model.MoneyAmount display = new Model.MoneyAmount(p.getRefundDisplayMinor(), order.getDisplayCurrency());
        display.setFxRateId(p.getFxRateId());
        data.put("refundDisplay", display);
        data.put("fxMode", p.getFxMode());
        data.put("refundEtaWorkdays", refundEtaCode);
        data.put("termsVersion", order.getTermsVersion());
        data.put("policyVersion", p.getPolicyVersion());
        return data;
    }

    private Map<String, Object> snapshot(Model.Refund r, Model.CancelPreview p) {
        Map<String, Object> m = new HashMap<>();
        m.put("refundNo", r.getRefundNo());
        m.put("penaltyMinor", r.getPenaltyMinor());
        m.put("refundCnyMinor", r.getRefundCnyMinor());
        m.put("refundPayMinor", r.getPayAmountMinor());
        m.put("payCurrency", r.getPayCurrency());
        m.put("fxMode", r.getFxMode());
        m.put("fxRateId", r.getFxRateId());
        m.put("policyVersion", p.getPolicyVersion());
        m.put("deadlineRule", p.getDeadlineRule());
        return m;
    }
}
