package com.smartcart.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Order lifecycle as a state machine.
 *
 *   PLACED -> PACKED -> SHIPPED -> OUT_FOR_DELIVERY -> DELIVERED
 *      \         \
 *       +---------+--> CANCELLED   (only before the parcel leaves the warehouse)
 *
 * Every transition goes through {@link #canMoveTo}, so an order can never jump
 * from PLACED straight to DELIVERED or be cancelled after it has shipped.
 */
public enum OrderStatus {
    PLACED("Order placed"),
    PACKED("Packed"),
    SHIPPED("Shipped"),
    OUT_FOR_DELIVERY("Out for delivery"),
    DELIVERED("Delivered"),
    CANCELLED("Cancelled");

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The statuses this one may move to next. */
    public Set<OrderStatus> nextStatuses() {
        return switch (this) {
            case PLACED -> EnumSet.of(PACKED, CANCELLED);
            case PACKED -> EnumSet.of(SHIPPED, CANCELLED);
            case SHIPPED -> EnumSet.of(OUT_FOR_DELIVERY);
            case OUT_FOR_DELIVERY -> EnumSet.of(DELIVERED);
            case DELIVERED, CANCELLED -> EnumSet.noneOf(OrderStatus.class);
        };
    }

    public boolean canMoveTo(OrderStatus target) {
        return nextStatuses().contains(target);
    }

    public boolean isCancellable() {
        return canMoveTo(CANCELLED);
    }

    public boolean isFinal() {
        return nextStatuses().isEmpty();
    }

    /** The normal forward step (ignoring cancellation), or null at the end of the line. */
    public OrderStatus nextForwardStep() {
        return switch (this) {
            case PLACED -> PACKED;
            case PACKED -> SHIPPED;
            case SHIPPED -> OUT_FOR_DELIVERY;
            case OUT_FOR_DELIVERY -> DELIVERED;
            case DELIVERED, CANCELLED -> null;
        };
    }

    public static OrderStatus parse(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Status is required");
        try {
            return OrderStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown order status: " + value);
        }
    }
}
