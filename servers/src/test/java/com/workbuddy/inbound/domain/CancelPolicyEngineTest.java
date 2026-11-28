package com.workbuddy.inbound.domain;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CancelPolicyEngineTest {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private final CancelPolicyEngine engine = new CancelPolicyEngine();

    @Test
    void transitionToPendingPayMovesVersion() {
        Model.Order order = new Model.Order();
        order.setStatus(OrderStatus.CREATED.name());
        order.setVersion(0);
        OrderStateMachine machine = new OrderStateMachine();

        machine.transition(order, OrderStatus.CREATED, OrderStatus.PENDING_PAY, "PAY_PREPARED", 100L);

        assertEquals(OrderStatus.PENDING_PAY.name(), order.getStatus());
        assertEquals(1, order.getVersion());
        assertEquals(100L, order.getUpdatedAt());
    }

    @Test
    void illegalTransitionThrowsStatusConflict() {
        Model.Order order = new Model.Order();
        order.setStatus(OrderStatus.CANCELLED.name());
        OrderStateMachine machine = new OrderStateMachine();

        BizException e = assertThrows(BizException.class,
                () -> machine.transition(order, OrderStatus.CANCELLED, OrderStatus.CANCELLING, "CANCEL", 1L));
        assertEquals(ErrorCode.ORDER_STATUS_CONFLICT, e.getErrorCode());
        assertEquals(OrderStatus.CANCELLED.name(), e.getParams().get("currentStatus"));
    }

    @Test
    void deadlineRuleWinsOverBeforeHours() {
        Model.CancelPolicy policy = policy(56800L);
        long checkInAt = LocalDateTime.of(2026, 12, 1, 15, 0).atZone(SHANGHAI).toInstant().toEpochMilli();

        long deadline = engine.deadlineAt(policy, checkInAt);

        long expected = LocalDateTime.of(2026, 12, 1, 18, 0).atZone(SHANGHAI).toInstant().toEpochMilli();
        assertEquals(expected, deadline);
    }

    @Test
    void unparsableRulesFallBackToStrictestPenalty() {
        Model.CancelPolicy policy = policy(0L);
        policy.setRules(engine.parseRules("{not-a-json}"));
        Model.Order order = order(1006L, 101L, new BigDecimal("10"));

        Model.CancelPreview preview = engine.preview(policy, order, Long.MAX_VALUE);

        assertFalse(preview.isFreeCancel());
        assertEquals(1006L, preview.getPenaltyMinor());
        assertEquals(0L, preview.getRefundCnyMinor());
        assertEquals(0L, preview.getRefundPayMinor());
    }

    @Test
    void freeCancelWindowUsesHotelLocalDeadline() {
        Model.CancelPolicy policy = policy(56800L);
        Model.Order order = order(123456L, 17120L, new BigDecimal("7.21"));
        long before = order.getCheckInAt() - 3600_000L;

        Model.CancelPreview preview = engine.preview(policy, order, before);

        assertTrue(preview.isFreeCancel());
        assertEquals(0L, preview.getPenaltyMinor());
        assertEquals(17120L, preview.getRefundPayMinor());
        assertEquals(123456L, preview.getRefundCnyMinor());
    }

    /** 退款额先折算罚金再从实付额扣减，与「先算 CNY 退款额再折算」在舍入上会差 1 分。 */
    @Test
    void refundIsComputedInPayCurrencyAfterPenaltyConversion() {
        Model.CancelPolicy policy = policy(504L);
        Model.Order order = order(1006L, 101L, new BigDecimal("10"));

        Model.CancelPreview preview = engine.preview(policy, order, Long.MAX_VALUE);

        assertEquals(504L, preview.getPenaltyMinor());
        assertEquals(51L, preview.getRefundPayMinor());
        assertEquals(502L, preview.getRefundCnyMinor());
    }

    @Test
    void missingDeadlineRuleUsesBeforeHoursFallback() {
        Model.CancelPolicy policy = policy(56800L);
        policy.setDeadlineRule("UNKNOWN_RULE");
        policy.getRules().get(0).setBeforeHours(48);
        long checkInAt = LocalDateTime.of(2026, 12, 1, 15, 0).atZone(SHANGHAI).toInstant().toEpochMilli();

        assertEquals(checkInAt - 48 * 3600_000L, engine.deadlineAt(policy, checkInAt));
    }

    private Model.CancelPolicy policy(long fixedFeeMinor) {
        Model.PolicyRule free = new Model.PolicyRule();
        free.setPenaltyType("FREE");
        free.setBeforeHours(48);
        free.setFeeMinor(0L);
        free.setFeeCurrency("CNY");

        Model.PolicyRule fixed = new Model.PolicyRule();
        fixed.setPenaltyType("FIXED");
        fixed.setBeforeHours(0);
        fixed.setFeeMinor(fixedFeeMinor);
        fixed.setFeeCurrency("CNY");

        List<Model.PolicyRule> rules = new ArrayList<>();
        rules.add(free);
        rules.add(fixed);

        Model.CancelPolicy policy = new Model.CancelPolicy();
        policy.setPolicyId("cp_8821");
        policy.setVersion(3);
        policy.setDeadlineRule("HOTEL_LOCAL_DAY_18:00");
        policy.setTimezone("Asia/Shanghai");
        policy.setRules(rules);
        return policy;
    }

    private Model.Order order(long totalMinor, long payAmountMinor, BigDecimal rate) {
        Model.Order order = new Model.Order();
        order.setId(1L);
        order.setCheckInAt(LocalDateTime.of(2026, 12, 1, 15, 0).atZone(SHANGHAI).toInstant().toEpochMilli());
        order.setTotalAmountMinor(totalMinor);
        order.setTotalCurrency("CNY");
        order.setPayAmountMinor(payAmountMinor);
        order.setPayCurrency("USD");
        order.setDisplayCurrency("USD");
        order.setFxRate(rate);
        order.setFxRateId("fx_001");
        return order;
    }
}
