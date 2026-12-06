package com.smartcart.dao;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class WishlistDAO {

    private final JdbcTemplate jdbc;

    public WishlistDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Adding something that is already saved is not an error. */
    public void add(int userId, String productId, LocalDateTime at) {
        try {
            jdbc.update("INSERT INTO wishlist (user_id, product_id, added_at) VALUES (?,?,?)",
                    userId, productId, Timestamp.valueOf(at));
        } catch (DuplicateKeyException alreadySaved) {
            // primary key (user_id, product_id) already exists: nothing to do
        }
    }

    public void remove(int userId, String productId) {
        jdbc.update("DELETE FROM wishlist WHERE user_id = ? AND product_id = ?", userId, productId);
    }

    public List<String> productIds(int userId) {
        return jdbc.queryForList("SELECT product_id FROM wishlist WHERE user_id = ?", String.class, userId);
    }

    /** Saved products that are still on sale (soft-deleted ones are hidden). */
    public List<Map<String, Object>> products(int userId) {
        return jdbc.query(
                "SELECT p.product_id, p.name, p.category, p.price, p.stock FROM wishlist w " +
                "JOIN products p ON p.product_id = w.product_id " +
                "WHERE w.user_id = ? AND p.is_active = TRUE ORDER BY w.added_at DESC",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("productId", rs.getString("product_id"));
                    m.put("name", rs.getString("name"));
                    m.put("category", rs.getString("category"));
                    m.put("price", rs.getBigDecimal("price"));
                    m.put("stock", rs.getInt("stock"));
                    return m;
                }, userId);
    }
}
