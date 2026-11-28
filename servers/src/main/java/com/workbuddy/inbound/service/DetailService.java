package com.workbuddy.inbound.service;

import com.workbuddy.inbound.domain.CancelPolicyEngine;
import com.workbuddy.inbound.domain.Model;
import com.workbuddy.inbound.gateway.Gateways;
import com.workbuddy.inbound.repository.TradeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class DetailService {
    private static final Logger log = LoggerFactory.getLogger(DetailService.class);

    private final TradeRepository repo;
    private final Gateways.SupplyGateway supply;
    private final CancelPolicyEngine policyEngine;

    public DetailService(TradeRepository repo, Gateways.SupplyGateway supply, CancelPolicyEngine policyEngine) {
        this.repo = repo;
        this.supply = supply;
        this.policyEngine = policyEngine;
    }

    public Model.Order order(long orderId, long userId) {
        return repo.findOrderByIdAndUser(orderId, userId);
    }

    public Map<String, Object> detail(Model.Order o) {
        Model.HotelInfo h = supply.findHotel(o.getHotelId());

        Map<String, Object> hotel = new HashMap<>();
        hotel.put("hotelId", h.getHotelId());
        hotel.put("nameOriginal", h.getNameOriginal());
        hotel.put("addressOriginal", h.getAddressOriginal());
        hotel.put("nameEn", h.getNameEn());
        hotel.put("phoneIntl", h.getPhoneIntl());
        hotel.put("timezone", h.getTimezone());

        Map<String, Object> stay = new HashMap<>();
        stay.put("checkInAt", o.getCheckInAt());
        stay.put("checkOutAt", o.getCheckOutAt());
        stay.put("hotelTimezone", o.getHotelTz());
        stay.put("displayTimezone", o.getDisplayTz());

        Map<String, Object> amounts = new HashMap<>();
        amounts.put("total", new Model.MoneyAmount(o.getTotalAmountMinor(), o.getTotalCurrency()));
        Model.MoneyAmount display = new Model.MoneyAmount(o.getPayAmountMinor(), o.getDisplayCurrency());
        display.setFxRateId(o.getFxRateId());
        display.setRate(o.getFxRate());
        display.setLockedAt(o.getFxLockedAt());
        amounts.put("display", display);
        amounts.put("items", repo.findAmounts(o.getId()));

        Map<String, Object> data = new HashMap<>();
        data.put("orderId", String.valueOf(o.getId()));
        data.put("orderNo", o.getOrderNo());
        data.put("orderStatus", o.getStatus());
        data.put("updatedAt", o.getUpdatedAt());
        data.put("version", o.getVersion());
        data.put("hotel", hotel);
        data.put("stay", stay);
        data.put("guests", guests(o.getId()));
        data.put("amounts", amounts);
        data.put("cancelPolicy", cancelPolicy(o));
        data.put("timeline", repo.findOrderEvents(o.getId()));
        RefundBlock block = refund(o);
        data.put("refund", block.refund());
        data.put("refundUnavailable", block.unavailable());
        data.put("serviceLanguage", serviceLanguage());
        data.put("termsSnapshot", Map.of("version", o.getTermsVersion(), "acceptedLang", o.getAcceptedLang()));
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }

    public String etag(Model.Order o) {
        return "W/\"" + o.getUpdatedAt() + "-" + o.getVersion() + "\"";
    }

    private List<Map<String, Object>> guests(long orderId) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Model.Guest g : repo.findGuests(orderId)) {
            Map<String, Object> one = new HashMap<>();
            one.put("givenName", g.getGivenName());
            one.put("surname", g.getSurname());
            one.put("docType", g.getDocType());
            one.put("docNoMask", g.getDocNoMask());
            one.put("nationality", g.getNationality());
            list.add(one);
        }
        return list;
    }

    private Map<String, Object> cancelPolicy(Model.Order o) {
        Map<String, Object> m = new HashMap<>();
        m.put("policyId", "cp_8821");
        m.put("version", o.getCancelPolicyVersion());
        m.put("termsVersion", o.getTermsVersion());
        Model.CancelPolicy policy = repo.findPolicy("cp_8821", o.getCancelPolicyVersion());
        if (policy == null) {
            m.put("rules", new ArrayList<>());
            m.put("freeCancelDeadlineAt", 0L);
            return m;
        }
        policy.setRules(policyEngine.parseRules(policy.getRulesJson()));
        List<Map<String, Object>> rules = new ArrayList<>();
        for (Model.PolicyRule r : policy.getRules()) {
            Map<String, Object> one = new HashMap<>();
            one.put("penaltyType", r.getPenaltyType());
            one.put("beforeHours", r.getBeforeHours());
            one.put("fee", new Model.MoneyAmount(r.getFeeMinor(), r.getFeeCurrency()));
            rules.add(one);
        }
        m.put("rules", rules);
        m.put("freeCancelDeadlineAt", policyEngine.deadlineAt(policy, o.getCheckInAt()));
        return m;
    }

    /** 退款子查询失败时只降级该区块，不让整页 500（方案 §4.4）。 */
    private RefundBlock refund(Model.Order o) {
        Model.Refund refund;
        try {
            refund = repo.findRefundByOrder(o.getId());
        } catch (RuntimeException e) {
            log.error("refund block degraded orderId={}", o.getId(), e);
            return new RefundBlock(null, true);
        }
        if (refund == null) return new RefundBlock(null, false);
        Map<String, Object> m = new HashMap<>();
        m.put("refundId", String.valueOf(refund.getId()));
        m.put("refundNo", refund.getRefundNo());
        m.put("refundStatus", refund.getStatus());
        m.put("refundCny", new Model.MoneyAmount(refund.getRefundCnyMinor(), "CNY"));
        Model.MoneyAmount display = new Model.MoneyAmount(refund.getRefundDisplayMinor(), refund.getDisplayCurrency());
        display.setFxRateId(refund.getFxRateId());
        m.put("refundDisplay", display);
        m.put("fxMode", refund.getFxMode());
        return new RefundBlock(m, false);
    }

    private record RefundBlock(Map<String, Object> refund, boolean unavailable) {}

    private Map<String, Object> serviceLanguage() {
        Map<String, Object> m = new HashMap<>();
        List<String> langs = new ArrayList<>();
        langs.add("zh-CN");
        langs.add("en-US");
        m.put("languages", langs);
        m.put("hoursCode", "SERVICE_HOURS_0900_2100");
        return m;
    }
}
