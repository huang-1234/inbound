package com.workbuddy.inbound.domain;

/**
 * 退款状态枚举，决定 {@code refunds.status} 的取值与合法迁移。
 *
 * <p>主链：{@code INIT → PROCESSING → SUCCESS}，任一环节失败可落到 {@code FAILED}，
 * 人工重试后允许 {@code FAILED → PROCESSING} 再走一次（这是它比订单状态机多出的一条回边）。
 *
 * <p>注意与订单状态是<b>两套独立的机器</b>：退款 {@code SUCCESS} 才会把订单推到 {@code CANCELLED}；
 * 退款 {@code FAILED} 则把订单推到 {@code REFUND_FAILED}。排查“取消后没退钱”时先看这里，再看订单。
 */
public enum RefundStatus {
    /** 已创建（取消受理，退款单落库但尚未提交给下游）。 */
    INIT,
    /** 退款处理中（已提交退款网关，等待异步结果）。 */
    PROCESSING,
    /** 退款成功（终态）；订单随后由 CAS 结算为 CANCELLED。 */
    SUCCESS,
    /** 退款失败（非终态）；下游重试 3 次仍失败后落此状态并告警，需人工介入重试。 */
    FAILED;

    /**
     * 判断当前状态能否迁移到 {@code next}。
     *
     * <p>同样只是状态图可达性判定，并发保护由退款单的 {@code version} CAS 负责。
     *
     * @param next 目标状态
     * @return 合法迁移返回 {@code true}；{@link #SUCCESS} 为终态，其余非法组合返回 {@code false}
     */
    public boolean canTransitionTo(RefundStatus next) {
        return switch (this) {
            // 刚创建：提交给网关进 PROCESSING，或提交前就失败
            case INIT -> next == PROCESSING || next == FAILED;
            // 处理中：拿到异步结果，成功或失败
            case PROCESSING -> next == SUCCESS || next == FAILED;
            // 失败后允许人工重试，重新进入处理中（唯一的一条回边）
            case FAILED -> next == PROCESSING;
            // SUCCESS 是终态
            default -> false;
        };
    }
}
