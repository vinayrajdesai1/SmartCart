package com.smartcart.dao;

import com.smartcart.model.Coupon;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class CouponDAO {

    private final JdbcTemplate jdbc;

    public CouponDAO(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Coupon getByCode(String code) {
        List<Coupon> list = jdbc.query(
                "SELECT code, discount_type, discount_value, min_cart_value, max_discount, vip_only FROM coupons WHERE code = ?",
                (rs, i) -> new Coupon(
                        rs.getString("code"),
                        rs.getString("discount_type"),
                        rs.getBigDecimal("discount_value"),
                        rs.getBigDecimal("min_cart_value"),
                        rs.getBigDecimal("max_discount"),
                        rs.getBoolean("vip_only")),
                code);
        return list.isEmpty() ? null : list.get(0);
    }
}
