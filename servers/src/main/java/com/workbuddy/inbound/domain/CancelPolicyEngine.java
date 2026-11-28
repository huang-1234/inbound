package com.workbuddy.inbound.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workbuddy.inbound.common.Common.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class CancelPolicyEngine {
    private static final Logger log = LoggerFactory.getLogger(CancelPolicyEngine.class);
    private static final Pattern DEADLINE = Pattern.compile("^HOTEL_LOCAL_DAY_(\\d{1,2}):(\\d{2})$");

    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** 解析失败按最严格口径（不享免费取消）并告警，禁止静默放行（方案 §2.3）。 */
    public List<Model.PolicyRule> parseRules(String json) {
        try {
            return mapper.readValue(json, new TypeReference<List<Model.PolicyRule>>() {});
        } catch (Exception e) {
            log.error("cancel policy rules parse failed, fallback to strictest", e);
            return new ArrayList<>();
        }
    }

    /**
     * deadlineRule 优先于 beforeHours（方案 §2.3）。解析失败返回 0，即视为免费取消已过。
     */
    public long deadlineAt(Model.CancelPolicy policy, long checkInAt) {
        String rule = policy.getDeadlineRule() == null ? "" : policy.getDeadlineRule();
        Matcher m = DEADLINE.matcher(rule);
        if (m.matches()) {
            int hour = Integer.parseInt(m.group(1));
            int minute = Integer.parseInt(m.group(2));
            ZoneId zone = ZoneId.of(policy.getTimezone() == null ? "Asia/Shanghai" : policy.getTimezone());
            LocalDate date = Instant.ofEpochMilli(checkInAt).atZone(zone).toLocalDate();
            return date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli();
        }
        int hours = policy.getRules().stream()
                .mapToInt(Model.PolicyRule::getBeforeHours)
                .max().orElse(-1);
        if (hours < 0) {
            log.error("cancel policy deadline rule unresolved policyId={} rule={}", policy.getPolicyId(), rule);
            return 0L;
        }
        return checkInAt - hours * 3600_000L;
    }

    public Model.CancelPreview preview(Model.CancelPolicy policy, Model.Order order, long now) {
        long deadline = deadlineAt(policy, order.getCheckInAt());
        boolean free = now < deadline;

        Model.PolicyRule rule = free ? freeRule(policy, order) : strictestRule(policy, order);

        long penalty = Math.max(0L, rule.getFeeMinor());
        long refundCny = Money.subtractNonNegative(order.getTotalAmountMinor(), penalty);
        long refundPay = Money.refundInPayCurrency(order.getPayAmountMinor(), penalty, order.getFxRate());

        Model.CancelPreview p = new Model.CancelPreview();
        p.setCalculatedAt(now);
        p.setFreeCancelDeadlineAt(deadline);
        p.setFreeCancel(free);
        p.setPenaltyType(rule.getPenaltyType());
        p.setPenaltyMinor(penalty);
        p.setRefundCnyMinor(refundCny);
        p.setRefundPayMinor(refundPay);
        p.setPayCurrency(order.getPayCurrency());
        p.setRefundDisplayMinor(order.getDisplayCurrency().equals(order.getPayCurrency())
                ? refundPay : Money.exchange(refundCny, order.getFxRate()));
        p.setFxRateId(order.getFxRateId());
        p.setRate(order.getFxRate());
        p.setFxMode("ORIGINAL_AMOUNT");
        p.setPolicyVersion(policy.getVersion());
        p.setDeadlineRule(policy.getDeadlineRule());
        return p;
    }

    private Model.PolicyRule freeRule(Model.CancelPolicy policy, Model.Order order) {
        return policy.getRules().stream()
                .filter(r -> "FREE".equals(r.getPenaltyType()))
                .findFirst()
                .orElseGet(() -> {
                    Model.PolicyRule zero = new Model.PolicyRule();
                    zero.setPenaltyType("FREE");
                    zero.setFeeMinor(0L);
                    zero.setFeeCurrency(order.getTotalCurrency());
                    return zero;
                });
    }

    /** 非免费场景取罚金最高的规则，宁可多收不多少收。 */
    private Model.PolicyRule strictestRule(Model.CancelPolicy policy, Model.Order order) {
        return policy.getRules().stream()
                .filter(r -> !"FREE".equals(r.getPenaltyType()))
                .max(Comparator.comparingLong(Model.PolicyRule::getFeeMinor))
                .orElseGet(() -> {
                    Model.PolicyRule full = new Model.PolicyRule();
                    full.setPenaltyType("FIXED");
                    full.setFeeMinor(order.getTotalAmountMinor());
                    full.setFeeCurrency(order.getTotalCurrency());
                    return full;
                });
    }
}
