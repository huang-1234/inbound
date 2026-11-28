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

/**
 * 取消政策引擎：把「政策规则 + 订单 + 当前时间」算成「免费/收费、罚金多少、退多少」。
 *
 * <p>纯计算、无状态、不碰数据库（政策与订单由调用方传入），因此可被试算接口与真正的取消流程共用，
 * 保证「预览到的钱」与「真正扣的钱」是同一套算法。
 *
 * <p><b>三条计算口径</b>：
 * <ol>
 *   <li><b>截止时间</b>：{@code deadlineRule}（如 {@code HOTEL_LOCAL_DAY_18:00}，酒店当地时间）优先；
 *       无结构化规则时退化为「入住前 N 小时」，N 取各规则 {@code beforeHours} 的最大值；</li>
 *   <li><b>罚金</b>：{@code now < deadline} 取 {@code FREE} 规则（无则视为 0），否则取<b>罚金最高</b>的非 FREE 规则
 *       ——宁可多收不多少收，避免规则配置缺失时少退款；</li>
 *   <li><b>退款额</b>：CNY 口径 = 总价 − 罚金；支付币种口径走 {@link Money#refundInPayCurrency}
 *       （先把罚金折成支付币种再减），<b>不能</b>用「CNY 退款额再折算」，两种舍入顺序会产生分位尾差。</li>
 * </ol>
 *
 * <p>所有解析失败路径一律<b>向严格方向兜底</b>（不享免费取消、罚金取全额），并打 {@code error} 日志，
 * 绝不静默放行——少收一笔钱是资损，多收一笔至少能被客诉发现。
 */
@Component
public class CancelPolicyEngine {
    private static final Logger log = LoggerFactory.getLogger(CancelPolicyEngine.class);

    /** 结构化截止规则格式：{@code HOTEL_LOCAL_DAY_<时>:<分>}，指入住当天的酒店当地时间该时点。 */
    private static final Pattern DEADLINE = Pattern.compile("^HOTEL_LOCAL_DAY_(\\d{1,2}):(\\d{2})$");

