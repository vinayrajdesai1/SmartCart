package com.smartcart.dao;

import com.smartcart.model.User;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.util.List;

@Repository
public class UserDAO {

    private static final RowMapper<User> MAPPER = (rs, i) -> new User(
            rs.getInt("id"),
            rs.getString("name"),
            rs.getString("email"),
            rs.getString("customer_type"),
            rs.getBoolean("is_admin"));

    private final JdbcTemplate jdbc;

    public UserDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public User findByEmail(String email) {
        List<User> list = jdbc.query(
                "SELECT id, name, email, customer_type, is_admin FROM users WHERE email = ?", MAPPER, email);
        return list.isEmpty() ? null : list.get(0);
    }

    public User findById(int id) {
        List<User> list = jdbc.query(
                "SELECT id, name, email, customer_type, is_admin FROM users WHERE id = ?", MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    public boolean emailExists(String email) {
        return findByEmail(email) != null;
    }

    /** Stored hash for an email, or null when no such account exists. */
    public String findPasswordHash(String email) {
        List<String> list = jdbc.queryForList("SELECT password_hash FROM users WHERE email = ?", String.class, email);
        return list.isEmpty() ? null : list.get(0);
    }

    public void updatePasswordHash(int userId, String newHash) {
        jdbc.update("UPDATE users SET password_hash = ? WHERE id = ?", newHash, userId);
    }

    public int createUser(String name, String email, String passwordHash, String customerType, boolean admin) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (name, email, password_hash, customer_type, is_admin) VALUES (?,?,?,?,?)",
                    new String[]{"id"});
            ps.setString(1, name);
            ps.setString(2, email);
            ps.setString(3, passwordHash);
            ps.setString(4, customerType);
            ps.setBoolean(5, admin);
            return ps;
        }, keys);
        Number key = keys.getKey();
        if (key == null) throw new IllegalStateException("No user id generated");
        return key.intValue();
    }

    public boolean updateTier(int userId, String newTier) {
        return jdbc.update("UPDATE users SET customer_type = ? WHERE id = ?", newTier, userId) == 1;
    }

    public boolean adminExists() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE is_admin = TRUE", Long.class);
        return n != null && n > 0;
    }

    public long countUsers() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE is_admin = FALSE", Long.class);
        return n == null ? 0 : n;
    }

    /**
     * Locks this user's row until the current transaction ends.
     * Used to make "one flash-sale reservation per user" safe when the same
     * user fires several requests at once.
     */
    public void lockUserRow(int userId) {
        jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", Integer.class, userId);
    }
}
