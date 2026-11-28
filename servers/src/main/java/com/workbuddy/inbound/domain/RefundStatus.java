package com.workbuddy.inbound.domain;

public enum RefundStatus {
    INIT,
    PROCESSING,
    SUCCESS,
    FAILED;

    public boolean canTransitionTo(RefundStatus next) {
        return switch (this) {
            case INIT -> next == PROCESSING || next == FAILED;
            case PROCESSING -> next == SUCCESS || next == FAILED;
            case FAILED -> next == PROCESSING;
            default -> false;
        };
    }
}
