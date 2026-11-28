package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.Context;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.common.DocCipher;
import com.workbuddy.inbound.common.TradeMetrics;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.domain.OrderStateMachine;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.gateway.Gateways;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {
    private static final String DOC_NO = "E12345678";

    private TradeRepository repo;
    private IdempotencyService idem;
    private Gateways.SupplyGateway supply;
    private Gateways.InventoryGateway inventory;
    private Gateways.RiskGateway risk;
    private Gateways.PaymentGateway payment;
    private TransactionTemplate tx;
    private DocCipher cipher;
    private OrderService service;

    @BeforeEach
    void setUp() {
        repo = Mockito.mock(TradeRepository.class);
        idem = Mockito.mock(IdempotencyService.class);
        supply = Mockito.mock(Gateways.SupplyGateway.class);
        inventory = Mockito.mock(Gateways.InventoryGateway.class);
        risk = Mockito.mock(Gateways.RiskGateway.class);
        payment = Mockito.mock(Gateways.PaymentGateway.class);
        tx = Mockito.mock(TransactionTemplate.class);
        cipher = new DocCipher("ZGV2LW9ubHktZG9jLWNpcGhlci1rZXktMzJieXRlcyE=");

        when(idem.execute(anyString(), anyString(), any())).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(2)).get());
        when(tx.execute(any())).thenAnswer(inv -> ((org.springframework.transaction.support.TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
        Mockito.doAnswer(inv -> {
            ((java.util.function.Consumer<org.springframework.transaction.TransactionStatus>) inv.getArgument(0)).accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        when(supply.findHotel("88210031")).thenReturn(hotel());
        when(inventory.isValid(eq("hold-1"), anyLong())).thenReturn(true);
        when(payment.prepare(anyString())).thenReturn(Map.of("channelCode", "CARD_3DS"));
        when(repo.findActiveTermsVersion("BOOKING", "en-US")).thenReturn("cn-2026-11-01");
        Mockito.doAnswer(inv -> {
            Model.Order o = inv.getArgument(0);
            o.setId(9L);
            return null;
        }).when(repo).insertOrder(any());
        when(repo.casOrderStatus(anyLong(), anyString(), anyInt(), anyString(), anyLong())).thenReturn(1);

        service = new OrderService(repo, idem, supply, inventory, risk, payment,
                new OrderStateMachine(), cipher,
                new TradeMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()), tx, "Asia/Shanghai");

        Context ctx = new Context();
        ctx.setUserId(42L);
        ctx.setDisplayLang("en-US");
        ctx.setDisplayTz("America/New_York");
        ctx.setIdempotencyKey("key-1");
        RequestContext.set(ctx);
    }

    @AfterEach
    void tearDown() {
        RequestContext.clear();
    }

    @Test
    void createsOrderInPendingPayWithPayAmountLocked() {
        when(repo.findQuote("q-1")).thenReturn(quote(123456L, new BigDecimal("7.21")));

        Map<String, Object> data = service.create(request(1));

        assertEquals("9", data.get("orderId"));
        assertEquals("PENDING_PAY", data.get("orderStatus"));
        assertEquals(17123L, ((Model.MoneyAmount) data.get("display")).getAmount());
        verify(repo).casOrderStatus(eq(9L), eq("CREATED"), eq(0), eq("PENDING_PAY"), anyLong());
        verify(repo).insertOutbox(eq("ORDER"), anyString(), eq("ORDER_CREATED"), any(), anyLong());
    }

    @Test
    void docNumberIsEncryptedAndHashedNotStoredInPlaintext() {
        when(repo.findQuote("q-1")).thenReturn(quote(123456L, new BigDecimal("7.21")));

        service.create(request(1));

        ArgumentCaptor<Model.Guest> guest = ArgumentCaptor.forClass(Model.Guest.class);
        ArgumentCaptor<byte[]> encrypted = ArgumentCaptor.forClass(byte[].class);
        verify(repo).insertGuest(eq(9L), guest.capture(), encrypted.capture());
        assertEquals(cipher.hash(DOC_NO), guest.getValue().getDocNoHash());
        assertEquals("E12****78", guest.getValue().getDocNoMask());
        assertNotEquals(DOC_NO, new String(encrypted.getValue()));
        assertEquals(DOC_NO.length() + 12 + 16, encrypted.getValue().length);
    }

    @Test
    void priceChangeIsRejectedBeforeWriting() {
        when(repo.findQuote("q-1")).thenReturn(quote(100000L, new BigDecimal("7.21")));

        BizException e = assertThrows(BizException.class, () -> service.create(request(1)));

        assertEquals(ErrorCode.PRICE_CHANGED, e.getErrorCode());
        verify(repo, Mockito.never()).insertOrder(any());
    }

    @Test
    void expiredQuoteIsRejected() {
        Model.Quote quote = quote(123456L, new BigDecimal("7.21"));
        quote.setExpireAt(1L);
        when(repo.findQuote("q-1")).thenReturn(quote);

        BizException e = assertThrows(BizException.class, () -> service.create(request(1)));

        assertEquals(ErrorCode.QUOTE_EXPIRED, e.getErrorCode());
    }

    @Test
    void guestCountMustMatchQuote() {
        when(repo.findQuote("q-1")).thenReturn(quote(123456L, new BigDecimal("7.21")));

        BizException e = assertThrows(BizException.class, () -> service.create(request(2)));

        assertEquals(ErrorCode.INVALID_PARAM, e.getErrorCode());
        assertEquals("guests", e.getParams().get("field"));
    }

    @Test
    void expiredTermsVersionIsRejected() {
        when(repo.findQuote("q-1")).thenReturn(quote(123456L, new BigDecimal("7.21")));
        when(repo.findActiveTermsVersion("BOOKING", "en-US")).thenReturn("cn-2026-12-01");

        BizException e = assertThrows(BizException.class, () -> service.create(request(1)));

        assertEquals(ErrorCode.TERMS_VERSION_EXPIRED, e.getErrorCode());
        assertEquals("cn-2026-12-01", e.getParams().get("currentVersion"));
    }

    @Test
    void docTypeMustBeAllowedByHotel() {
        when(repo.findQuote("q-1")).thenReturn(quote(123456L, new BigDecimal("7.21")));

        Dtos.CreateOrderRequest req = new Dtos.CreateOrderRequest("q-1", "USD",
                List.of(guest("ID_CARD")), null, new Dtos.TermsAccept("cn-2026-11-01", "en-US"));

        BizException e = assertThrows(BizException.class, () -> service.create(req));

        assertEquals(ErrorCode.GUEST_DOC_INVALID, e.getErrorCode());
        assertEquals("docType", e.getParams().get("field"));
    }

    private Dtos.CreateOrderRequest request(int guestCount) {
        List<Dtos.GuestRequest> guests = new java.util.ArrayList<>();
        for (int i = 0; i < guestCount; i++) guests.add(guest("PASSPORT"));
        return new Dtos.CreateOrderRequest("q-1", "USD", guests, null,
                new Dtos.TermsAccept("cn-2026-11-01", "en-US"));
    }

    private Dtos.GuestRequest guest(String docType) {
        return new Dtos.GuestRequest("John", "Smith", docType, DOC_NO, "US", "US", 1827936000000L, true);
    }

    private Model.HotelInfo hotel() {
        Model.HotelInfo h = new Model.HotelInfo();
        h.setHotelId("88210031");
        h.setNameOriginal("北京王府井半岛酒店");
        h.setAddressOriginal("北京市东城区金宝街67号");
        h.setTimezone("Asia/Shanghai");
        h.setAcceptsForeignGuest(true);
        h.setAllowedDocTypes(List.of("PASSPORT", "HKMO_PERMIT", "TW_PERMIT"));
        h.setNightlyMinor(56800L);
        h.setTaxPerNightMinor(4928L);
        return h;
    }

    private Model.Quote quote(long totalMinor, BigDecimal rate) {
        Model.Quote q = new Model.Quote();
        q.setQuoteId("q-1");
        q.setUserId(42L);
        q.setHotelId("88210031");
        q.setRoomTypeId("55201");
        q.setCheckInAt(1764480000000L);
        q.setCheckOutAt(1764480000000L + 2 * 86_400_000L);
        q.setGuestCount(1);
        q.setDisplayCurrency("USD");
        q.setTotalMinor(totalMinor);
        q.setCurrency("CNY");
        q.setRateId("fx_001");
        q.setRate(rate);
        q.setLockedAt(1764172800000L);
        q.setExpireAt(System.currentTimeMillis() + 900_000L);
        q.setHoldToken("hold-1");
        q.setPolicyId("cp_8821");
        q.setPolicyVersion(3);
        q.setTermsVersion("cn-2026-11-01");
        return q;
    }
}
