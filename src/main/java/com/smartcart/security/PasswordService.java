package com.smartcart.security;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Password hashing with BCrypt (salted and deliberately slow).
 *
 * Accounts created by the old code store an unsalted SHA-256 hex string.
 * Those still log in: {@link #matches} recognises the old format, and the
 * caller re-hashes the password with BCrypt right after a successful login,
 * so old hashes disappear without forcing anyone to reset their password.
 */
@Component
public class PasswordService {

    private static final Pattern LEGACY_SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern HAS_LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern HAS_DIGIT = Pattern.compile("\\d");
    public static final int MIN_LENGTH = 8;

    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

    /** A real hash used to spend the same time when an email does not exist. */
    private final String dummyHash = bcrypt.encode("timing-equaliser");

    public String hash(String rawPassword) {
        return bcrypt.encode(rawPassword);
    }

    public boolean matches(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null) return false;
        if (isLegacy(storedHash)) {
            return MessageDigest.isEqual(
                    sha256Hex(rawPassword).getBytes(StandardCharsets.UTF_8),
                    storedHash.getBytes(StandardCharsets.UTF_8));
        }
        return bcrypt.matches(rawPassword, storedHash);
    }

    public boolean isLegacy(String storedHash) {
        return storedHash != null && LEGACY_SHA256.matcher(storedHash).matches();
    }

    /** Burns roughly one BCrypt check so "no such user" is not faster than "wrong password". */
    public void simulateCheck(String rawPassword) {
        bcrypt.matches(rawPassword == null ? "" : rawPassword, dummyHash);
    }

    /** Returns an error message, or null if the password is acceptable. */
    public String validateStrength(String password) {
        if (password == null || password.length() < MIN_LENGTH)
            return "Password must be at least " + MIN_LENGTH + " characters";
        if (password.length() > 72)
            return "Password must be at most 72 characters";
        if (!HAS_LETTER.matcher(password).find() || !HAS_DIGIT.matcher(password).find())
            return "Password must contain at least one letter and one number";
        return null;
    }

    static String sha256Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
