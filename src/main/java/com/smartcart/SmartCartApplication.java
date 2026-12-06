package com.smartcart;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

// Login is handled by AuthService against the users table, so Spring's
// default in-memory user (and its generated password) is switched off.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class SmartCartApplication {
	public static void main(String[] args) {
		SpringApplication.run(SmartCartApplication.class, args);
	}
}
