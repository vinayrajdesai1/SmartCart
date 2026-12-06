package com.smartcart.unit;

import com.smartcart.dao.CouponDAO;
import com.smartcart.model.*;
import com.smartcart.service.DiscountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** The pricing rules, in the order they stack: bulk → category → membership → coupon → GST. */
class DiscountServiceTest {

    private CouponDAO coupons;
    private DiscountService service;

    @BeforeEach
    void setUp() {
        coupons = mock(CouponDAO.class);
        service = new DiscountService(coupons);
    }

    private static Cart cart(String type, CartItem... items) {
        Cart c = new Cart();
        c.setCustomerType(type);
        for (CartItem i : items) c.getItems().add(i);
        return c;
    }

    private static CartItem item(String category, String price, int qty) {
        return new CartItem(new Product("P1", "Thing", category, new BigDecimal(price), 100), qty);
    }

    private static void money(BigDecimal actual, String expected) {
        assertThat(actual).isEqualByComparingTo(expected);
    }

    @Test
    void plainCartOnlyAddsGst() {
        Bill b = service.calculate(cart("REGULAR", item("Home", "1000", 1)));
        money(b.getSubtotal(), "1000");
        money(b.getGst(), "180.00");
        money(b.getFinalAmount(), "1180.00");
    }

    @Test
    void fiveOrMoreOfOneItemGetsFivePercentBulkDiscount() {
        Bill b = service.calculate(cart("REGULAR", item("Stationery", "200", 5)));
        money(b.getBulkDiscount(), "50.00");                 // 5% of 1000
        money(b.getFinalAmount(), "1121.00");                // (1000 - 50) * 1.18
    }

    @Test
    void electronicsOverFiveThousandGetsCategoryDiscount() {
        Bill under = service.calculate(cart("REGULAR", item("Electronics", "5000", 1)));
        money(under.getCategoryDiscount(), "0");            // must be strictly above 5000
        Bill over = service.calculate(cart("REGULAR", item("Electronics", "6000", 1)));
        money(over.getCategoryDiscount(), "300.00");
    }

    @Test
    void membershipDiscountAppliesAfterBulkAndCategory() {
        Bill vip = service.calculate(cart("VIP", item("Home", "1000", 1)));
        money(vip.getCustomerDiscount(), "100.00");
        Bill premium = service.calculate(cart("PREMIUM", item("Home", "1000", 1)));
        money(premium.getCustomerDiscount(), "50.00");
    }

    @Test
    void percentCouponIsCappedAtMaxDiscount() {
        when(coupons.getByCode("SAVE15")).thenReturn(
                new Coupon("SAVE15", "PERCENT", new BigDecimal("15"), new BigDecimal("1000"), new BigDecimal("500"), false));
        Cart c = cart("REGULAR", item("Furniture", "8000", 1));
        c.setCouponCode("SAVE15");
        Bill b = service.calculate(c);
        money(b.getCouponDiscount(), "500");                // 15% of 8000 = 1200, capped
        money(b.getFinalAmount(), "8850.00");               // 7500 * 1.18
    }

    @Test
    void couponBelowMinimumIsRejected() {
        when(coupons.getByCode("BIG")).thenReturn(
                new Coupon("BIG", "FLAT", new BigDecimal("300"), new BigDecimal("5000"), new BigDecimal("300"), false));
        Cart c = cart("REGULAR", item("Home", "1000", 1));
        c.setCouponCode("BIG");
        assertThatThrownBy(() -> service.calculate(c)).hasMessageContaining("minimum");
    }

    @Test
    void vipOnlyCouponRejectedForOthers() {
        when(coupons.getByCode("VIP20")).thenReturn(
                new Coupon("VIP20", "PERCENT", new BigDecimal("20"), BigDecimal.ZERO, new BigDecimal("2000"), true));
        Cart c = cart("PREMIUM", item("Home", "1000", 1));
        c.setCouponCode("VIP20");
        assertThatThrownBy(() -> service.calculate(c)).hasMessageContaining("VIP");
    }

    @Test
    void unknownCouponRejected() {
        Cart c = cart("REGULAR", item("Home", "1000", 1));
        c.setCouponCode("NOPE");
        assertThatThrownBy(() -> service.calculate(c)).hasMessageContaining("Invalid coupon");
    }

    @Test
    void flatCouponLargerThanTotalNeverGoesNegative() {
        when(coupons.getByCode("HUGE")).thenReturn(
                new Coupon("HUGE", "FLAT", new BigDecimal("5000"), BigDecimal.ZERO, new BigDecimal("5000"), false));
        Cart c = cart("REGULAR", item("Home", "100", 1));
        c.setCouponCode("HUGE");
        money(service.calculate(c).getFinalAmount(), "0");
    }

    @Test
    void emptyCartIsAllZero() {
        money(service.calculate(new Cart()).getFinalAmount(), "0");
        money(service.calculate(null).getFinalAmount(), "0");
    }
}
