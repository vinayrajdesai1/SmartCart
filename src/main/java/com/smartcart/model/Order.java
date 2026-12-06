package com.smartcart.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class Order {
    private int orderId;
    private int userId;
    private String userName;
    private String userEmail;
    private BigDecimal subtotal;
    private BigDecimal totalDiscount;
    private BigDecimal gst;
    private BigDecimal finalAmount;
    private String customerType;
    private String couponCode;
    private String addressLine;
    private String city;
    private String state;
    private String pincode;
    private String phone;
    private String createdAt;
    private String orderSource = "CART";

    private String status;
    private String cancelReason;

    private List<OrderItem> items = new ArrayList<>();
    private List<StatusChange> history = new ArrayList<>();

    public int getOrderId() { return orderId; }
    public void setOrderId(int orderId) { this.orderId = orderId; }

    public int getUserId() { return userId; }
    public void setUserId(int userId) { this.userId = userId; }

    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }

    public String getUserEmail() { return userEmail; }
    public void setUserEmail(String userEmail) { this.userEmail = userEmail; }

    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }

    public BigDecimal getTotalDiscount() { return totalDiscount; }
    public void setTotalDiscount(BigDecimal totalDiscount) { this.totalDiscount = totalDiscount; }

    public BigDecimal getGst() { return gst; }
    public void setGst(BigDecimal gst) { this.gst = gst; }

    public BigDecimal getFinalAmount() { return finalAmount; }
    public void setFinalAmount(BigDecimal finalAmount) { this.finalAmount = finalAmount; }

    public String getCustomerType() { return customerType; }
    public void setCustomerType(String customerType) { this.customerType = customerType; }

    public String getCouponCode() { return couponCode; }
    public void setCouponCode(String couponCode) { this.couponCode = couponCode; }

    public String getAddressLine() { return addressLine; }
    public void setAddressLine(String addressLine) { this.addressLine = addressLine; }

    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public String getPincode() { return pincode; }
    public void setPincode(String pincode) { this.pincode = pincode; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getOrderSource() { return orderSource; }
    public void setOrderSource(String orderSource) { this.orderSource = orderSource; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getCancelReason() { return cancelReason; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }

    public List<OrderItem> getItems() { return items; }
    public void setItems(List<OrderItem> items) { this.items = items; }

    public List<StatusChange> getHistory() { return history; }
    public void setHistory(List<StatusChange> history) { this.history = history; }

    /* ---- Derived from the state machine, so the UI never has to guess ---- */

    public String getStatusLabel() {
        return parsedStatus().label();
    }

    public boolean isCancellable() {
        return parsedStatus().isCancellable();
    }

    /** The next forward status an admin can set, e.g. PACKED after PLACED. */
    public String getNextStatus() {
        OrderStatus next = parsedStatus().nextForwardStep();
        return next == null ? null : next.name();
    }

    public String getNextStatusLabel() {
        OrderStatus next = parsedStatus().nextForwardStep();
        return next == null ? null : next.label();
    }

    private OrderStatus parsedStatus() {
        try {
            return OrderStatus.parse(status);
        } catch (IllegalArgumentException e) {
            return OrderStatus.PLACED;
        }
    }
}
