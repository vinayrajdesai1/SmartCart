package com.smartcart.controller;

import com.smartcart.dao.CouponDAO;
import com.smartcart.model.Cart;
import com.smartcart.model.Coupon;
import com.smartcart.model.User;
import com.smartcart.service.CartService;
import com.smartcart.service.DiscountService;
import com.smartcart.web.Body;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/coupon")
public class CouponController {

    private final CouponDAO couponDAO;
    private final DiscountService discountService;
    private final CartService cartService;

    public CouponController(CouponDAO couponDAO, DiscountService discountService, CartService cartService) {
        this.couponDAO = couponDAO;
        this.discountService = discountService;
        this.cartService = cartService;
    }

    @PostMapping
    public Map<String, Object> apply(@RequestBody Map<String, Object> body, HttpSession session,
                                     @AuthenticationPrincipal User user) {
        String code = Body.str(body, "code").toUpperCase();
        if (!code.matches("^[A-Z0-9]{1,20}$"))
            throw new IllegalArgumentException("Coupon code must contain only A–Z and 0–9");

        Coupon c = couponDAO.getByCode(code);
        if (c == null) throw new IllegalArgumentException("Invalid coupon");

        Cart cart = cartService.refreshed(session, user);
        if (cart.isEmpty()) throw new IllegalArgumentException("Your bag is empty");
        if (c.isVipOnly() && !"VIP".equals(cart.getCustomerType()))
            throw new IllegalArgumentException("Coupon is for VIP customers only");

        // Try the coupon; if the discount engine rejects it, keep the previous one.
        String previous = cart.getCouponCode();
        cart.setCouponCode(code);
        try {
            discountService.calculate(cart);
        } catch (IllegalArgumentException e) {
            cart.setCouponCode(previous);
            throw e;
        }
        return Map.of("success", true, "code", code);
    }
}
