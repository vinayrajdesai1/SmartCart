package com.smartcart.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A limited-quantity deal on one product for a fixed time window. */
public class FlashSale {
    private int saleId;
    private String productId;
    private String productName;
    private String category;
    private BigDecimal regularPrice;
    private BigDecimal salePrice;
    private int totalQty;
    private int claimedQty;
    private int soldQty;
    private int perUserLimit;
    private LocalDateTime startsAt;
    private LocalDateTime endsAt;

    public int getSaleId() { return saleId; }
    public void setSaleId(int saleId) { this.saleId = saleId; }
    public String getProductId() { return productId; }
    public void setProductId(String productId) { this.productId = productId; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public BigDecimal getRegularPrice() { return regularPrice; }
    public void setRegularPrice(BigDecimal regularPrice) { this.regularPrice = regularPrice; }
    public BigDecimal getSalePrice() { return salePrice; }
    public void setSalePrice(BigDecimal salePrice) { this.salePrice = salePrice; }
    public int getTotalQty() { return totalQty; }
    public void setTotalQty(int totalQty) { this.totalQty = totalQty; }
    public int getClaimedQty() { return claimedQty; }
    public void setClaimedQty(int claimedQty) { this.claimedQty = claimedQty; }
    public int getSoldQty() { return soldQty; }
    public void setSoldQty(int soldQty) { this.soldQty = soldQty; }
    public int getPerUserLimit() { return perUserLimit; }
    public void setPerUserLimit(int perUserLimit) { this.perUserLimit = perUserLimit; }
    public LocalDateTime getStartsAt() { return startsAt; }
    public void setStartsAt(LocalDateTime startsAt) { this.startsAt = startsAt; }
    public LocalDateTime getEndsAt() { return endsAt; }
    public void setEndsAt(LocalDateTime endsAt) { this.endsAt = endsAt; }

    /** Epoch millis, so browsers in any time zone count down correctly. */
    public long getStartsAtMs() { return toEpochMs(startsAt); }
    public long getEndsAtMs() { return toEpochMs(endsAt); }

    static long toEpochMs(LocalDateTime t) {
        return t == null ? 0 : t.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    public int getRemainingQty() {
        return Math.max(0, totalQty - claimedQty);
    }

    public int getDiscountPercent() {
        if (regularPrice == null || salePrice == null || regularPrice.signum() <= 0) return 0;
        return regularPrice.subtract(salePrice)
                .multiply(BigDecimal.valueOf(100))
                .divide(regularPrice, 0, java.math.RoundingMode.HALF_UP)
                .intValue();
    }

    /** UPCOMING, LIVE, SOLD_OUT or ENDED, relative to the given time. */
    public String phaseAt(LocalDateTime now) {
        if (now.isBefore(startsAt)) return "UPCOMING";
        if (!now.isBefore(endsAt)) return "ENDED";
        if (getRemainingQty() == 0) return "SOLD_OUT";
        return "LIVE";
    }
}
