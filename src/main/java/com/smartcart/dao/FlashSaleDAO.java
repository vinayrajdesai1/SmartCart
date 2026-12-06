package com.smartcart.dao;

import com.smartcart.model.FlashSale;
import com.smartcart.model.StockHold;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Repository
public class FlashSaleDAO {

    private static final String SALE_SELECT =
            "SELECT f.sale_id, f.product_id, f.sale_price, f.total_qty, f.claimed_qty, f.per_user_limit, " +
            "f.starts_at, f.ends_at, p.name, p.category, p.price, " +
            "(SELECT COALESCE(SUM(h.quantity), 0) FROM stock_holds h " +
            "  WHERE h.sale_id = f.sale_id AND h.status = 'CONSUMED') AS sold_qty " +
            "FROM flash_sales f JOIN products p ON p.product_id = f.product_id ";

    private static final RowMapper<FlashSale> SALE_MAPPER = (rs, i) -> {
        FlashSale s = new FlashSale();
        s.setSaleId(rs.getInt("sale_id"));
        s.setProductId(rs.getString("product_id"));
        s.setProductName(rs.getString("name"));
        s.setCategory(rs.getString("category"));
        s.setRegularPrice(rs.getBigDecimal("price"));
        s.setSalePrice(rs.getBigDecimal("sale_price"));
        s.setTotalQty(rs.getInt("total_qty"));
        s.setClaimedQty(rs.getInt("claimed_qty"));
        s.setSoldQty(rs.getInt("sold_qty"));
        s.setPerUserLimit(rs.getInt("per_user_limit"));
        s.setStartsAt(rs.getTimestamp("starts_at").toLocalDateTime());
        s.setEndsAt(rs.getTimestamp("ends_at").toLocalDateTime());
        return s;
    };

    private static final RowMapper<StockHold> HOLD_MAPPER = (rs, i) -> {
        StockHold h = new StockHold();
        h.setHoldId(rs.getInt("hold_id"));
        h.setSaleId(rs.getInt("sale_id"));
        h.setUserId(rs.getInt("user_id"));
        h.setQuantity(rs.getInt("quantity"));
        h.setStatus(rs.getString("status"));
        h.setExpiresAt(rs.getTimestamp("expires_at").toLocalDateTime());
        int orderId = rs.getInt("order_id");
        h.setOrderId(rs.wasNull() ? null : orderId);
        return h;
    };

    private static final String HOLD_COLUMNS = "hold_id, sale_id, user_id, quantity, status, expires_at, order_id";

    private final JdbcTemplate jdbc;

    public FlashSaleDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /* =====================================================================
       Sales
       ===================================================================== */

