package com.smartcart.dao;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class MembershipDAO {

    private final JdbcTemplate jdbc;

    public MembershipDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Current membership row as a map for the API, or null if the user never had one. */
    public Map<String, Object> find(int userId) {
        List<Map<String, Object>> list = jdbc.query(
                "SELECT tier, started_at, renews_at, auto_renew, cancelled_at FROM memberships WHERE user_id = ?",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("tier", rs.getString("tier"));
                    m.put("startedAt", OrderDAO.formatTs(rs.getTimestamp("started_at")));
                    m.put("renewsAt", OrderDAO.formatTs(rs.getTimestamp("renews_at")));
                    m.put("autoRenew", rs.getBoolean("auto_renew"));
                    m.put("cancelledAt", OrderDAO.formatTs(rs.getTimestamp("cancelled_at")));
                    return m;
                }, userId);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Insert-or-update written as two plain statements so it runs on MySQL and H2 alike. */
    public void upsert(int userId, String tier, LocalDateTime startedAt, LocalDateTime renewsAt) {
        Timestamp renews = renewsAt == null ? null : Timestamp.valueOf(renewsAt);
        int updated = jdbc.update(
                "UPDATE memberships SET tier = ?, started_at = ?, renews_at = ?, auto_renew = TRUE, " +
                "cancelled_at = NULL, cancellation_note = NULL WHERE user_id = ?",
                tier, Timestamp.valueOf(startedAt), renews, userId);
        if (updated == 0) {
            jdbc.update("INSERT INTO memberships (user_id, tier, started_at, renews_at, auto_renew) VALUES (?,?,?,?, TRUE)",
                    userId, tier, Timestamp.valueOf(startedAt), renews);
        }
    }

    public boolean cancel(int userId, String note, LocalDateTime at) {
        return jdbc.update(
                "UPDATE memberships SET tier = 'REGULAR', renews_at = NULL, auto_renew = FALSE, " +
                "cancelled_at = ?, cancellation_note = ? WHERE user_id = ? AND tier <> 'REGULAR'",
                Timestamp.valueOf(at), note, userId) == 1;
    }

    public void insertPayment(int userId, String tier, BigDecimal amount, String method, String invoiceNo,
                              LocalDateTime startsAt, LocalDateTime endsAt) {
        jdbc.update("INSERT INTO membership_payments " +
                    "(user_id, tier, amount, payment_method, status, paid_at, invoice_no, starts_at, ends_at) " +
                    "VALUES (?,?,?,?, 'PAID', ?,?,?,?)",
                userId, tier, amount, method, Timestamp.valueOf(startsAt), invoiceNo,
                Timestamp.valueOf(startsAt), Timestamp.valueOf(endsAt));
    }

    public List<Map<String, Object>> payments(int userId) {
        return jdbc.query(
                "SELECT payment_id, tier, amount, payment_method, status, paid_at, invoice_no, starts_at, ends_at " +
                "FROM membership_payments WHERE user_id = ? ORDER BY paid_at DESC, payment_id DESC LIMIT 50",
                (rs, i) -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("paymentId", rs.getInt("payment_id"));
                    p.put("tier", rs.getString("tier"));
                    p.put("amount", rs.getBigDecimal("amount"));
                    p.put("method", rs.getString("payment_method"));
                    p.put("status", rs.getString("status"));
                    p.put("paidAt", OrderDAO.formatTs(rs.getTimestamp("paid_at")));
                    p.put("invoiceNo", rs.getString("invoice_no"));
                    p.put("startsAt", OrderDAO.formatTs(rs.getTimestamp("starts_at")));
                    p.put("endsAt", OrderDAO.formatTs(rs.getTimestamp("ends_at")));
                    return p;
                }, userId);
    }
}
