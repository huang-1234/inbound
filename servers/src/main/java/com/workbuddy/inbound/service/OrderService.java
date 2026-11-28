package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.Ids;
import com.workbuddy.inbound.common.Common.Money;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.common.DocCipher;
import com.workbuddy.inbound.common.TradeMetrics;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.domain.OrderStateMachine;
import com.workbuddy.inbound.domain.OrderStatus;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.gateway.Gateways;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class OrderService {
    private static final Pattern DOC_NO = Pattern.compile("^[A-Za-z0-9]{5,20}$");

    private final TradeRepository repo;
    private final IdempotencyService idem;
    private final Gateways.SupplyGateway supply;
    private final Gateways.InventoryGateway inventory;
    private final Gateways.RiskGateway risk;
    private final Gateways.PaymentGateway payment;
    private final OrderStateMachine stateMachine;
    private final DocCipher docCipher;
    private final TradeMetrics metrics;
    private final TransactionTemplate tx;
    private final String hotelTimezone;

    public OrderService(TradeRepository repo, IdempotencyService idem,
                        Gateways.SupplyGateway supply, Gateways.InventoryGateway inventory,
                        Gateways.RiskGateway risk, Gateways.PaymentGateway payment,
                        OrderStateMachine stateMachine, DocCipher docCipher,
                        TradeMetrics metrics, TransactionTemplate tx,
                        @Value("${app.hotel-timezone:Asia/Shanghai}") String hotelTimezone) {
        this.repo = repo;
        this.idem = idem;
        this.supply = supply;
        this.inventory = inventory;
        this.risk = risk;
        this.payment = payment;
        this.stateMachine = stateMachine;
        this.docCipher = docCipher;
        this.metrics = metrics;
        this.tx = tx;
        this.hotelTimezone = hotelTimezone;
    }

    public Map<String, Object> create(Dtos.CreateOrderRequest req) {
        Common.Context ctx = RequestContext.get();
        String hash = IdempotencyService.hash(req.toString() + "|" + ctx.getUserId() + "|"
                + ctx.getDisplayLang() + "|" + ctx.getDisplayTz());
        return idem.execute("CREATE_ORDER", hash, () -> doCreate(req, ctx));
    }

    /** 只统计真正进入创建流程的请求（幂等重放不重复计入 QPS）。 */
    private Map<String, Object> doCreate(Dtos.CreateOrderRequest req, Common.Context ctx) {
        try {
            Map<String, Object> data = doCreateInternal(req, ctx);
            metrics.orderCreated();
            return data;
        } catch (BizException e) {
            metrics.orderCreateFailed(e.getErrorCode().getCode());
            throw e;
        }
    }

    /** 事务边界内只有写库；RPC（供给、风控、支付准备）全部在事务外（方案 §1.1 / §4.2）。 */
    private Map<String, Object> doCreateInternal(Dtos.CreateOrderRequest req, Common.Context ctx) {
        long now = System.currentTimeMillis();
        Model.Quote quote = repo.findQuote(req.quoteId());
        if (quote == null || quote.getUserId() != ctx.getUserId()) throw new BizException(ErrorCode.QUOTE_EXPIRED);
        if (quote.getExpireAt() <= now) throw new BizException(ErrorCode.QUOTE_EXPIRED);
        if (!inventory.isValid(quote.getHoldToken(), now)) throw new BizException(ErrorCode.ROOM_UNAVAILABLE);
        if (!quote.getDisplayCurrency().equals(req.displayCurrency())) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "displayCurrency");
        }

        Model.HotelInfo hotel = supply.findHotel(quote.getHotelId());
        long nights = (quote.getCheckOutAt() - quote.getCheckInAt()) / 86_400_000L;
        long expected = hotel.getNightlyMinor() * nights + hotel.getTaxPerNightMinor() * nights;
        if (expected != quote.getTotalMinor()) {
            Map<String, Object> params = new HashMap<>();
            params.put("newAmount", new Model.MoneyAmount(expected, "CNY"));
            throw new BizException(ErrorCode.PRICE_CHANGED, params);
        }

        if (req.termsAccepted() == null || req.termsAccepted().version() == null) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "termsAccepted");
        }
        String activeVersion = repo.findActiveTermsVersion("BOOKING", req.termsAccepted().lang());
        if (activeVersion == null || !activeVersion.equals(req.termsAccepted().version())) {
            Map<String, Object> params = new HashMap<>();
            params.put("currentVersion", activeVersion == null ? "" : activeVersion);
            throw new BizException(ErrorCode.TERMS_VERSION_EXPIRED, params);
        }

        List<Model.Guest> guests = validateGuests(req.guests(), hotel, quote, ctx);
        String orderNo = Ids.orderNo(now);
        risk.check(String.valueOf(ctx.getUserId()), orderNo, guests);
        Map<String, Object> payParams = payment.prepare(orderNo);

        Model.Order order = buildOrder(req, ctx, quote, orderNo, now);
        String snapshotLang = ctx.getDisplayLang();
        tx.executeWithoutResult(status -> {
            repo.insertOrder(order);
            int rows = repo.casOrderStatus(order.getId(), OrderStatus.CREATED.name(), 0,
                    OrderStatus.PENDING_PAY.name(), now);
            if (rows == 0) throw new BizException(ErrorCode.ORDER_STATUS_CONFLICT);
            stateMachine.transition(order, OrderStatus.CREATED, OrderStatus.PENDING_PAY, "PAY_PREPARED", now);
            for (Model.Guest g : guests) repo.insertGuest(order.getId(), g, docCipher.encrypt(g.getDocNo()));
            repo.insertAmount(order.getId(), "ROOM", hotel.getNightlyMinor() * nights, "CNY",
                    order.getFxRateId(), "ROOM_NIGHTS");
            repo.insertAmount(order.getId(), "TAX", hotel.getTaxPerNightMinor() * nights, "CNY",
                    order.getFxRateId(), "CITY_TAX");
            repo.insertSnapshot(order.getId(), "CREATE", snapshotPayload(order, guests), snapshotLang,
                    order.getTermsVersion(), now);
            repo.insertOrderEvent(order.getId(), "ORDER_CREATED", now);
            repo.insertOutbox("ORDER", order.getOrderNo(), "ORDER_CREATED",
                    Map.of("orderNo", order.getOrderNo()), now);
        });

        // 预占已转为订单：同一 quoteId 再下单必须判房量不可用，避免一价多单（§4.1）。
        inventory.release(quote.getHoldToken());

        Map<String, Object> data = new HashMap<>();
        data.put("orderId", String.valueOf(order.getId()));
        data.put("orderNo", order.getOrderNo());
        data.put("orderStatus", order.getStatus());
        data.put("payParams", payParams);
        data.put("total", new Model.MoneyAmount(order.getTotalAmountMinor(), "CNY"));
        Model.MoneyAmount display = new Model.MoneyAmount(order.getPayAmountMinor(), order.getPayCurrency());
        display.setFxRateId(order.getFxRateId());
        data.put("display", display);
        data.put("createdAt", order.getCreatedAt());
        data.put("serverTime", now);
        return data;
    }

    private Model.Order buildOrder(Dtos.CreateOrderRequest req, Common.Context ctx, Model.Quote quote,
                                   String orderNo, long now) {
        Model.Order order = new Model.Order();
        order.setOrderNo(orderNo);
        order.setUserId(ctx.getUserId());
        order.setHotelId(quote.getHotelId());
        order.setRoomTypeId(quote.getRoomTypeId());
        order.setStatus(OrderStatus.CREATED.name());
        order.setVersion(0);
        order.setQuoteId(quote.getQuoteId());
        order.setCheckInAt(quote.getCheckInAt());
        order.setCheckOutAt(quote.getCheckOutAt());
        order.setHotelTz(hotelTimezone);
        order.setDisplayTz(ctx.getDisplayTz());
        order.setDisplayLang(ctx.getDisplayLang());
        order.setDisplayCurrency(req.displayCurrency());
        order.setPayCurrency(req.displayCurrency());
        order.setTotalAmountMinor(quote.getTotalMinor());
        order.setTotalCurrency("CNY");
        order.setPayAmountMinor(Money.exchange(quote.getTotalMinor(), quote.getRate()));
        order.setFxRateId(quote.getRateId());
        order.setFxRate(quote.getRate());
        order.setFxLockedAt(quote.getLockedAt());
        order.setTermsVersion(req.termsAccepted().version());
        order.setAcceptedLang(req.termsAccepted().lang());
        order.setCancelPolicyVersion(quote.getPolicyVersion());
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        return order;
    }

    private List<Model.Guest> validateGuests(List<Dtos.GuestRequest> requests, Model.HotelInfo hotel,
                                             Model.Quote quote, Common.Context ctx) {
        if (requests.size() != quote.getGuestCount()) {
            Map<String, Object> params = new HashMap<>();
            params.put("field", "guests");
            params.put("expected", quote.getGuestCount());
            throw new BizException(ErrorCode.INVALID_PARAM, params);
        }
        List<Model.Guest> guests = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            Dtos.GuestRequest r = requests.get(i);
            Map<String, Object> params = new HashMap<>();
            params.put("guestIndex", i);
            params.put("reasonCode", "FIELD_INVALID");
            if (r.givenName() == null || r.givenName().isBlank()) throw guestError(params, "givenName");
            if (r.surname() == null || r.surname().isBlank()) throw guestError(params, "surname");
            if (!hotel.getAllowedDocTypes().contains(r.docType())) throw guestError(params, "docType");
            if (r.docNo() == null || !DOC_NO.matcher(r.docNo()).matches()) throw guestError(params, "docNo");
            if (r.docExpireAt() == null || r.docExpireAt() < quote.getCheckOutAt()) {
                throw guestError(params, "docExpireAt");
            }
            if (r.nationality() == null || r.nationality().length() != 2) throw guestError(params, "nationality");
            if (r.issuingCountry() == null || r.issuingCountry().length() != 2) throw guestError(params, "issuingCountry");

            Model.Guest g = new Model.Guest();
            g.setGivenName(r.givenName());
            g.setSurname(r.surname());
            g.setDocType(r.docType());
            g.setDocNo(r.docNo());
            g.setDocNoMask(mask(r.docNo()));
            g.setDocNoHash(docCipher.hash(r.docNo()));
            g.setNationality(r.nationality().toUpperCase(Locale.ROOT));
            g.setIssuingCountry(r.issuingCountry().toUpperCase(Locale.ROOT));
            g.setDocExpireAt(r.docExpireAt());
            g.setPrimary(Boolean.TRUE.equals(r.isPrimary()) || i == 0);
            guests.add(g);
        }
        return guests;
    }

    private BizException guestError(Map<String, Object> params, String field) {
        params.put("field", field);
        return new BizException(ErrorCode.GUEST_DOC_INVALID, params);
    }

    private String mask(String docNo) {
        if (docNo.length() <= 5) return "****";
        return docNo.substring(0, 3) + "****" + docNo.substring(docNo.length() - 2);
    }

    private Map<String, Object> snapshotPayload(Model.Order o, List<Model.Guest> guests) {
        Map<String, Object> m = new HashMap<>();
        m.put("orderNo", o.getOrderNo());
        m.put("amountMinor", o.getTotalAmountMinor());
        m.put("currency", o.getTotalCurrency());
        m.put("payAmountMinor", o.getPayAmountMinor());
        m.put("payCurrency", o.getPayCurrency());
        m.put("fxRateId", o.getFxRateId());
        m.put("fxRate", o.getFxRate());
        m.put("displayCurrency", o.getDisplayCurrency());
        m.put("termsVersion", o.getTermsVersion());
        m.put("acceptedLang", o.getAcceptedLang());
        m.put("cancelPolicyVersion", o.getCancelPolicyVersion());
        m.put("guestCount", guests.size());
        return m;
    }
}
