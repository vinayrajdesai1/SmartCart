package com.smartcart.controller;

import com.smartcart.model.Bill;
import com.smartcart.model.Cart;
import com.smartcart.model.User;
import com.smartcart.service.CartService;
import com.smartcart.service.DiscountService;
import com.smartcart.web.Body;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/cart")
public class CartController {

    private final CartService cartService;
    private final DiscountService discountService;

    public CartController(CartService cartService, DiscountService discountService) {
        this.cartService = cartService;
        this.discountService = discountService;
    }

    @GetMapping
    public Cart get(HttpSession session, @AuthenticationPrincipal User user) {
        return cartService.refreshed(session, user);
    }

    @GetMapping("/bill")
    public Object bill(HttpSession session, @AuthenticationPrincipal User user) {
        Cart cart = cartService.refreshed(session, user);
        if (cart.isEmpty()) return Map.of("empty", true);
        try {
            return discountService.calculate(cart);
        } catch (IllegalArgumentException couponNoLongerValid) {
            // e.g. items were removed and the cart fell below the coupon minimum: drop the coupon
            cart.setCouponCode(null);
            Bill bill = discountService.calculate(cart);
            return bill;
        }
    }

    @PostMapping("/add")
    public Map<String, Object> add(@RequestBody Map<String, Object> body, HttpSession session,
                                   @AuthenticationPrincipal User user) {
        cartService.add(cartService.current(session, user), Body.required(body, "productId"), Body.integer(body, "quantity"));
        return Map.of("success", true);
    }

    @PutMapping("/update")
    public Map<String, Object> update(@RequestBody Map<String, Object> body, HttpSession session,
                                      @AuthenticationPrincipal User user) {
        cartService.update(cartService.current(session, user), Body.required(body, "productId"), Body.integer(body, "quantity"));
        return Map.of("success", true);
    }

    @DeleteMapping("/remove")
    public Map<String, Object> remove(@RequestParam String productId, HttpSession session,
                                      @AuthenticationPrincipal User user) {
        cartService.remove(cartService.current(session, user), productId);
        return Map.of("success", true);
    }
}
