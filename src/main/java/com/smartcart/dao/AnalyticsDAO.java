package com.smartcart.dao;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reporting queries for the admin dashboard. Several use SQL window
 * functions (RANK, ROW_NUMBER, SUM ... OVER) so the database does the
 * ranking and running totals in one pass instead of Java loops.
 * Cancelled orders never count as sales.
 */
@Repository
public class AnalyticsDAO {

    private static final String LIVE = "o.status <> 'CANCELLED'";

    private final JdbcTemplate jdbc;

    public AnalyticsDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record DayRow(LocalDate day, long orders, BigDecimal revenue, BigDecimal runningRevenue) {
    }

    /** Revenue per day plus a running total (SUM ... OVER ORDER BY day). */
    public List<DayRow> revenueByDay(LocalDateTime from, LocalDateTime to) {
        return jdbc.query(
                "SELECT sale_day, orders, revenue, SUM(revenue) OVER (ORDER BY sale_day) AS running_revenue FROM (" +
                "  SELECT CAST(o.created_at AS DATE) AS sale_day, COUNT(*) AS orders, SUM(o.final_amount) AS revenue " +
                "  FROM orders o WHERE " + LIVE + " AND o.created_at >= ? AND o.created_at < ? " +
                "  GROUP BY CAST(o.created_at AS DATE)" +
                ") t ORDER BY sale_day",
                (rs, i) -> new DayRow(rs.getDate("sale_day").toLocalDate(), rs.getLong("orders"),
                        rs.getBigDecimal("revenue"), rs.getBigDecimal("running_revenue")),
                ts(from), ts(to));
    }

    /** Totals for a period: orders, revenue, distinct customers, discounts given. */
    public Map<String, Object> periodTotals(LocalDateTime from, LocalDateTime to) {
        return jdbc.queryForMap(
                "SELECT COUNT(*) AS orders, COALESCE(SUM(o.final_amount), 0) AS revenue, " +
                "COUNT(DISTINCT o.user_id) AS customers, COALESCE(SUM(o.total_discount), 0) AS discounts " +
                "FROM orders o WHERE " + LIVE + " AND o.created_at >= ? AND o.created_at < ?",
                ts(from), ts(to));
    }

