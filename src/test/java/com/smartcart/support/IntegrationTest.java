package com.smartcart.support;

import com.smartcart.dao.UserDAO;
import com.smartcart.model.User;
import com.smartcart.security.PasswordService;
import com.smartcart.service.OrderService;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Boots the whole app against an in-memory H2 database migrated by Flyway.
 * All integration tests share one context, so each test creates its own users
 * and picks its own products instead of relying on a clean database.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(IntegrationTest.ClockConfig.class)
public abstract class IntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static String cachedHash;

    @Autowired protected MutableClock clock;
    @Autowired protected UserDAO userDAO;
    @Autowired protected PasswordService passwords;

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(ZoneId.systemDefault());
        }
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** A new customer with a unique email. Password is "Test@1234". */
    protected User newCustomer(String type) {
        if (cachedHash == null) cachedHash = passwords.hash("Test@1234");
        int n = SEQ.incrementAndGet();
        String email = "user" + n + "-" + System.nanoTime() + "@test.local";
        int id = userDAO.createUser("Test User " + n, email, cachedHash, type, false);
        return userDAO.findById(id);
    }

    protected User newCustomer() {
        return newCustomer("REGULAR");
    }

    protected User admin() {
        return new User(0, "Test Admin", "admin@test.local", "REGULAR", true);
    }

    protected static OrderService.Address address() {
        return new OrderService.Address("12 MG Road", "Pune", "Maharashtra", "411001", "9876543210");
    }
}
