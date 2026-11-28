package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.Context;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.domain.CancelPolicyEngine;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.domain.OrderStateMachine;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.repository.TradeRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CancelServiceTest {
    private TradeRepository repo;
    private IdempotencyService idem;
    private TransactionTemplate tx;
    private CancelService service;

    @BeforeEach
    void setUp() {
        repo = Mockito.mock(TradeRepository.class);
        idem = Mockito.mock(IdempotencyService.class);
        tx = Mockito.mock(TransactionTemplate.class);
        when(idem.execute(anyString(), anyString(), any())).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(2)).get());
        Mockito.doAnswer(inv -> {
            ((java.util.function.Consumer<org.springframework.transaction.TransactionStatus>) inv.getArgument(0)).accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        when(repo.findPolicy("cp_8821", 3)).thenReturn(policy());
        when(repo.findActiveTermsVersion("BOOKING", "en-US")).thenReturn("cn-2026-11-01");
        when(repo.casOrderStatus(anyLong(), anyString(), anyInt(), anyString(), anyLong())).thenReturn(1);
        Mockito.doAnswer(inv -> {
            Model.Refund r = inv.getArgument(0);
            r.setId(77L);
            return null;
        }).when(repo).insertRefund(any());

        service = new CancelService(repo, idem, new CancelPolicyEngine(), new OrderStateMachine(), tx, "7_15");

        Context ctx = new Context();
        ctx.setUserId(42L);
        ctx.setDisplayLang("en-US");
        ctx.setIdempotencyKey("cancel-key");
        RequestContext.set(ctx);
    }

    @AfterEach
    void tearDown() {
        RequestContext.clear();
    }

    @Test
    void repeatedSubmitOnCancellingOrderCreatesOnlyOneRefund() {
        when(repo.findOrderByIdAndUser(9L, 42L))
                .thenReturn(order("PAID", 0))
                .thenReturn(order("CANCELLING", 1));

        service.cancel(9L, request(56800L));
        BizException second = assertThrows(BizException.class, () -> service.cancel(9L, request(56800L)));

        assertEquals(ErrorCode.REFUND_IN_PROGRESS, second.getErrorCode());
        verify(repo, times(1)).insertRefund(any());
    }

    @Test
    void refundKeepsPayCurrencyAndAmount() {
        when(repo.findOrderByIdAndUser(9L, 42L)).thenReturn(order("CONFIRMED", 2));

        service.cancel(9L, request(56800L));

        ArgumentCaptor<Model.Refund> captor = ArgumentCaptor.forClass(Model.Refund.class);
        verify(repo).insertRefund(captor.capture());
        Model.Refund refund = captor.getValue();
        assertEquals("USD", refund.getPayCurrency());
        assertEquals(9242L, refund.getPayAmountMinor());
        assertEquals(66656L, refund.getRefundCnyMinor());
        assertEquals("ORIGINAL_AMOUNT", refund.getFxMode());
        assertEquals("INIT", refund.getStatus());
        verify(repo).insertOutbox(eq("REFUND"), anyString(), eq("REFUND_REQUESTED"), any(), anyLong());
        verify(repo).insertOutbox(eq("ORDER"), anyString(), eq("INVENTORY_RELEASE"), any(), anyLong());
    }

    @Test
    void penaltyChangedBlocksSubmit() {
        when(repo.findOrderByIdAndUser(9L, 42L)).thenReturn(order("PAID", 0));

        BizException e = assertThrows(BizException.class, () -> service.cancel(9L, request(0L)));

        assertEquals(ErrorCode.PENALTY_CHANGED, e.getErrorCode());
        Model.MoneyAmount newPenalty = (Model.MoneyAmount) e.getParams().get("newPenalty");
        assertEquals(56800L, newPenalty.getAmount());
        verify(repo, never()).insertRefund(any());
    }

    @Test
    void unknownCancelReasonIsRejected() {
        when(repo.findOrderByIdAndUser(9L, 42L)).thenReturn(order("PAID", 0));

        BizException e = assertThrows(BizException.class,
                () -> service.cancel(9L, new Dtos.CancelRequest("BECAUSE", new Dtos.MoneyRequest(56800L, "CNY"), null)));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertEquals("cancelReasonCode", e.getParams().get("field"));
    }

    @Test
    void cancelOnClosedOrderIsStatusConflict() {
        when(repo.findOrderByIdAndUser(9L, 42L)).thenReturn(order("CLOSED", 0));

        BizException e = assertThrows(BizException.class, () -> service.cancel(9L, request(56800L)));

        assertEquals(ErrorCode.ORDER_STATUS_CONFLICT, e.getErrorCode());
        assertEquals("CLOSED", e.getParams().get("currentStatus"));
    }

    private Dtos.CancelRequest request(long expectedPenalty) {
        return new Dtos.CancelRequest("FLIGHT_CHANGED", new Dtos.MoneyRequest(expectedPenalty, "CNY"),
                new Dtos.TermsAccept("cn-2026-11-01", "en-US"));
    }

    private Model.Order order(String status, int version) {
        Model.Order order = new Model.Order();
        order.setId(9L);
        order.setOrderNo("INB1");
        order.setUserId(42L);
        order.setStatus(status);
        order.setVersion(version);
        order.setCheckInAt(1764480000000L);
        order.setTotalAmountMinor(123456L);
        order.setTotalCurrency("CNY");
        order.setPayAmountMinor(17120L);
        order.setPayCurrency("USD");
        order.setDisplayCurrency("USD");
        order.setFxRate(new BigDecimal("7.21"));
        order.setFxRateId("fx_001");
        order.setTermsVersion("cn-2026-11-01");
        order.setCancelPolicyVersion(3);
        order.setQuoteId("q-1");
        return order;
    }

    private Model.CancelPolicy policy() {
        Model.PolicyRule free = new Model.PolicyRule();
        free.setPenaltyType("FREE");
        free.setBeforeHours(48);
        free.setFeeMinor(0L);
        free.setFeeCurrency("CNY");

        Model.PolicyRule fixed = new Model.PolicyRule();
        fixed.setPenaltyType("FIXED");
        fixed.setBeforeHours(0);
        fixed.setFeeMinor(56800L);
        fixed.setFeeCurrency("CNY");

        Model.CancelPolicy policy = new Model.CancelPolicy();
        policy.setPolicyId("cp_8821");
        policy.setVersion(3);
        policy.setDeadlineRule("HOTEL_LOCAL_DAY_18:00");
        policy.setTimezone("Asia/Shanghai");
        policy.setRules(List.of(free, fixed));
        policy.setRulesJson("[{\"penaltyType\":\"FREE\",\"beforeHours\":48,\"feeMinor\":0,\"feeCurrency\":\"CNY\"},"
                + "{\"penaltyType\":\"FIXED\",\"beforeHours\":0,\"feeMinor\":56800,\"feeCurrency\":\"CNY\"}]");
        return policy;
    }
}
