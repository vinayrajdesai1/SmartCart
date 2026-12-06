package com.smartcart.dao;

import com.smartcart.model.Product;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public class ProductDAO {

    private static final String COLUMNS = "product_id, name, category, price, stock, is_active";

    private static final RowMapper<Product> MAPPER = (rs, i) -> {
        Product p = new Product(
                rs.getString("product_id"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getBigDecimal("price"),
                rs.getInt("stock"));
        p.setActive(rs.getBoolean("is_active"));
        return p;
    };

    private final JdbcTemplate jdbc;

    public ProductDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Store customers see only active products. */
    public List<Product> getAllProducts() {
        return jdbc.query("SELECT " + COLUMNS + " FROM products WHERE is_active = TRUE ORDER BY product_id", MAPPER);
    }

    /** Admin sees all products, active and soft-deleted. */
    public List<Product> getAllProductsForAdmin() {
        return jdbc.query("SELECT " + COLUMNS + " FROM products ORDER BY product_id", MAPPER);
    }

    public Product getById(String productId) {
        List<Product> list = jdbc.query("SELECT " + COLUMNS + " FROM products WHERE product_id = ?", MAPPER, productId);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Only products a customer may buy: exists and not soft-deleted. */
    public Product getActiveById(String productId) {
        Product p = getById(productId);
        return (p == null || !p.isActive()) ? null : p;
    }

    /**
     * Atomically takes stock. The WHERE stock >= ? guard means two buyers can
     * never both take the last unit: the second UPDATE matches zero rows.
     */
    public boolean reduceStock(String productId, int qty) {
        return jdbc.update("UPDATE products SET stock = stock - ? WHERE product_id = ? AND stock >= ?",
                qty, productId, qty) == 1;
    }

    public void restoreStock(String productId, int qty) {
        jdbc.update("UPDATE products SET stock = stock + ? WHERE product_id = ?", qty, productId);
    }

    /* ---------------- Admin ---------------- */

    public boolean createProduct(String productId, String name, String category, BigDecimal price, int stock) {
        return jdbc.update("INSERT INTO products (product_id, name, category, price, stock, is_active) VALUES (?,?,?,?,?, TRUE)",
                productId, name, category, price, stock) == 1;
    }

    public boolean updateProduct(String productId, String name, String category, BigDecimal price, int stock) {
        return jdbc.update("UPDATE products SET name = ?, category = ?, price = ?, stock = ? WHERE product_id = ?",
                name, category, price, stock, productId) == 1;
    }

    /** Soft delete: the row stays so old orders still show the product name. */
    public boolean deleteProduct(String productId) {
        return jdbc.update("UPDATE products SET is_active = FALSE WHERE product_id = ?", productId) == 1;
    }

    public boolean restoreProduct(String productId) {
        return jdbc.update("UPDATE products SET is_active = TRUE WHERE product_id = ?", productId) == 1;
    }

    public long countProducts() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE is_active = TRUE", Long.class);
        return n == null ? 0 : n;
    }

    /** Next free id like P116, worked out in Java so it is database independent. */
    public String nextProductId() {
        List<String> ids = jdbc.queryForList("SELECT product_id FROM products", String.class);
        int max = 100;
        for (String id : ids) {
            if (id != null && id.length() > 1) {
                try {
                    max = Math.max(max, Integer.parseInt(id.substring(1)));
                } catch (NumberFormatException ignored) {
                    // ids that do not follow the P### pattern are skipped
                }
            }
        }
        return "P" + (max + 1);
    }
}
