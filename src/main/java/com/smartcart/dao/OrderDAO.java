package com.smartcart.dao;

import com.smartcart.model.Order;
import com.smartcart.model.OrderItem;
import com.smartcart.model.OrderStatus;
import com.smartcart.model.StatusChange;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Orders, their items and their status history.
 * This DAO only runs SQL; the rules (who may change what, and when) live in OrderService.
 */
@Repository
public class OrderDAO {

    private static final String ORDER_COLUMNS =
            "order_id, user_id, user_name, user_email, subtotal, total_discount, gst, final_amount, " +
            "customer_type, coupon_code, address_line, city, state, pincode, phone, " +
            "created_at, status, cancel_reason, order_source";

    private static final RowMapper<Order> ORDER_MAPPER = (rs, i) -> {
        Order o = new Order();
        o.setOrderId(rs.getInt("order_id"));
        o.setUserId(rs.getInt("user_id"));
        o.setUserName(rs.getString("user_name"));
        o.setUserEmail(rs.getString("user_email"));
        o.setSubtotal(rs.getBigDecimal("subtotal"));
        o.setTotalDiscount(rs.getBigDecimal("total_discount"));
        o.setGst(rs.getBigDecimal("gst"));
        o.setFinalAmount(rs.getBigDecimal("final_amount"));
        o.setCustomerType(rs.getString("customer_type"));
        o.setCouponCode(rs.getString("coupon_code"));
        o.setAddressLine(rs.getString("address_line"));
        o.setCity(rs.getString("city"));
        o.setState(rs.getString("state"));
        o.setPincode(rs.getString("pincode"));
        o.setPhone(rs.getString("phone"));
        o.setCreatedAt(formatTs(rs.getTimestamp("created_at")));
        o.setStatus(rs.getString("status"));
        o.setCancelReason(rs.getString("cancel_reason"));
        o.setOrderSource(rs.getString("order_source"));
        return o;
    };

    private final JdbcTemplate jdbc;

    public OrderDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** "2026-12-06 14:05:09": the format the frontend already parses. */
    public static String formatTs(Timestamp ts) {
        if (ts == null) return null;
        String s = ts.toLocalDateTime().withNano(0).toString().replace('T', ' ');
        return s.length() == 16 ? s + ":00" : s;
    }

    /* =====================================================================
       WRITES (always called inside a @Transactional service method)
       ===================================================================== */

