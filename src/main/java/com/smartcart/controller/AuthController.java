package com.smartcart.controller;

import com.smartcart.model.User;
import com.smartcart.security.SessionLogin;
import com.smartcart.service.AuthService;
import com.smartcart.web.Body;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/user")
public class AuthController {

    private final AuthService authService;
    private final SessionLogin sessionLogin;

    public AuthController(AuthService authService, SessionLogin sessionLogin) {
        this.authService = authService;
        this.sessionLogin = sessionLogin;
    }

    @PostMapping("/signup")
    public Map<String, Object> signup(@RequestBody Map<String, Object> body) {
        // customerType in the body is ignored on purpose: every new account is REGULAR.
        User u = authService.signup(Body.str(body, "name"), Body.str(body, "email"), str(body, "password"));
        return Map.of("success", true, "isAdmin", false, "user", u);
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body,
                                     HttpServletRequest request, HttpServletResponse response) {
        User u = authService.login(Body.str(body, "email"), str(body, "password"), request.getRemoteAddr());
        sessionLogin.login(u, request, response);
        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        res.put("isAdmin", u.isAdmin());
        res.put("user", u);
        return res;
    }

    @GetMapping("/me")
    public Map<String, Object> me(@AuthenticationPrincipal User user) {
        if (user == null) return Map.of("loggedIn", false);
        return Map.of("loggedIn", true, "isAdmin", user.isAdmin(), "user", user);
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        sessionLogin.logout(request);
        return Map.of("success", true);
    }

    /** Passwords are not trimmed: spaces can be part of a password. */
    private static String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? "" : v.toString();
    }
}