    public int createSale(String productId, BigDecimal salePrice, int totalQty, int perUserLimit,
                          LocalDateTime startsAt, LocalDateTime endsAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO flash_sales (product_id, sale_price, total_qty, claimed_qty, per_user_limit, starts_at, ends_at) " +
                    "VALUES (?,?,?,0,?,?,?)", new String[]{"sale_id"});
            ps.setString(1, productId);
            ps.setBigDecimal(2, salePrice);
            ps.setInt(3, totalQty);
            ps.setInt(4, perUserLimit);
            ps.setTimestamp(5, Timestamp.valueOf(startsAt));
            ps.setTimestamp(6, Timestamp.valueOf(endsAt));
            return ps;
        }, keys);
        Number key = keys.getKey();
        if (key == null) throw new IllegalStateException("No sale id generated");
        return key.intValue();
    }

    public FlashSale findSale(int saleId) {
        List<FlashSale> list = jdbc.query(SALE_SELECT + "WHERE f.sale_id = ?", SALE_MAPPER, saleId);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Sales that have not ended yet (live or upcoming), soonest first. */
    public List<FlashSale> findCurrentAndUpcoming(LocalDateTime now) {
        return jdbc.query(SALE_SELECT + "WHERE f.ends_at > ? AND p.is_active = TRUE ORDER BY f.starts_at, f.sale_id",
                SALE_MAPPER, Timestamp.valueOf(now));
    }

    public List<FlashSale> findAll() {
        return jdbc.query(SALE_SELECT + "ORDER BY f.starts_at DESC, f.sale_id DESC", SALE_MAPPER);
    }

    public boolean overlapsExistingSale(String productId, LocalDateTime startsAt, LocalDateTime endsAt) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flash_sales WHERE product_id = ? AND starts_at < ? AND ends_at > ?",
                Long.class, productId, Timestamp.valueOf(endsAt), Timestamp.valueOf(startsAt));
        return n != null && n > 0;
    }

    public boolean endSale(int saleId, LocalDateTime now) {
        return jdbc.update("UPDATE flash_sales SET ends_at = ? WHERE sale_id = ? AND ends_at > ?",
                Timestamp.valueOf(now), saleId, Timestamp.valueOf(now)) == 1;
    }

    /**
     * THE anti-oversell step. One atomic UPDATE claims units only if the sale
     * is live and enough units are left. Under any number of concurrent
     * buyers, the database applies these one at a time, so claimed_qty can
     * never pass total_qty (and a CHECK constraint guards it as well).
     */
    public boolean claimUnits(int saleId, int qty, LocalDateTime now) {
        Timestamp t = Timestamp.valueOf(now);
        return jdbc.update(
                "UPDATE flash_sales SET claimed_qty = claimed_qty + ? " +
                "WHERE sale_id = ? AND claimed_qty + ? <= total_qty AND starts_at <= ? AND ends_at > ?",
                qty, saleId, qty, t, t) == 1;
    }

    public void unclaimUnits(int saleId, int qty) {
        jdbc.update("UPDATE flash_sales SET claimed_qty = claimed_qty - ? WHERE sale_id = ? AND claimed_qty >= ?",
                qty, saleId, qty);
    }

    /* =====================================================================
       Holds
       ===================================================================== */

    public int insertHold(int saleId, int userId, int qty, LocalDateTime expiresAt, String idempotencyKey) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO stock_holds (sale_id, user_id, quantity, status, expires_at, idempotency_key) " +
                    "VALUES (?,?,?, 'HELD', ?,?)", new String[]{"hold_id"});
            ps.setInt(1, saleId);
            ps.setInt(2, userId);
            ps.setInt(3, qty);
            ps.setTimestamp(4, Timestamp.valueOf(expiresAt));
            ps.setString(5, idempotencyKey);
            return ps;
        }, keys);
        Number key = keys.getKey();
        if (key == null) throw new IllegalStateException("No hold id generated");
        return key.intValue();
    }

    public StockHold findHold(int holdId) {
        List<StockHold> list = jdbc.query("SELECT " + HOLD_COLUMNS + " FROM stock_holds WHERE hold_id = ?", HOLD_MAPPER, holdId);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Reads the hold and locks its row until the transaction ends (SELECT ... FOR UPDATE). */
    public StockHold findHoldForUpdate(int holdId) {
        List<StockHold> list = jdbc.query("SELECT " + HOLD_COLUMNS + " FROM stock_holds WHERE hold_id = ? FOR UPDATE",
                HOLD_MAPPER, holdId);
        return list.isEmpty() ? null : list.get(0);
    }

    public StockHold findHoldByIdempotencyKey(int userId, String key) {
        List<StockHold> list = jdbc.query(
                "SELECT " + HOLD_COLUMNS + " FROM stock_holds WHERE user_id = ? AND idempotency_key = ?",
                HOLD_MAPPER, userId, key);
        return list.isEmpty() ? null : list.get(0);
    }

    /** The user's live hold for a sale, if any. */
    public StockHold findActiveHold(int saleId, int userId, LocalDateTime now) {
        List<StockHold> list = jdbc.query(
                "SELECT " + HOLD_COLUMNS + " FROM stock_holds " +
                "WHERE sale_id = ? AND user_id = ? AND status = 'HELD' AND expires_at > ? ORDER BY hold_id DESC",
                HOLD_MAPPER, saleId, userId, Timestamp.valueOf(now));
        return list.isEmpty() ? null : list.get(0);
    }

    public List<StockHold> findActiveHoldsForUser(int userId, LocalDateTime now) {
        return jdbc.query(
                "SELECT " + HOLD_COLUMNS + " FROM stock_holds WHERE user_id = ? AND status = 'HELD' AND expires_at > ?",
                HOLD_MAPPER, userId, Timestamp.valueOf(now));
    }

    /** Units this user currently holds or has bought in a sale (for the per-user limit). */
    public int unitsTakenByUser(int saleId, int userId, LocalDateTime now) {
        Integer n = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM stock_holds WHERE sale_id = ? AND user_id = ? " +
                "AND (status = 'CONSUMED' OR (status = 'HELD' AND expires_at > ?))",
                Integer.class, saleId, userId, Timestamp.valueOf(now));
        return n == null ? 0 : n;
    }

    /**
     * HELD -> CONSUMED, only if still held and not expired. If two checkout
     * clicks race, exactly one of them gets a row back.
     */
    public boolean consumeHold(int holdId, int userId, LocalDateTime now) {
        return jdbc.update(
                "UPDATE stock_holds SET status = 'CONSUMED' " +
                "WHERE hold_id = ? AND user_id = ? AND status = 'HELD' AND expires_at > ?",
                holdId, userId, Timestamp.valueOf(now)) == 1;
    }

    /**
     * The order made from a hold was cancelled: the hold becomes RELEASED and its
     * units go back to the sale. Locks the hold first, then the sale (same order as checkout).
     */
    public void releaseHoldOfCancelledOrder(int orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT hold_id, sale_id, quantity FROM stock_holds WHERE order_id = ? AND status = 'CONSUMED' FOR UPDATE",
                orderId);
        for (Map<String, Object> r : rows) {
            int holdId = ((Number) r.get("hold_id")).intValue();
            if (jdbc.update("UPDATE stock_holds SET status = 'RELEASED' WHERE hold_id = ? AND status = 'CONSUMED'", holdId) == 1) {
                unclaimUnits(((Number) r.get("sale_id")).intValue(), ((Number) r.get("quantity")).intValue());
            }
        }
    }

    public void attachOrder(int holdId, int orderId) {
        jdbc.update("UPDATE stock_holds SET order_id = ? WHERE hold_id = ?", orderId, holdId);
    }

    /** HELD -> RELEASED or EXPIRED. Returns false if it was no longer HELD. */
    public boolean endHold(int holdId, String newStatus) {
        return jdbc.update("UPDATE stock_holds SET status = ? WHERE hold_id = ? AND status = 'HELD'",
                newStatus, holdId) == 1;
    }

    public List<StockHold> findExpiredHolds(LocalDateTime now, int limit) {
        return jdbc.query(
                "SELECT " + HOLD_COLUMNS + " FROM stock_holds WHERE status = 'HELD' AND expires_at <= ? " +
                "ORDER BY hold_id LIMIT " + limit,
                HOLD_MAPPER, Timestamp.valueOf(now));
    }
}
