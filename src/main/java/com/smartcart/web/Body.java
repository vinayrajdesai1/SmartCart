package com.smartcart.web;

import java.math.BigDecimal;
import java.util.Map;

/** Reads values out of a JSON request body, turning bad input into a 400 instead of a 500. */
public final class Body {

    private Body() {
    }

    public static String str(Map<String, ?> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? "" : v.toString().trim();
    }

    public static String required(Map<String, ?> body, String key) {
        String v = str(body, key);
        if (v.isEmpty()) throw new IllegalArgumentException("Missing " + key);
        return v;
    }

    public static int integer(Map<String, ?> body, String key) {
        String v = required(body, key);
        try {
            return new BigDecimal(v).intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException(key + " must be a whole number");
        }
    }

    public static int integer(Map<String, ?> body, String key, int fallback) {
        return str(body, key).isEmpty() ? fallback : integer(body, key);
    }

    public static BigDecimal money(Map<String, ?> body, String key) {
        String v = required(body, key);
        try {
            BigDecimal b = new BigDecimal(v);
            if (b.scale() > 2) throw new IllegalArgumentException(key + " can have at most 2 decimals");
            return b;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be a number");
        }
    }
}
