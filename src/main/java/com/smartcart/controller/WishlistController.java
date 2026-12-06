package com.smartcart.controller;

import com.smartcart.dao.ProductDAO;
import com.smartcart.dao.WishlistDAO;
import com.smartcart.model.User;
import com.smartcart.web.Body;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/user/wishlist")
public class WishlistController {

    private final WishlistDAO wishlistDAO;
    private final ProductDAO productDAO;
    private final Clock clock;

    public WishlistController(WishlistDAO wishlistDAO, ProductDAO productDAO, Clock clock) {
        this.wishlistDAO = wishlistDAO;
        this.productDAO = productDAO;
        this.clock = clock;
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal User user) {
        return wishlistDAO.products(user.getId());
    }

    /** Public: guests simply get an empty list, so product cards can render hearts either way. */
    @GetMapping("/ids")
    public List<String> ids(@AuthenticationPrincipal User user) {
        return user == null ? List.of() : wishlistDAO.productIds(user.getId());
    }

    @PostMapping("/add")
    public Map<String, Object> add(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        String productId = Body.required(body, "productId");
        if (productDAO.getActiveById(productId) == null) throw new IllegalArgumentException("Product not found");
        wishlistDAO.add(user.getId(), productId, LocalDateTime.now(clock));
        return Map.of("success", true);
    }

    @PostMapping("/remove")
    public Map<String, Object> remove(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        wishlistDAO.remove(user.getId(), Body.required(body, "productId"));
        return Map.of("success", true);
    }
}
