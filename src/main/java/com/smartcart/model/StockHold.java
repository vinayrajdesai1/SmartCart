package com.smartcart.model;

import java.time.LocalDateTime;

/** Units of a flash sale reserved for one buyer until {@code expiresAt}. */
public class StockHold {
    public static final String HELD = "HELD";
    public static final String CONSUMED = "CONSUMED";
    public static final String RELEASED = "RELEASED";
    public static final String EXPIRED = "EXPIRED";

    private int holdId;
    private int saleId;
    private int userId;
    private int quantity;
    private String status;
    private LocalDateTime expiresAt;
    private Integer orderId;

    public int getHoldId() { return holdId; }
    public void setHoldId(int holdId) { this.holdId = holdId; }
    public int getSaleId() { return saleId; }
    public void setSaleId(int saleId) { this.saleId = saleId; }
    public int getUserId() { return userId; }
    public void setUserId(int userId) { this.userId = userId; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public long getExpiresAtMs() { return FlashSale.toEpochMs(expiresAt); }
    public Integer getOrderId() { return orderId; }
    public void setOrderId(Integer orderId) { this.orderId = orderId; }
}