    /** Inserts the order row and returns its generated id. */
    public int insertOrder(Order o, LocalDateTime createdAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (customer_type, coupon_code, subtotal, total_discount, gst, final_amount, " +
                    "user_id, user_name, user_email, address_line, city, state, pincode, phone, " +
                    "status, created_at, order_source) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    new String[]{"order_id"});
            ps.setString(1, o.getCustomerType());
            ps.setString(2, o.getCouponCode());
            ps.setBigDecimal(3, o.getSubtotal());
            ps.setBigDecimal(4, o.getTotalDiscount());
            ps.setBigDecimal(5, o.getGst());
            ps.setBigDecimal(6, o.getFinalAmount());
            ps.setInt(7, o.getUserId());
            ps.setString(8, o.getUserName());
            ps.setString(9, o.getUserEmail());
            ps.setString(10, o.getAddressLine());
            ps.setString(11, o.getCity());
            ps.setString(12, o.getState());
            ps.setString(13, o.getPincode());
            ps.setString(14, o.getPhone());
            ps.setString(15, OrderStatus.PLACED.name());
            ps.setTimestamp(16, Timestamp.valueOf(createdAt));
            ps.setString(17, o.getOrderSource());
            return ps;
        }, keys);
        Number key = keys.getKey();
        if (key == null) throw new IllegalStateException("No order id generated");
        return key.intValue();
    }

    public void insertItems(int orderId, List<OrderItem> items) {
        jdbc.batchUpdate(
                "INSERT INTO order_items (order_id, product_id, quantity, unit_price, line_total) VALUES (?,?,?,?,?)",
                items, items.size(), (ps, it) -> {
                    ps.setInt(1, orderId);
                    ps.setString(2, it.getProductId());
                    ps.setInt(3, it.getQuantity());
                    ps.setBigDecimal(4, it.getUnitPrice());
                    ps.setBigDecimal(5, it.getLineTotal());
                });
    }

    public void insertHistory(int orderId, OrderStatus status, LocalDateTime at, String changedBy, String note) {
        jdbc.update("INSERT INTO order_status_history (order_id, status, changed_at, changed_by, note) VALUES (?,?,?,?,?)",
                orderId, status.name(), Timestamp.valueOf(at), changedBy, note);
    }

    /**
     * Moves an order from one status to another only if it is still in the
     * expected status (optimistic concurrency). Returns false if somebody else
     * changed it first, e.g. the customer cancelled while the admin was packing.
     */
    public boolean updateStatusIfCurrent(int orderId, OrderStatus from, OrderStatus to) {
        return jdbc.update("UPDATE orders SET status = ? WHERE order_id = ? AND status = ?",
                to.name(), orderId, from.name()) == 1;
    }

    public boolean cancelIfCurrent(int orderId, OrderStatus from, String reason, LocalDateTime at) {
        return jdbc.update(
                "UPDATE orders SET status = 'CANCELLED', cancel_reason = ?, cancelled_at = ? WHERE order_id = ? AND status = ?",
                reason, Timestamp.valueOf(at), orderId, from.name()) == 1;
    }

    /* =====================================================================
       READS
       ===================================================================== */

    public Order findById(int orderId) {
        List<Order> list = jdbc.query("SELECT " + ORDER_COLUMNS + " FROM orders WHERE order_id = ?", ORDER_MAPPER, orderId);
        if (list.isEmpty()) return null;
        attachDetails(list);
        return list.get(0);
    }

    public List<Order> findByUser(int userId) {
        List<Order> list = jdbc.query(
                "SELECT " + ORDER_COLUMNS + " FROM orders WHERE user_id = ? ORDER BY created_at DESC, order_id DESC",
                ORDER_MAPPER, userId);
        attachDetails(list);
        return list;
    }

    public List<Order> findAll() {
        List<Order> list = jdbc.query(
                "SELECT " + ORDER_COLUMNS + " FROM orders ORDER BY created_at DESC, order_id DESC", ORDER_MAPPER);
        attachDetails(list);
        return list;
    }

    /** Quantities per product for an order, used to put stock back on cancel. */
    public List<OrderItem> findItems(int orderId) {
        return jdbc.query("SELECT product_id, quantity FROM order_items WHERE order_id = ?", (rs, i) -> {
            OrderItem it = new OrderItem();
            it.setProductId(rs.getString("product_id"));
            it.setQuantity(rs.getInt("quantity"));
            return it;
        }, orderId);
    }

    public boolean orderContainsProduct(int orderId, String productId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM order_items WHERE order_id = ? AND product_id = ?",
                Long.class, orderId, productId);
        return n != null && n > 0;
    }

    /**
     * Loads items (with product names) and history for many orders in two
     * queries in total, instead of two queries per order.
     */
    private void attachDetails(List<Order> orders) {
        if (orders.isEmpty()) return;
        Map<Integer, Order> byId = new HashMap<>();
        for (Order o : orders) {
            o.setItems(new ArrayList<>());
            o.setHistory(new ArrayList<>());
            byId.put(o.getOrderId(), o);
        }
        String in = placeholders(byId.keySet());
        Object[] ids = byId.keySet().toArray();

        jdbc.query("SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_total, p.name, p.category " +
                   "FROM order_items oi LEFT JOIN products p ON p.product_id = oi.product_id " +
                   "WHERE oi.order_id IN (" + in + ") ORDER BY oi.id", rs -> {
            OrderItem it = new OrderItem();
            it.setProductId(rs.getString("product_id"));
            it.setQuantity(rs.getInt("quantity"));
            it.setUnitPrice(rs.getBigDecimal("unit_price"));
            it.setLineTotal(rs.getBigDecimal("line_total"));
            String name = rs.getString("name");
            it.setProductName(name != null ? name : it.getProductId());
            it.setProductCategory(rs.getString("category"));
            byId.get(rs.getInt("order_id")).getItems().add(it);
        }, ids);

        jdbc.query("SELECT order_id, status, changed_at, note FROM order_status_history " +
                   "WHERE order_id IN (" + in + ") ORDER BY changed_at, id", rs -> {
            String status = rs.getString("status");
            String label;
            try {
                label = OrderStatus.parse(status).label();
            } catch (IllegalArgumentException e) {
                label = status;
            }
            byId.get(rs.getInt("order_id")).getHistory().add(
                    new StatusChange(status, label, formatTs(rs.getTimestamp("changed_at")), rs.getString("note")));
        }, ids);
    }

    private static String placeholders(Collection<?> values) {
        return values.stream().map(v -> "?").collect(Collectors.joining(","));
    }

    /* =====================================================================
       DASHBOARD TOTALS
       ===================================================================== */

    public Map<String, Object> totals() {
        return jdbc.queryForMap(
                "SELECT COUNT(*) AS orders, COALESCE(SUM(final_amount), 0) AS revenue " +
                "FROM orders WHERE status <> 'CANCELLED'");
    }

    public static BigDecimal toMoney(Object v) {
        if (v == null) return BigDecimal.ZERO;
        if (v instanceof BigDecimal b) return b;
        return new BigDecimal(v.toString());
    }
}
