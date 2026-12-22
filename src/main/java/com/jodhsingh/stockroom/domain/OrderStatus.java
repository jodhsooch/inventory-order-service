package com.jodhsingh.stockroom.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Order lifecycle as an explicit state machine, so invalid transitions
 * (shipping a cancelled order, cancelling a delivered one) are rejected
 * in one place instead of being checked ad hoc in every caller.
 *
 * <pre>
 * PENDING -&gt; CONFIRMED -&gt; SHIPPED -&gt; DELIVERED
 *    |            |
 *    +------------+--&gt; CANCELLED   (reserved stock is returned)
 * </pre>
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    SHIPPED,
    DELIVERED,
    CANCELLED;

    public boolean canTransitionTo(OrderStatus target) {
        return switch (this) {
            case PENDING -> target == CONFIRMED || target == CANCELLED;
            case CONFIRMED -> target == SHIPPED || target == CANCELLED;
            case SHIPPED -> target == DELIVERED;
            case DELIVERED, CANCELLED -> false;
        };
    }

    public Set<OrderStatus> allowedTransitions() {
        Set<OrderStatus> allowed = EnumSet.noneOf(OrderStatus.class);
        for (OrderStatus candidate : values()) {
            if (canTransitionTo(candidate)) {
                allowed.add(candidate);
            }
        }
        return allowed;
    }
}
