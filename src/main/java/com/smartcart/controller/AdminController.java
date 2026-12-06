package com.smartcart.controller;

import com.smartcart.dao.OrderDAO;
import com.smartcart.dao.ProductDAO;
import com.smartcart.dao.UserDAO;
import com.smartcart.model.*;
import com.smartcart.service.AnalyticsService;
import com.smartcart.service.FlashSaleService;
import com.smartcart.service.LiveUpdateService;
import com.smartcart.service.OrderService;
import com.smartcart.web.Body;
import com.smartcart.web.NotFoundException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Admin API. SecurityConfig only lets ROLE_ADMIN reach /api/admin/**. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private static final Set<String> CATEGORIES = Set.of("Electronics", "Accessories", "Furniture", "Home", "Stationery");

    private final ProductDAO productDAO;
    private final OrderDAO orderDAO;
    private final UserDAO userDAO;
    private final OrderService orderService;
    private final FlashSaleService flashSales;
    private final AnalyticsService analytics;
    private final LiveUpdateService liveUpdates;
    private final Clock clock;

    public AdminController(ProductDAO productDAO, OrderDAO orderDAO, UserDAO userDAO, OrderService orderService,
                           FlashSaleService flashSales, AnalyticsService analytics, LiveUpdateService liveUpdates,
                           Clock clock) {
        this.productDAO = productDAO;
        this.orderDAO = orderDAO;
        this.userDAO = userDAO;
        this.orderService = orderService;
        this.flashSales = flashSales;
        this.analytics = analytics;
        this.liveUpdates = liveUpdates;
        this.clock = clock;
    }

    /* ---------------- Dashboard ---------------- */

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        Map<String, Object> totals = orderDAO.totals();
        Map<String, Object> res = new HashMap<>();
        res.put("totalProducts", productDAO.countProducts());
        res.put("totalOrders", totals.get("orders"));
        res.put("totalRevenue", OrderDAO.toMoney(totals.get("revenue")));
        res.put("totalUsers", userDAO.countUsers());
        return res;
    }

    @GetMapping("/analytics")
    public Map<String, Object> analytics(@RequestParam(defaultValue = "30") int days) {
        return analytics.report(days);
    }

    @GetMapping("/orders/export.csv")
    public void exportCsv(HttpServletResponse response) throws IOException {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"smartcart-orders-" + LocalDate.now(clock) + ".csv\"");
        Writer out = new java.io.OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        out.write('﻿'); // BOM so Excel opens ₹ and names correctly
        analytics.writeOrdersCsv(out);
        out.flush();
    }

    /* ---------------- Orders ---------------- */

    @GetMapping("/orders")
    public List<Order> orders() {
        return orderService.allOrders();
    }

    /** Body: {"status": "PACKED" | "SHIPPED" | "OUT_FOR_DELIVERY" | "DELIVERED" | "CANCELLED", "note": "..."} */
    @PostMapping("/orders/{orderId}/status")
    public Order changeStatus(@PathVariable int orderId, @RequestBody Map<String, Object> body,
                              @AuthenticationPrincipal User admin) {
        OrderStatus target = OrderStatus.parse(Body.str(body, "status"));
        return orderService.adminChangeStatus(orderId, target, admin, Body.str(body, "note"));
    }

    @GetMapping(value = "/orders/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return liveUpdates.subscribeAdmin();
    }

    /* ---------------- Products ---------------- */

    @GetMapping("/products")
    public List<Product> products() {
        return productDAO.getAllProductsForAdmin();
    }

    @GetMapping("/next-id")
    public Map<String, Object> nextId() {
        return Map.of("productId", productDAO.nextProductId());
    }

    @PostMapping("/product/create")
    public Map<String, Object> createProduct(@RequestBody Map<String, Object> body) {
        String id = Body.required(body, "productId").toUpperCase();
        if (!id.matches("^P\\d{3,6}$")) throw new IllegalArgumentException("Product ID must look like P116");
        ProductInput in = ProductInput.from(body);
        if (productDAO.getById(id) != null) throw new IllegalArgumentException("Product ID already exists");
        productDAO.createProduct(id, in.name, in.category, in.price, in.stock);
        return Map.of("success", true, "productId", id);
    }

    @PostMapping("/product/update")
    public Map<String, Object> updateProduct(@RequestBody Map<String, Object> body) {
        String id = Body.required(body, "productId");
        ProductInput in = ProductInput.from(body);
        if (!productDAO.updateProduct(id, in.name, in.category, in.price, in.stock))
            throw new NotFoundException("Product not found");
        return Map.of("success", true);
    }

    @DeleteMapping("/product")
    public Map<String, Object> deleteProduct(@RequestParam String productId) {
        if (!productDAO.deleteProduct(productId)) throw new NotFoundException("Product not found");
        return Map.of("success", true);
    }

    @PostMapping("/product/restore")
    public Map<String, Object> restoreProduct(@RequestBody Map<String, Object> body) {
        if (!productDAO.restoreProduct(Body.required(body, "productId"))) throw new NotFoundException("Product not found");
        return Map.of("success", true);
    }

    private record ProductInput(String name, String category, BigDecimal price, int stock) {
        static ProductInput from(Map<String, Object> body) {
            String name = Body.required(body, "name");
            String category = Body.required(body, "category");
            BigDecimal price = Body.money(body, "price");
            int stock = Body.integer(body, "stock");
            if (name.length() > 100) throw new IllegalArgumentException("Name is too long");
            if (!CATEGORIES.contains(category)) throw new IllegalArgumentException("Unknown category");
            if (price.signum() <= 0) throw new IllegalArgumentException("Price must be above zero");
            if (price.compareTo(new BigDecimal("10000000")) >= 0) throw new IllegalArgumentException("Price is too high");
            if (stock < 0) throw new IllegalArgumentException("Stock cannot be negative");
            return new ProductInput(name, category, price, stock);
        }
    }

    /* ---------------- Flash sales ---------------- */

    @GetMapping("/flash-sales")
    public Map<String, Object> flashSaleList() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (FlashSale s : flashSales.allSales()) list.add(FlashSaleController.view(s, flashSales.phase(s)));
        return Map.of("sales", list, "serverTimeMs", clock.millis());
    }

    /**
     * Body: productId, salePrice, quantity, perUserLimit, durationMinutes,
     * and optional startsAtMs (epoch millis; omitted = start now).
     */
    @PostMapping("/flash-sales")
    public Map<String, Object> createFlashSale(@RequestBody Map<String, Object> body) {
        LocalDateTime startsAt = null;
        String startsAtMs = Body.str(body, "startsAtMs");
        if (!startsAtMs.isEmpty()) {
            try {
                startsAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(startsAtMs)), ZoneId.systemDefault());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid start time");
            }
        }
        FlashSale sale = flashSales.createSale(
                Body.required(body, "productId"),
                Body.money(body, "salePrice"),
                Body.integer(body, "quantity"),
                Body.integer(body, "perUserLimit", 1),
                startsAt,
                Body.integer(body, "durationMinutes"));
        return Map.of("success", true, "sale", FlashSaleController.view(sale, flashSales.phase(sale)));
    }

    @PostMapping("/flash-sales/{saleId}/end")
    public Map<String, Object> endFlashSale(@PathVariable int saleId) {
        flashSales.endSale(saleId);
        return Map.of("success", true);
    }
}