    /** 专用 mapper：政策 JSON 里可能带未建模的字段，必须忽略未知属性，否则政策一加字段就全线计算失败。 */
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * 反序列化 {@code cancel_policies.rules_json} 得到规则列表。
     *
     * <p>解析失败按最严格口径（不享免费取消）并告警，禁止静默放行（方案 §2.3）。
     * 只管“整体不可解析”这类坏数据：政策 JSON 后续加字段不会走到这里，
     * 因为 {@link #mapper} 已关闭 {@code FAIL_ON_UNKNOWN_PROPERTIES}。
     *
     * @param json 规则 JSON 数组原文
     * @return 规则列表；解析失败返回<b>空列表</b>（下游会退化为“全额罚金”），永不为 {@code null}
     */
    public List<Model.PolicyRule> parseRules(String json) {
        try {
            return mapper.readValue(json, new TypeReference<List<Model.PolicyRule>>() {});
        } catch (Exception e) {
            log.error("cancel policy rules parse failed, fallback to strictest", e);
            return new ArrayList<>();
        }
    }

    /**
     * 计算免费取消的截止时间点。
     *
     * <p>两条路径，{@code deadlineRule} 优先于 {@code beforeHours}（方案 §2.3）：
     * 前者是酒店明示的时点（“入住当天 18:00 前免费取消”），后者只是相对的提前小时数，
     * 两者都配时以明示为准。
     *
     * <p><b>跨时区是最容易错的一步</b>：例 {@code deadlineRule=HOTEL_LOCAL_DAY_18:00}、
     * {@code timezone=America/New_York}、入住 11-30 15:00（纽约时间）
     * → 截止 = 11-30 18:00 纽约时间。切“哪一天”必须用<b>酒店时区</b>，
     * 用 UTC 或用户时区切日会在夜间入住时差一天。
     *
     * @param policy    取消政策；{@code deadlineRule} 为空时退化到 {@code beforeHours}
     * @param checkInAt 入住时间点（epoch 毫秒），用于推出“入住当天”与相对截止点
     * @return 截止时间点（epoch 毫秒）。规则既不匹配正则也没有 {@code beforeHours} 时返回 {@code 0}，
     *         等价于“免费窗口已过”，下游会按全额罚金处理（严格兜底，不少收钱）
     */
    public long deadlineAt(Model.CancelPolicy policy, long checkInAt) {
        String rule = policy.getDeadlineRule() == null ? "" : policy.getDeadlineRule();
        Matcher m = DEADLINE.matcher(rule);
        if (m.matches()) {
            int hour = Integer.parseInt(m.group(1));
            int minute = Integer.parseInt(m.group(2));
            // 时区取酒店时区：政策说的是“酒店当地 18:00”，不是用户所在时区的 18:00
            ZoneId zone = ZoneId.of(policy.getTimezone() == null ? "Asia/Shanghai" : policy.getTimezone());
            // 先把入住时间点按酒店时区落到“哪一天”，再把该天 18:00 换回 epoch
            LocalDate date = Instant.ofEpochMilli(checkInAt).atZone(zone).toLocalDate();
            return date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli();
        }
        // 无结构化规则：退化为“入住前 N 小时”，N 取所有规则里的最大值（最保守的免费窗口）
        int hours = policy.getRules().stream()
                .mapToInt(Model.PolicyRule::getBeforeHours)
                .max().orElse(-1);
        if (hours < 0) {
            // 既没有 deadlineRule 也没有规则：无法判定截止时间，按“已过截止”处理并告警
            log.error("cancel policy deadline rule unresolved policyId={} rule={}", policy.getPolicyId(), rule);
            return 0L;
        }
        return checkInAt - hours * 3600_000L;
    }

    /**
     * 生成取消试算结果（不落库），四步：
     * <ol>
     *   <li>算截止时间 → 判断是否还在免费窗口（{@code now < deadline}，正好等于截止时刻即算收费区）；</li>
     *   <li>按窗口选规则：免费取 {@code FREE}，否则取罚金最高的一条；</li>
     *   <li>算罚金与 CNY 退款额，再折出支付币种退款额（<b>罚金先折成支付币种再减</b>，不能拿 CNY 退款额反折）；</li>
     *   <li>展示币种退款额：与支付币种相同直接复用，否则把 CNY 退款额折一次。</li>
     * </ol>
     *
     * @param policy 订单下单时锁定的那版取消政策
     * @param order  订单（提供总价、实付、汇率、币种）
     * @param now    计算基准时间点；由调用方传入，保证同一次请求内多个计算口径一致
     * @return 试算结果（仅响应，不落库）
     */
    public Model.CancelPreview preview(Model.CancelPolicy policy, Model.Order order, long now) {
        long deadline = deadlineAt(policy, order.getCheckInAt());
        boolean free = now < deadline;   // 严格小于：正好等于截止时刻即视为已进入收费区

        // 免费窗口取 FREE 规则，否则取最严格（罚金最高）的规则
        Model.PolicyRule rule = free ? freeRule(policy, order) : strictestRule(policy, order);

        long penalty = Math.max(0L, rule.getFeeMinor());   // 规则里配了负数也不能变成“倒贴”
        long refundCny = Money.subtractNonNegative(order.getTotalAmountMinor(), penalty);
        // 支付币种退款额：罚金先折成支付币种再减，与 Money.refundInPayCurrency 的口径保持一致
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
        // 展示币种与支付币种相同则直接复用，否则把 CNY 退款额折成展示币种（除法，见 FxRate 注释）
        p.setRefundDisplayMinor(order.getDisplayCurrency().equals(order.getPayCurrency())
                ? refundPay : Money.exchange(refundCny, order.getFxRate()));
        p.setFxRateId(order.getFxRateId());
        p.setRate(order.getFxRate());
        p.setFxMode("ORIGINAL_AMOUNT");   // v1 只支持原币原额退回；RATE_AT_REFUND 需财务确认后才可开
        p.setPolicyVersion(policy.getVersion());
        p.setDeadlineRule(policy.getDeadlineRule());
        return p;
    }

    /**
     * 取 {@code FREE} 规则；政策里没配就合成一条 0 罚金规则。
     * 「合成 0」只在<b>已判定处于免费窗口</b>后才走到，所以不会造成资损。
     */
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

    /**
     * 非免费场景取罚金最高的规则（宁可多收，不可少收）。
     * 一条非 FREE 规则都没有时（配置缺失或 JSON 解析失败）合成「罚金 = 订单总价」，即全损，交人工补偿。
     */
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
