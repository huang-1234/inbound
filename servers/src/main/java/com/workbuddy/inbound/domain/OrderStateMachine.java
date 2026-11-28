package com.workbuddy.inbound.domain;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
public class OrderStateMachine {

    public void transition(Model.Order order, OrderStatus from, OrderStatus to, String event, long at) {
        if (order == null) throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        OrderStatus current;
        try {
            current = OrderStatus.valueOf(order.getStatus());
        } catch (RuntimeException e) {
            throw new BizException(ErrorCode.ORDER_STATUS_CONFLICT);
        }
        if (current != from || !current.canTransitionTo(to)) {
            Map<String, Object> params = new HashMap<>();
            params.put("currentStatus", current.name());
            throw new BizException(ErrorCode.ORDER_STATUS_CONFLICT, params);
        }
        order.setStatus(to.name());
        order.setVersion(order.getVersion() + 1);
        order.setUpdatedAt(at);
    }
}
