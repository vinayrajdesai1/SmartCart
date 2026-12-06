package com.smartcart.security;

import com.smartcart.dao.UserDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Creates the first admin from ADMIN_EMAIL / ADMIN_PASSWORD if the database
 * has no admin yet. Replaces the hard-coded admin password that used to sit
 * in the SQL file.
 */
@Component
@Order(1)
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserDAO userDAO;
    private final PasswordService passwords;
    private final String email;
    private final String password;

    public AdminBootstrap(UserDAO userDAO, PasswordService passwords,
                          @Value("${smartcart.admin.email:}") String email,
                          @Value("${smartcart.admin.password:}") String password) {
        this.userDAO = userDAO;
        this.passwords = passwords;
        this.email = email == null ? "" : email.trim().toLowerCase();
        this.password = password == null ? "" : password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (userDAO.adminExists()) return;
        if (email.isEmpty() || password.isEmpty()) {
            log.warn("No admin account exists. Set ADMIN_EMAIL and ADMIN_PASSWORD to create one at startup.");
            return;
        }
        String weak = passwords.validateStrength(password);
        if (weak != null) {
            log.warn("ADMIN_PASSWORD rejected: {}", weak);
            return;
        }
        if (userDAO.emailExists(email)) {
            log.warn("ADMIN_EMAIL {} already belongs to a customer account; not promoting it automatically.", email);
            return;
        }
        userDAO.createUser("Admin", email, passwords.hash(password), "REGULAR", true);
        log.info("Created admin account {}", email);
    }
}
