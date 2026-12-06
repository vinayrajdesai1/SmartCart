package com.smartcart.controller;

import com.smartcart.dao.ReviewDAO;
import com.smartcart.model.User;
import com.smartcart.service.ReviewService;
import com.smartcart.web.Body;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/user/reviews")
public class ReviewController {

    private final ReviewService reviewService;
    private final ReviewDAO reviewDAO;

    public ReviewController(ReviewService reviewService, ReviewDAO reviewDAO) {
        this.reviewService = reviewService;
        this.reviewDAO = reviewDAO;
    }

    @PostMapping("/submit")
    public Map<String, Object> submit(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        reviewService.submit(user, Body.integer(body, "orderId"), Body.required(body, "productId"),
                Body.integer(body, "rating"), Body.str(body, "feedback"));
        return Map.of("success", true);
    }

    @GetMapping("/my")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal User user) {
        return reviewDAO.findByUser(user.getId());
    }
}