    public long cancelledCount(LocalDateTime from, LocalDateTime to) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE status = 'CANCELLED' AND created_at >= ? AND created_at < ?",
                Long.class, ts(from), ts(to));
        return n == null ? 0 : n;
    }

    /** Best sellers ranked by revenue with RANK(), and each one's share of the total. */
    public List<Map<String, Object>> topProducts(LocalDateTime from, LocalDateTime to, int limit) {
        return jdbc.query(
                "SELECT product_id, name, category, units, revenue, " +
                "       RANK() OVER (ORDER BY revenue DESC) AS revenue_rank, " +
                "       100.0 * revenue / SUM(revenue) OVER () AS share_pct " +
                "FROM (" +
                "  SELECT oi.product_id, COALESCE(p.name, oi.product_id) AS name, COALESCE(p.category, '-') AS category, " +
                "         SUM(oi.quantity) AS units, SUM(oi.line_total) AS revenue " +
                "  FROM order_items oi JOIN orders o ON o.order_id = oi.order_id " +
                "  LEFT JOIN products p ON p.product_id = oi.product_id " +
                "  WHERE " + LIVE + " AND o.created_at >= ? AND o.created_at < ? " +
                "  GROUP BY oi.product_id, p.name, p.category" +
                ") t ORDER BY revenue_rank, product_id LIMIT " + limit,
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("rank", rs.getInt("revenue_rank"));
                    m.put("productId", rs.getString("product_id"));
                    m.put("name", rs.getString("name"));
                    m.put("category", rs.getString("category"));
                    m.put("units", rs.getLong("units"));
                    m.put("revenue", rs.getBigDecimal("revenue"));
                    m.put("sharePct", round1(rs.getDouble("share_pct")));
                    return m;
                }, ts(from), ts(to));
    }

    /** Item revenue by category, with share of total from SUM() OVER (). */
    public List<Map<String, Object>> categoryShare(LocalDateTime from, LocalDateTime to) {
        return jdbc.query(
                "SELECT category, revenue, 100.0 * revenue / SUM(revenue) OVER () AS share_pct FROM (" +
                "  SELECT COALESCE(p.category, 'Other') AS category, SUM(oi.line_total) AS revenue " +
                "  FROM order_items oi JOIN orders o ON o.order_id = oi.order_id " +
                "  LEFT JOIN products p ON p.product_id = oi.product_id " +
                "  WHERE " + LIVE + " AND o.created_at >= ? AND o.created_at < ? " +
                "  GROUP BY COALESCE(p.category, 'Other')" +
                ") t ORDER BY revenue DESC",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("category", rs.getString("category"));
                    m.put("revenue", rs.getBigDecimal("revenue"));
                    m.put("sharePct", round1(rs.getDouble("share_pct")));
                    return m;
                }, ts(from), ts(to));
    }

    /**
     * New vs returning customers in a period. ROW_NUMBER() numbers each
     * customer's orders over all time; order #1 is their first ever purchase.
     */
    /**
     * Each buyer in the period counted once: "new" if their first-ever order
     * falls inside the period, "returning" if they had ordered before it.
     * ROW_NUMBER() numbers every customer's orders across all time.
     */
    public Map<String, Object> newVsReturning(LocalDateTime from, LocalDateTime to) {
        return jdbc.queryForMap(
                "SELECT " +
                "  COALESCE(SUM(CASE WHEN first_no = 1 THEN 1 ELSE 0 END), 0) AS new_customers, " +
                "  COALESCE(SUM(CASE WHEN first_no > 1 THEN 1 ELSE 0 END), 0) AS returning_customers, " +
                "  COALESCE(SUM(CASE WHEN first_no > 1 THEN spent ELSE 0 END), 0) AS returning_revenue " +
                "FROM (" +
                "  SELECT user_id, MIN(order_no) AS first_no, SUM(final_amount) AS spent FROM (" +
                "    SELECT o.user_id, o.created_at, o.final_amount, " +
                "           ROW_NUMBER() OVER (PARTITION BY o.user_id ORDER BY o.created_at, o.order_id) AS order_no " +
                "    FROM orders o WHERE " + LIVE +
                "  ) t WHERE created_at >= ? AND created_at < ? GROUP BY user_id" +
                ") u",
                ts(from), ts(to));
    }

    /** Share of customers (all time) who ordered more than once. */
    public Map<String, Object> repeatRate() {
        return jdbc.queryForMap(
                "SELECT COUNT(*) AS customers, COALESCE(SUM(CASE WHEN n > 1 THEN 1 ELSE 0 END), 0) AS repeaters FROM (" +
                "  SELECT o.user_id, COUNT(*) AS n FROM orders o WHERE " + LIVE + " GROUP BY o.user_id" +
                ") t");
    }

    /** Top customers by lifetime spend, ranked with DENSE_RANK(). */
    public List<Map<String, Object>> topCustomers(int limit) {
        return jdbc.query(
                "SELECT user_id, user_name, user_email, orders, spent, " +
                "       DENSE_RANK() OVER (ORDER BY spent DESC) AS spend_rank FROM (" +
                "  SELECT o.user_id, MAX(o.user_name) AS user_name, MAX(o.user_email) AS user_email, " +
                "         COUNT(*) AS orders, SUM(o.final_amount) AS spent " +
                "  FROM orders o WHERE " + LIVE + " GROUP BY o.user_id" +
                ") t ORDER BY spend_rank, user_id LIMIT " + limit,
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("rank", rs.getInt("spend_rank"));
                    m.put("name", rs.getString("user_name"));
                    m.put("email", rs.getString("user_email"));
                    m.put("orders", rs.getLong("orders"));
                    m.put("spent", rs.getBigDecimal("spent"));
                    return m;
                });
    }

    /** Units sold per active product since a date, for stock-out forecasting. */
    public List<Map<String, Object>> stockAndVelocity(LocalDateTime since) {
        return jdbc.query(
                "SELECT p.product_id, p.name, p.category, p.stock, COALESCE(s.units, 0) AS units_sold " +
                "FROM products p LEFT JOIN (" +
                "  SELECT oi.product_id, SUM(oi.quantity) AS units FROM order_items oi " +
                "  JOIN orders o ON o.order_id = oi.order_id " +
                "  WHERE " + LIVE + " AND o.created_at >= ? GROUP BY oi.product_id" +
                ") s ON s.product_id = p.product_id " +
                "WHERE p.is_active = TRUE ORDER BY p.product_id",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("productId", rs.getString("product_id"));
                    m.put("name", rs.getString("name"));
                    m.put("category", rs.getString("category"));
                    m.put("stock", rs.getInt("stock"));
                    m.put("unitsSold", rs.getLong("units_sold"));
                    return m;
                }, ts(since));
    }

    public Map<String, Long> statusCounts() {
        Map<String, Long> m = new LinkedHashMap<>();
        jdbc.query("SELECT status, COUNT(*) AS n FROM orders GROUP BY status",
                (RowCallbackHandler) rs -> m.put(rs.getString("status"), rs.getLong("n")));
        return m;
    }

    /** Every order for the CSV export, newest first. */
    public void forEachOrderForExport(RowCallbackHandler handler) {
        jdbc.query(
                "SELECT o.order_id, o.created_at, o.user_name, o.user_email, o.status, o.order_source, " +
                "o.customer_type, o.coupon_code, o.subtotal, o.total_discount, o.gst, o.final_amount, " +
                "o.city, o.state, o.pincode, " +
                "(SELECT COALESCE(SUM(oi.quantity), 0) FROM order_items oi WHERE oi.order_id = o.order_id) AS items " +
                "FROM orders o ORDER BY o.created_at DESC, o.order_id DESC", handler);
    }

    private static Timestamp ts(LocalDateTime t) {
        return Timestamp.valueOf(t);
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
