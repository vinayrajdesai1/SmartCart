package com.smartcart.service;

import com.smartcart.dao.OrderDAO;
import com.smartcart.dao.ReviewDAO;
import com.smartcart.model.Order;
import com.smartcart.model.OrderStatus;
import com.smartcart.model.User;
import com.smartcart.web.NotFoundException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/** Verified-buyer reviews: only for products in your own delivered order, once per product. */
@Service
public class ReviewService {

    private final ReviewDAO reviewDAO;
    private final OrderDAO orderDAO;
    private final Clock clock;

    public ReviewService(ReviewDAO reviewDAO, OrderDAO orderDAO, Clock clock) {
        this.reviewDAO = reviewDAO;
        this.orderDAO = orderDAO;
        this.clock = clock;
    }

    @Transactional
    public void submit(User user, int orderId, String productId, int rating, String feedback) {
        if (rating < 1 || rating > 5) throw new IllegalArgumentException("Rating must be between 1 and 5");
        productId = productId == null ? "" : productId.trim();
        String text = feedback == null ? "" : feedback.trim();
        if (text.length() > 500) text = text.substring(0, 500);

        Order order = orderDAO.findById(orderId);
        if (order == null || order.getUserId() != user.getId()) throw new NotFoundException("Order not found");
        if (!OrderStatus.DELIVERED.name().equals(order.getStatus()))
            throw new IllegalArgumentException("You can review only after the order is delivered");
        if (!orderDAO.orderContainsProduct(orderId, productId))
            throw new IllegalArgumentException("Product is not part of this order");
        if (reviewDAO.hasReviewed(user.getId(), productId))
            throw new IllegalArgumentException("You have already reviewed this product");
        try {
            reviewDAO.insert(orderId, productId, user.getId(), user.getName(), rating, text, LocalDateTime.now(clock));
        } catch (DuplicateKeyException race) {
            throw new IllegalArgumentException("You have already reviewed this product");
        }
    }
}
