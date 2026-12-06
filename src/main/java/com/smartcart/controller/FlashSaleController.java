package com.smartcart.controller;

import com.smartcart.model.FlashSale;
import com.smartcart.model.StockHold;
import com.smartcart.model.User;
import com.smartcart.service.FlashSaleService;
import com.smartcart.service.OrderService;
import com.smartcart.web.Body;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/flash")
public class FlashSaleController {

    private final FlashSaleService flashSales;
    private final Clock clock;

    public FlashSaleController(FlashSaleService flashSales, Clock clock) {
        this.flashSales = flashSales;
        this.clock = clock;
    }

    /**
     * Live and upcoming deals, the server's clock (so countdowns are right even
     * if the visitor's clock is off), and the visitor's own active reservations.
     */
    @GetMapping("/active")
    public Map<String, Object> active(@AuthenticationPrincipal User user) {
        List<Map<String, Object>> sales = new ArrayList<>();
        for (FlashSale s : flashSales.currentAndUpcoming()) {
            Map<String, Object> v = view(s, flashSales.phase(s));
            if (user != null) v.put("myUnits", flashSales.unitsTakenBy(s, user));
            sales.add(v);
        }
        Map<String, Object> res = new HashMap<>();
        res.put("serverTimeMs", clock.millis());
        res.put("sales", sales);
        res.put("holds", user == null ? List.of() : flashSales.activeHolds(user));
        return res;
    }

    /** Header Idempotency-Key: a random id the browser makes once per click, reused on retries. */
    @PostMapping("/{saleId}/reserve")
    public Map<String, Object> reserve(@PathVariable int saleId, @AuthenticationPrincipal User user,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                       @RequestBody(required = false) Map<String, Object> body) {
        StockHold hold = flashSales.reserve(saleId, user, Body.integer(body, "quantity", 1), key);
        return Map.of("success", true, "hold", hold, "serverTimeMs", clock.millis());
    }

    @PostMapping("/holds/{holdId}/checkout")
    public Map<String, Object> checkout(@PathVariable int holdId, @AuthenticationPrincipal User user,
                                        @RequestBody(required = false) Map<String, Object> body) {
        int orderId = flashSales.checkout(holdId, user, OrderService.Address.of(body));
        return Map.of("success", true, "orderId", orderId);
    }

    @PostMapping("/holds/{holdId}/release")
    public Map<String, Object> release(@PathVariable int holdId, @AuthenticationPrincipal User user) {
        flashSales.release(holdId, user);
        return Map.of("success", true);
    }

    static Map<String, Object> view(FlashSale s, String phase) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("saleId", s.getSaleId());
        m.put("productId", s.getProductId());
        m.put("productName", s.getProductName());
        m.put("category", s.getCategory());
        m.put("regularPrice", s.getRegularPrice());
        m.put("salePrice", s.getSalePrice());
        m.put("discountPercent", s.getDiscountPercent());
        m.put("totalQty", s.getTotalQty());
        m.put("claimedQty", s.getClaimedQty());
        m.put("soldQty", s.getSoldQty());
        m.put("remainingQty", s.getRemainingQty());
        m.put("perUserLimit", s.getPerUserLimit());
        m.put("startsAtMs", s.getStartsAtMs());
        m.put("endsAtMs", s.getEndsAtMs());
        m.put("startsAt", s.getStartsAt().toString());
        m.put("endsAt", s.getEndsAt().toString());
        m.put("phase", phase);
        return m;
    }
}
