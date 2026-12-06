package com.smartcart.service;

import com.smartcart.dao.MembershipDAO;
import com.smartcart.dao.UserDAO;
import com.smartcart.model.User;
import com.smartcart.security.LoginAttemptService;
import com.smartcart.security.PasswordService;
import com.smartcart.security.TooManyAttemptsException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

@Service
public class AuthService {

    /** Same message for "no such account" and "wrong password", so emails cannot be probed. */
    public static final String BAD_CREDENTIALS = "Invalid email or password";

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final UserDAO userDAO;
    private final MembershipDAO membershipDAO;
    private final PasswordService passwords;
    private final LoginAttemptService attempts;
    private final Clock clock;

    public AuthService(UserDAO userDAO, MembershipDAO membershipDAO, PasswordService passwords,
                       LoginAttemptService attempts, Clock clock) {
        this.userDAO = userDAO;
        this.membershipDAO = membershipDAO;
        this.passwords = passwords;
        this.attempts = attempts;
        this.clock = clock;
    }

    /**
     * New accounts always start on REGULAR. The old code accepted a
     * customerType from the request body, so anyone could sign up as VIP.
     */
    @Transactional
    public User signup(String name, String email, String password) {
        name = name == null ? "" : name.trim();
        email = normaliseEmail(email);

        if (name.isEmpty()) throw new IllegalArgumentException("Name is required");
        if (name.length() > 100) throw new IllegalArgumentException("Name is too long");
        if (!EMAIL.matcher(email).matches() || email.length() > 120)
            throw new IllegalArgumentException("Please enter a valid email");
        String weak = passwords.validateStrength(password);
        if (weak != null) throw new IllegalArgumentException(weak);
        if (userDAO.emailExists(email)) throw new IllegalArgumentException("Email already registered");

        int id;
        try {
            id = userDAO.createUser(name, email, passwords.hash(password), "REGULAR", false);
        } catch (DuplicateKeyException race) {
            throw new IllegalArgumentException("Email already registered");
        }
        membershipDAO.upsert(id, "REGULAR", LocalDateTime.now(clock), null);
        return new User(id, name, email, "REGULAR", false);
    }

    /** Verifies credentials; throws on failure. Upgrades legacy SHA-256 hashes to BCrypt. */
    @Transactional
    public User login(String email, String password, String clientIp) {
        email = normaliseEmail(email);

        long wait = attempts.secondsUntilAllowed(email, clientIp);
        if (wait > 0) throw new TooManyAttemptsException(wait);

        String storedHash = email.isEmpty() ? null : userDAO.findPasswordHash(email);
        if (storedHash == null) {
            passwords.simulateCheck(password);
            attempts.recordFailure(email, clientIp);
            throw new IllegalArgumentException(BAD_CREDENTIALS);
        }
        if (!passwords.matches(password, storedHash)) {
            attempts.recordFailure(email, clientIp);
            throw new IllegalArgumentException(BAD_CREDENTIALS);
        }

        User user = userDAO.findByEmail(email);
        if (passwords.isLegacy(storedHash)) {
            userDAO.updatePasswordHash(user.getId(), passwords.hash(password));
        }
        attempts.recordSuccess(email);
        return user;
    }

    private static String normaliseEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }
}
