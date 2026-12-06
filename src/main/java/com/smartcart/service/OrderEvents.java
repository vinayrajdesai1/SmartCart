package com.smartcart.service;

/**
 * Events published inside an order transaction. Listeners run only after the
 * transaction commits, so nobody is ever told about an order that was rolled back.
 */
public final class OrderEvents {

    private OrderEvents() {
    }

    public record OrderPlaced(int orderId, int userId, String customerName, String total) {
    }

    public record OrderStatusChanged(int orderId, int userId, String status, String label) {
    }
}
