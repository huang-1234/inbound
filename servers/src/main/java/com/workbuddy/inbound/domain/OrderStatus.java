package com.workbuddy.inbound.domain;

import java.util.Arrays;
import java.util.List;

/**
 * 订单状态枚举：状态机的<b>唯一真相来源</b>，{@link #canTransitionTo} 就是全部合法迁移的代码表达。
 *
 * <p>主链：{@code CREATED → PENDING_PAY → PAID → CONFIRMED → CANCELLING → CANCELLED}。
 * 落库时用 {@link #name()} 字符串存 {@code orders.status}，因此<b>重命名枚举常量等同于数据迁移</b>，
 * 必须先改历史数据再改代码。
 *
 * <p>两个容易踩的点：
 * <ul>
 *   <li>{@link #PAID} 是<b>秒级瞬态</b>——outbox 每秒扫一次，支付成功后立刻推进到 {@link #CONFIRMED}，
 *       所以按 {@code status=PAID} 查列表基本查不到（前端“已支付”应该用 {@code CONFIRMED}）；</li>
 *   <li>{@link #PENDING_PAY} <b>不能主动取消</b>，只能由 {@code OrderTimeoutTask} 超时关单改成 {@link #CLOSED}。</li>
 * </ul>
 */
public enum OrderStatus {
    /** 已创建（下单事务内的瞬时态，随即 CAS 到 PENDING_PAY，正常不会在库里被读到）。 */
    CREATED,
    /** 待支付；超时 15 分钟未支付会被批量关单转为 CLOSED。 */
    PENDING_PAY,
    /** 已支付（内部中间态，仅表示回调已成功入账）；由 outbox 的 {@code ORDER_PAID} 推进为 CONFIRMED。 */
    PAID,
    /** 已确认（酒店侧已确认，用户可见的“已支付/待入住”）。 */
    CONFIRMED,
    /** 取消处理中（已受理取消，退款尚未终态）；此状态下再次取消会返回 {@code REFUND_IN_PROGRESS}。 */
    CANCELLING,
    /** 已取消（退款已成功结算）；终态。 */
    CANCELLED,
    /** 退款失败（下游连续失败，需人工介入）；可人工重试后退到 CANCELLED。 */
    REFUND_FAILED,
    /** 已关闭（未支付超时关单）；终态，与“已取消”区分开以免污染取消率统计。 */
    CLOSED;

    // 以下四个白名单用 List 预建，避免在 canTransitionTo 的 switch 里反复建集合（该方法在状态迁移热点路径上）。
    /** PENDING_PAY 的合法后继：支付成功进 PAID，超时进 CLOSED。 */
    private static final List<OrderStatus> PENDING_PAY_NEXT = Arrays.asList(PAID, CLOSED);
    /** PAID 的合法后继：酒店确认进 CONFIRMED，用户取消进 CANCELLING。 */
    private static final List<OrderStatus> PAID_NEXT = Arrays.asList(CONFIRMED, CANCELLING);
    /** CONFIRMED 的合法后继：只能取消。 */
    private static final List<OrderStatus> CONFIRMED_NEXT = Arrays.asList(CANCELLING);
    /** CANCELLING 的合法后继：退款成功进 CANCELLED，多次失败进 REFUND_FAILED。 */
    private static final List<OrderStatus> CANCELLING_NEXT = Arrays.asList(CANCELLED, REFUND_FAILED);
    /** REFUND_FAILED 的合法后继：人工重试成功后结算为 CANCELLED。 */
    private static final List<OrderStatus> REFUND_FAILED_NEXT = Arrays.asList(CANCELLED);

    /**
     * 判断当前状态能否迁移到 {@code next}。
     *
     * <p>只做<b>图上的可达性判定</b>，不涉及并发与数据一致性——真正的防并发靠
     * {@code TradeRepository.casOrderStatus}（{@code WHERE status=? AND version=?}）。
     * 两者是互补关系：这里挡“业务上不允许”，CAS 挡“并发下已被别人改掉”。
     *
     * @param next 目标状态，{@code null} 返回 {@code false}
     * @return 合法迁移返回 {@code true}；终态（CANCELLED / CLOSED）与未知状态一律 {@code false}
     */
    public boolean canTransitionTo(OrderStatus next) {
        return switch (this) {
            // CREATED 只在下单事务内出现：要么进入待支付，要么关单回滚
            case CREATED -> next == PENDING_PAY || next == CLOSED;
            case PENDING_PAY -> PENDING_PAY_NEXT.contains(next);
            case PAID -> PAID_NEXT.contains(next);
            case CONFIRMED -> CONFIRMED_NEXT.contains(next);
            case CANCELLING -> CANCELLING_NEXT.contains(next);
            case REFUND_FAILED -> REFUND_FAILED_NEXT.contains(next);
            // CANCELLED / CLOSED 是终态，不再允许任何迁移
            default -> false;
        };
    }
}
