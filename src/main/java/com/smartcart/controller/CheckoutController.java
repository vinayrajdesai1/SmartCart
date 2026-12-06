package com.smartcart.controller;

import com.smartcart.model.Cart;
import com.smartcart.model.User;
import com.smartcart.service.CartService;
import com.smartcart.service.OrderService;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/checkout")
public class CheckoutController {

    private final OrderService orderService;
    private final CartService cartService;

    public CheckoutController(OrderService orderService, CartService cartService) {
        this.orderService = orderService;
        this.cartService = cartService;
    }

    @PostMapping
    public Map<String, Object> checkout(@RequestBody(required = false) Map<String, Object> body, HttpSession session,
                                        @AuthenticationPrincipal User user) {
        Cart cart = cartService.current(session, user);
        OrderService.Placed placed = orderService.placeFromCart(cart, user, OrderService.Address.of(body));
        // Only empty the bag once the order transaction has committed.
        cart.clear();

        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        res.put("orderId", placed.orderId());
        res.put("bill", placed.bill());
        return res;
    }
}
