package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common;
import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.common.Common.Ids;
import com.workbuddy.inbound.common.Common.Money;
import com.workbuddy.inbound.common.Common.RequestContext;
import com.workbuddy.inbound.common.RateLimiter;
import com.workbuddy.inbound.domain.CancelPolicyEngine;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.dto.Dtos;
import com.workbuddy.inbound.gateway.Gateways;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class QuoteService {
    private final TradeRepository repo;
    private final Gateways.SupplyGateway supply;
    private final Gateways.FxGateway fx;
    private final Gateways.InventoryGateway inventory;
    private final RateLimiter limiter;
    private final CancelPolicyEngine policyEngine;
    private final TransactionTemplate tx;
    private final long holdTtlMinutes;
    private final int quoteLimit;

    public QuoteService(TradeRepository repo,
                        Gateways.SupplyGateway supply,
                        Gateways.FxGateway fx,
                        Gateways.InventoryGateway inventory,
                        RateLimiter limiter,
                        CancelPolicyEngine policyEngine,
                        TransactionTemplate tx,
                        @Value("${app.hold-ttl-minutes:15}") long holdTtlMinutes,
                        @Value("${app.quote-limit-per-minute:3}") int quoteLimit) {
        this.repo = repo;
        this.supply = supply;
        this.fx = fx;
        this.inventory = inventory;
        this.limiter = limiter;
        this.policyEngine = policyEngine;
        this.tx = tx;
        this.holdTtlMinutes = holdTtlMinutes;
        this.quoteLimit = quoteLimit;
    }

    public Map<String, Object> quote(Dtos.QuoteRequest req) {
        Common.Context ctx = RequestContext.get();
        if (!limiter.allow("quote:" + ctx.getUserId(), quoteLimit, 60_000L)) {
            Map<String, Object> params = new HashMap<>();
            params.put("retryAfterMs", 60_000L);
            throw new BizException(ErrorCode.RATE_LIMITED, params);
        }
        if (req.checkInAt() >= req.checkOutAt()) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "checkOutAt");
        }
        if (req.guestCount() < 1 || req.guestCount() > 20) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "guestCount");
        }
        if (req.displayCurrency() == null || req.displayCurrency().length() != 3) {
            throw BizException.of(ErrorCode.INVALID_PARAM, "field", "displayCurrency");
        }

        long now = System.currentTimeMillis();
        Model.HotelInfo hotel = supply.findHotel(req.hotelId());
        if (!hotel.isAcceptsForeignGuest()) throw new BizException(ErrorCode.HOTEL_NOT_ELIGIBLE);

        long nights = (req.checkOutAt() - req.checkInAt()) / 86_400_000L;
        if (nights <= 0) throw BizException.of(ErrorCode.INVALID_PARAM, "field", "checkOutAt");
        long roomMinor = hotel.getNightlyMinor() * nights;
        long taxMinor = hotel.getTaxPerNightMinor() * nights;
        long totalMinor = roomMinor + taxMinor;

        Model.FxRate rate = fx.getRate(req.displayCurrency(), now);

        Model.CancelPolicy policy = repo.findPolicy("cp_8821", 3);
        if (policy == null) throw new BizException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        policy.setRules(policyEngine.parseRules(policy.getRulesJson()));

        String lang = ctx.getDisplayLang();
        String termsVersion = repo.findActiveTermsVersion("BOOKING", lang);
        if (termsVersion == null) throw new BizException(ErrorCode.TERMS_LANG_UNAVAILABLE);

        long expireAt = now + holdTtlMinutes * 60_000L;
        String holdToken = inventory.hold(req.hotelId(), req.roomTypeId(), req.guestCount(), expireAt);
        Model.Quote q = buildQuote(req, ctx, totalMinor, rate, policy, termsVersion, holdToken, expireAt, now);
        try {
            tx.executeWithoutResult(status -> repo.insertQuote(q));
        } catch (RuntimeException e) {
            inventory.release(holdToken);
            throw e;
        }
        inventory.releasePrevious(ctx.getUserId() + ":" + req.hotelId(), holdToken);

        Map<String, Object> data = new HashMap<>();
        data.put("quoteId", q.getQuoteId());
        data.put("quoteExpireAt", expireAt);
        data.put("hotel", hotelMap(hotel));
        data.put("amounts", amountMap(q, roomMinor, taxMinor));
        data.put("cancelPolicy", policyMap(policy, policyEngine.deadlineAt(policy, q.getCheckInAt())));
        data.put("terms", Map.of("scene", "BOOKING", "version", termsVersion, "recommendedLang", lang));
        data.put("holdToken", holdToken);
        data.put("holdExpireAt", expireAt);
        data.put("serverTime", now);
        return data;
    }

    private Model.Quote buildQuote(Dtos.QuoteRequest req, Common.Context ctx, long totalMinor, Model.FxRate rate,
                                   Model.CancelPolicy policy, String termsVersion, String holdToken, long expireAt, long now) {
        Model.Quote q = new Model.Quote();
        q.setQuoteId(Ids.uuid("q"));
        q.setUserId(ctx.getUserId());
        q.setHotelId(req.hotelId());
        q.setRoomTypeId(req.roomTypeId());
        q.setCheckInAt(req.checkInAt());
        q.setCheckOutAt(req.checkOutAt());
        q.setGuestCount(req.guestCount());
        q.setDisplayCurrency(req.displayCurrency());
        q.setTotalMinor(totalMinor);
        q.setCurrency("CNY");
        q.setRateId(rate.getRateId());
        q.setRate(rate.getRate());
        q.setLockedAt(rate.getLockedAt());
        q.setExpireAt(expireAt);
        q.setHoldToken(holdToken);
        q.setPolicyId(policy.getPolicyId());
        q.setPolicyVersion(policy.getVersion());
        q.setTermsVersion(termsVersion);
        q.setCreatedAt(now);
        return q;
    }

    private Map<String, Object> hotelMap(Model.HotelInfo h) {
        Map<String, Object> m = new HashMap<>();
        m.put("hotelId", h.getHotelId());
        m.put("nameOriginal", h.getNameOriginal());
        m.put("addressOriginal", h.getAddressOriginal());
        m.put("nameEn", h.getNameEn());
        m.put("timezone", h.getTimezone());
        m.put("acceptsForeignGuest", h.isAcceptsForeignGuest());
        m.put("allowedDocTypes", h.getAllowedDocTypes());
        m.put("phoneIntl", h.getPhoneIntl());
        return m;
    }

    private Map<String, Object> amountMap(Model.Quote q, long roomMinor, long taxMinor) {
        Map<String, Object> root = new HashMap<>();
        root.put("total", new Model.MoneyAmount(q.getTotalMinor(), "CNY"));
        Model.MoneyAmount display = new Model.MoneyAmount(Money.exchange(q.getTotalMinor(), q.getRate()), q.getDisplayCurrency());
        display.setFxRateId(q.getRateId());
        display.setRate(q.getRate());
        display.setLockedAt(q.getLockedAt());
        root.put("display", display);
        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Object> room = new HashMap<>();
        room.put("itemType", "ROOM");
        room.put("amount", roomMinor);
        room.put("currency", "CNY");
        room.put("descriptionCode", "ROOM_NIGHTS");
        items.add(room);
        Map<String, Object> tax = new HashMap<>();
        tax.put("itemType", "TAX");
        tax.put("amount", taxMinor);
        tax.put("currency", "CNY");
        tax.put("descriptionCode", "CITY_TAX");
        items.add(tax);
        root.put("items", items);
        return root;
    }

    private Map<String, Object> policyMap(Model.CancelPolicy p, long deadlineAt) {
        Map<String, Object> m = new HashMap<>();
        m.put("policyId", p.getPolicyId());
        m.put("version", p.getVersion());
        m.put("deadlineRuleCode", p.getDeadlineRule());
        m.put("freeCancelDeadlineAt", deadlineAt);
        List<Map<String, Object>> rules = new ArrayList<>();
        for (Model.PolicyRule r : p.getRules()) {
            Map<String, Object> one = new HashMap<>();
            one.put("penaltyType", r.getPenaltyType());
            one.put("beforeHours", r.getBeforeHours());
            one.put("fee", new Model.MoneyAmount(r.getFeeMinor(), r.getFeeCurrency()));
            rules.add(one);
        }
        m.put("rules", rules);
        return m;
    }
}
