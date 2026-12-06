package com.smartcart.dao;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class ReviewDAO {

    private final JdbcTemplate jdbc;

    public ReviewDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> findByProduct(String productId) {
        return jdbc.query(
                "SELECT review_id, user_name, rating, feedback, created_at FROM reviews " +
                "WHERE product_id = ? ORDER BY created_at DESC, review_id DESC",
                (rs, i) -> {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("reviewId", rs.getInt("review_id"));
                    r.put("userName", rs.getString("user_name"));
                    r.put("rating", rs.getInt("rating"));
                    r.put("feedback", rs.getString("feedback"));
                    r.put("createdAt", OrderDAO.formatTs(rs.getTimestamp("created_at")));
                    return r;
                }, productId);
    }

    public Map<String, Object> ratingSummary(String productId) {
        return jdbc.queryForObject(
                "SELECT AVG(rating) AS avg_rating, COUNT(*) AS cnt FROM reviews WHERE product_id = ?",
                (rs, i) -> {
                    int count = rs.getInt("cnt");
                    double avg = count > 0 ? rs.getDouble("avg_rating") : 0.0;
                    return Map.<String, Object>of("average", Math.round(avg * 10.0) / 10.0, "count", count);
                }, productId);
    }

    public List<Map<String, Object>> findByUser(int userId) {
        return jdbc.query("SELECT order_id, product_id, rating, feedback FROM reviews WHERE user_id = ?",
                (rs, i) -> {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("orderId", rs.getInt("order_id"));
                    r.put("productId", rs.getString("product_id"));
                    r.put("rating", rs.getInt("rating"));
                    r.put("feedback", rs.getString("feedback"));
                    return r;
                }, userId);
    }

    public boolean hasReviewed(int userId, String productId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM reviews WHERE user_id = ? AND product_id = ?",
                Long.class, userId, productId);
        return n != null && n > 0;
    }

    public void insert(int orderId, String productId, int userId, String userName, int rating, String feedback,
                       LocalDateTime at) {
        jdbc.update("INSERT INTO reviews (order_id, product_id, user_id, user_name, rating, feedback, created_at) " +
                    "VALUES (?,?,?,?,?,?,?)",
                orderId, productId, userId, userName, rating, feedback, Timestamp.valueOf(at));
    }
}
