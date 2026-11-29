package com.workbuddy.inbound.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderStatusTest {

    @Test
    void allowsDocumentedTransitions() {
        assertTrue(OrderStatus.CREATED.canTransitionTo(OrderStatus.PENDING_PAY));
        assertTrue(OrderStatus.PENDING_PAY.canTransitionTo(OrderStatus.PAID));
        assertTrue(OrderStatus.PENDING_PAY.canTransitionTo(OrderStatus.CLOSED));
        assertTrue(OrderStatus.PAID.canTransitionTo(OrderStatus.CONFIRMED));
        assertTrue(OrderStatus.PAID.canTransitionTo(OrderStatus.CANCELLING));
        assertTrue(OrderStatus.CONFIRMED.canTransitionTo(OrderStatus.CANCELLING));
        assertTrue(OrderStatus.CANCELLING.canTransitionTo(OrderStatus.CANCELLED));
        assertTrue(OrderStatus.CANCELLING.canTransitionTo(OrderStatus.REFUND_FAILED));
        assertTrue(OrderStatus.REFUND_FAILED.canTransitionTo(OrderStatus.CANCELLED));
    }

    @Test
    void rejectsTerminalAndSkippedTransitions() {
        assertFalse(OrderStatus.CANCELLED.canTransitionTo(OrderStatus.CANCELLING));
        assertFalse(OrderStatus.CLOSED.canTransitionTo(OrderStatus.PAID));
        assertFalse(OrderStatus.PENDING_PAY.canTransitionTo(OrderStatus.CONFIRMED));
        assertFalse(OrderStatus.CREATED.canTransitionTo(OrderStatus.PAID));
        assertFalse(OrderStatus.REFUND_FAILED.canTransitionTo(OrderStatus.CANCELLING));
    }
}
