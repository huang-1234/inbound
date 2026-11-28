package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.TradeMetrics;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.gateway.Gateways;
import com.workbuddy.inbound.repository.TradeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentServiceTest {
    private TradeRepository repo;
    private Gateways.PaymentGateway gateway;
    private TransactionTemplate tx;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        repo = Mockito.mock(TradeRepository.class);
        gateway = Mockito.mock(Gateways.PaymentGateway.class);
        tx = Mockito.mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
        when(gateway.verifySign(anyString(), anyString(), anyString())).thenReturn(true);
        service = new PaymentService(repo, gateway, tx,
                new TradeMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()), "secret");
    }

    @Test
    void duplicateCallbackDoesNotTouchState() {
        when(repo.findPayment("pay-1")).thenReturn(Map.of("pay_no", "pay-1"));

        Map<String, Object> result = service.callback(request(123456L), "{}");

        assertEquals("OK", result.get("code"));
        verify(repo, never()).casOrderPaid(anyLong(), anyInt(), anyLong());
    }

    @Test
    void successfulCallbackMovesStatusWithCas() {
        when(repo.findPayment("pay-1")).thenReturn(null);
        Model.Order order = order("PENDING_PAY", 3);
        when(repo.findOrderByNo("INB1")).thenReturn(order);
        when(repo.casOrderPaid(9L, 3, 1000L)).thenReturn(1);

        Map<String, Object> result = service.callback(request(123456L), "{}");

        assertEquals("OK", result.get("code"));
        verify(repo).insertPayment("pay-1", "INB1", 123456L, "CNY", 1000L, "{}");
        verify(repo).insertOutbox(eq("ORDER"), eq("INB1"), eq("ORDER_PAID"), any(), eq(1000L));
    }

    @Test
    void staleCallbackIsAcceptedWithoutWritingPayment() {
        when(repo.findPayment("pay-1")).thenReturn(null);
        when(repo.findOrderByNo("INB1")).thenReturn(order("PENDING_PAY", 4));
        when(repo.casOrderPaid(9L, 4, 1000L)).thenReturn(0);

        Map<String, Object> result = service.callback(request(123456L), "{}");

        assertEquals("OK", result.get("code"));
        verify(repo, never()).insertPayment(anyString(), anyString(), anyLong(), anyString(), anyLong(), anyString());
    }

    @Test
    void amountMismatchIsRejected() {
        when(repo.findPayment("pay-1")).thenReturn(null);
        when(repo.findOrderByNo("INB1")).thenReturn(order("PENDING_PAY", 0));

        BizException e = assertThrows(BizException.class, () -> service.callback(request(999L), "{}"));

        assertEquals(ErrorCode.AMOUNT_MISMATCH, e.getErrorCode());
    }

    @Test
    void invalidSignatureIsRejected() {
        when(gateway.verifySign(anyString(), anyString(), anyString())).thenReturn(false);

        BizException e = assertThrows(BizException.class, () -> service.callback(request(123456L), "{}"));

        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    private Dtos.PayCallbackRequest request(long amount) {
        return new Dtos.PayCallbackRequest("pay-1", "INB1", amount, "CNY", 1000L, "sign");
    }

    private Model.Order order(String status, int version) {
        Model.Order order = new Model.Order();
        order.setId(9L);
        order.setOrderNo("INB1");
        order.setStatus(status);
        order.setVersion(version);
        order.setTotalAmountMinor(123456L);
        order.setTotalCurrency("CNY");
        return order;
    }
}
