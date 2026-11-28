package com.workbuddy.inbound.repository;

import com.workbuddy.inbound.domain.Model;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TradeRepositoryTest {
    private TradeRepository repo;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:repo_" + System.nanoTime() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration/V1__init_schema.sql"),
                new ClassPathResource("db/seed/V900__dev_fixture.sql"));
        populator.execute(ds);
        jdbc = new JdbcTemplate(ds);
        repo = new TradeRepository(jdbc);
    }

    @Test
    void casOrderStatusOnlyAppliesOncePerVersion() {
        Model.Order order = order("CREATED", 0, System.currentTimeMillis());
        repo.insertOrder(order);

        assertEquals(1, repo.casOrderStatus(order.getId(), "CREATED", 0, "PENDING_PAY", 10L));
        assertEquals(0, repo.casOrderStatus(order.getId(), "CREATED", 0, "PENDING_PAY", 11L));
        assertEquals("PENDING_PAY", repo.findOrderById(order.getId()).getStatus());
        assertEquals(1, repo.findOrderById(order.getId()).getVersion());
    }

    @Test
    void paidCasRejectsStaleVersion() {
        Model.Order order = order("PENDING_PAY", 2, System.currentTimeMillis());
        repo.insertOrder(order);

        assertEquals(0, repo.casOrderPaid(order.getId(), 1, 100L));
        assertEquals(1, repo.casOrderPaid(order.getId(), 2, 100L));
        assertNotNull(repo.findOrderById(order.getId()).getPaidAt());
    }

    @Test
    void timeoutClosesOnlyStalePendingPayOrders() {
        long now = System.currentTimeMillis();
        Model.Order stale = order("PENDING_PAY", 0, now - 3_600_000L);
        Model.Order fresh = order("PENDING_PAY", 0, now);
        Model.Order paid = order("PAID", 0, now - 3_600_000L);
        repo.insertOrder(stale);
        repo.insertOrder(fresh);
        repo.insertOrder(paid);

        int closed = repo.closeExpiredOrders(now - 900_000L);

        assertEquals(1, closed);
        assertEquals("CLOSED", repo.findOrderById(stale.getId()).getStatus());
        assertEquals("PENDING_PAY", repo.findOrderById(fresh.getId()).getStatus());
        assertEquals("PAID", repo.findOrderById(paid.getId()).getStatus());
    }

    @Test
    void refundRoundTripsPayCurrencyAmount() {
        Model.Refund refund = new Model.Refund();
        refund.setRefundNo("RF1");
        refund.setOrderId(1L);
        refund.setUserId(42L);
        refund.setStatus("INIT");
        refund.setVersion(0);
        refund.setPenaltyMinor(56800L);
        refund.setRefundCnyMinor(66656L);
        refund.setRefundDisplayMinor(9242L);
        refund.setDisplayCurrency("USD");
        refund.setPayAmountMinor(9242L);
        refund.setPayCurrency("USD");
        refund.setFxRateId("fx_001");
        refund.setFxMode("ORIGINAL_AMOUNT");
        refund.setCancelReasonCode("FLIGHT_CHANGED");
        refund.setRequestedAt(1L);
        refund.setUpdatedAt(1L);
        repo.insertRefund(refund);

        Model.Refund loaded = repo.findRefundById(refund.getId());

        assertEquals(9242L, loaded.getPayAmountMinor());
        assertEquals("USD", loaded.getPayCurrency());
    }

    @Test
    void sameDocumentTwiceInOneOrderViolatesUniqueIndex() {
        Model.Order order = order("PENDING_PAY", 0, System.currentTimeMillis());
        repo.insertOrder(order);
        Model.Guest guest = guest("hash-1");
        repo.insertGuest(order.getId(), guest, new byte[]{1, 2, 3});

        assertThrows(DuplicateKeyException.class,
                () -> repo.insertGuest(order.getId(), guest("hash-1"), new byte[]{4, 5, 6}));
    }

    @Test
    void sameDocumentAllowedInDifferentOrders() {
        Model.Order first = order("PENDING_PAY", 0, System.currentTimeMillis());
        Model.Order second = order("PENDING_PAY", 0, System.currentTimeMillis());
        repo.insertOrder(first);
        repo.insertOrder(second);
        repo.insertGuest(first.getId(), guest("hash-1"), new byte[]{1});
        repo.insertGuest(second.getId(), guest("hash-1"), new byte[]{1});

        assertEquals(1, repo.findGuests(first.getId()).size());
        assertEquals(1, repo.findGuests(second.getId()).size());
    }

    private Model.Order order(String status, int version, long createdAt) {
        Model.Order o = new Model.Order();
        o.setOrderNo("INB" + System.nanoTime());
        o.setUserId(42L);
        o.setHotelId("88210031");
        o.setRoomTypeId("55201");
        o.setStatus(status);
        o.setVersion(version);
        o.setQuoteId("q-1");
        o.setCheckInAt(1764480000000L);
        o.setCheckOutAt(1764566400000L);
        o.setHotelTz("Asia/Shanghai");
        o.setDisplayTz("America/New_York");
        o.setDisplayLang("en-US");
        o.setDisplayCurrency("USD");
        o.setPayCurrency("USD");
        o.setTotalAmountMinor(123456L);
        o.setTotalCurrency("CNY");
        o.setPayAmountMinor(17120L);
        o.setFxRateId("fx_001");
        o.setFxRate(new BigDecimal("7.21"));
        o.setFxLockedAt(1764172800000L);
        o.setTermsVersion("cn-2026-11-01");
        o.setAcceptedLang("en-US");
        o.setCancelPolicyVersion(3);
        o.setCreatedAt(createdAt);
        o.setUpdatedAt(createdAt);
        return o;
    }

    private Model.Guest guest(String hash) {
        Model.Guest g = new Model.Guest();
        g.setGivenName("John");
        g.setSurname("Smith");
        g.setDocType("PASSPORT");
        g.setDocNoMask("E12****78");
        g.setDocNoHash(hash);
        g.setNationality("US");
        g.setIssuingCountry("US");
        g.setDocExpireAt(1827936000000L);
        g.setPrimary(true);
        return g;
    }
}
