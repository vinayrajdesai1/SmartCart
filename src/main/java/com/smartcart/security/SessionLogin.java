package com.smartcart.security;

import com.smartcart.model.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Puts a verified user into the HTTP session as a Spring Security login, and takes them out again. */
@Component
public class SessionLogin {

    private final SecurityContextRepository contextRepository;

    public SessionLogin(SecurityContextRepository contextRepository) {
        this.contextRepository = contextRepository;
    }

    public void login(User user, HttpServletRequest request, HttpServletResponse response) {
        // New session id after login: stops session-fixation attacks.
        // changeSessionId keeps the attributes, so the guest's cart survives.
        request.getSession(true);
        request.changeSessionId();

        UsernamePasswordAuthenticationToken auth =
                UsernamePasswordAuthenticationToken.authenticated(user, null, authorities(user));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
    }

    public void logout(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    static List<GrantedAuthority> authorities(User user) {
        List<GrantedAuthority> list = new ArrayList<>();
        list.add(new SimpleGrantedAuthority("ROLE_USER"));
        if (user.isAdmin()) list.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        return list;
    }
}
