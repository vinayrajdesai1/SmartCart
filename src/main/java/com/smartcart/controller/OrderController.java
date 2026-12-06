package com.smartcart.controller;

import com.smartcart.model.Order;
import com.smartcart.model.User;
import com.smartcart.service.LiveUpdateService;
import com.smartcart.service.OrderService;
import com.smartcart.web.Body;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/** A customer's own orders. */
@RestController
@RequestMapping("/api/user/orders")
public class OrderController {

    private final OrderService orderService;
    private final LiveUpdateService liveUpdates;

    public OrderController(OrderService orderService, LiveUpdateService liveUpdates) {
        this.orderService = orderService;
        this.liveUpdates = liveUpdates;
    }

    @GetMapping
    public List<Order> myOrders(@AuthenticationPrincipal User user) {
        return orderService.ordersFor(user);
    }

    @PostMapping("/cancel")
    public Map<String, Object> cancel(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        int orderId = Body.integer(body, "orderId");
        orderService.customerCancel(orderId, user, Body.str(body, "reason"));
        return Map.of("success", true, "orderId", orderId);
    }

    /** Live tracking: the browser keeps this open and receives "order-status" events. */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal User user) {
        return liveUpdates.subscribeCustomer(user.getId());
    }
}
