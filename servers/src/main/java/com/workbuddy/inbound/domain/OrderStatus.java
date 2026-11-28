package com.workbuddy.inbound.domain;

import java.util.Arrays;
import java.util.List;

public enum OrderStatus {
    CREATED,
    PENDING_PAY,
    PAID,
    CONFIRMED,
    CANCELLING,
    CANCELLED,
    REFUND_FAILED,
    CLOSED;

    private static final List<OrderStatus> PENDING_PAY_NEXT = Arrays.asList(PAID, CLOSED);
    private static final List<OrderStatus> PAID_NEXT = Arrays.asList(CONFIRMED, CANCELLING);
    private static final List<OrderStatus> CONFIRMED_NEXT = Arrays.asList(CANCELLING);
    private static final List<OrderStatus> CANCELLING_NEXT = Arrays.asList(CANCELLED, REFUND_FAILED);
    private static final List<OrderStatus> REFUND_FAILED_NEXT = Arrays.asList(CANCELLED);

    public boolean canTransitionTo(OrderStatus next) {
        return switch (this) {
            case CREATED -> next == PENDING_PAY || next == CLOSED;
            case PENDING_PAY -> PENDING_PAY_NEXT.contains(next);
            case PAID -> PAID_NEXT.contains(next);
            case CONFIRMED -> CONFIRMED_NEXT.contains(next);
            case CANCELLING -> CANCELLING_NEXT.contains(next);
            case REFUND_FAILED -> REFUND_FAILED_NEXT.contains(next);
            default -> false;
        };
    }
}
