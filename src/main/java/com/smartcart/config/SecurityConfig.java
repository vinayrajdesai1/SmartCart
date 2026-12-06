package com.smartcart.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

/**
 * One place that decides who may call what.
 *
 * Before this, every controller method checked session.getAttribute("user")
 * by hand (about 20 copies). Forgetting one would have left an endpoint open.
 * Now the rules below are enforced before any controller runs.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, SecurityContextRepository contextRepository,
                                           ObjectMapper json) throws Exception {
        // The browser reads the XSRF-TOKEN cookie and sends it back in the
        // X-XSRF-TOKEN header on every POST/PUT/DELETE (see layout.js).
        // Another site cannot read our cookie, so it cannot forge requests.
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);

        http
            .securityContext(c -> c.securityContextRepository(contextRepository))
            .csrf(c -> c
                    .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                    .csrfTokenRequestHandler(csrfHandler))
            .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth
                    // async (live updates) and error dispatches re-enter the filter chain
                    .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()

                    // admin API
                    .requestMatchers("/api/admin/**").hasRole("ADMIN")

                    // account endpoints anyone may call
                    .requestMatchers("/api/user/signup", "/api/user/login", "/api/user/logout",
                                     "/api/user/me", "/api/user/wishlist/ids").permitAll()
                    // everything else under /api/user needs a login
                    .requestMatchers("/api/user/**").authenticated()
                    .requestMatchers("/api/checkout/**").authenticated()

                    // flash sales: browse freely, reserve/buy only when logged in
                    .requestMatchers(HttpMethod.GET, "/api/flash/**").permitAll()
                    .requestMatchers("/api/flash/**").authenticated()

                    // catalogue, cart and coupons work for guests too
                    .requestMatchers("/api/products/**", "/api/cart/**", "/api/coupon/**").permitAll()

                    // any other API path is denied by default
                    .requestMatchers("/api/**").denyAll()

                    // static pages, css, js, images
                    .anyRequest().permitAll())
            .exceptionHandling(e -> e
                    .authenticationEntryPoint((req, res, ex) ->
                            writeJson(res, json, HttpServletResponse.SC_UNAUTHORIZED, "Please login first"))
                    .accessDeniedHandler((req, res, ex) ->
                            writeJson(res, json, HttpServletResponse.SC_FORBIDDEN,
                                    ex instanceof org.springframework.security.web.csrf.CsrfException
                                            ? "Your session expired. Please refresh the page."
                                            : "You do not have access to this")))
            .headers(h -> h
                    .contentSecurityPolicy(csp -> csp.policyDirectives(
                            "default-src 'self'; img-src 'self' data:; " +
                            "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; " +
                            "font-src 'self' https://fonts.gstatic.com; " +
                            "script-src 'self' 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'"))
                    .referrerPolicy(r -> r.policy(
                            org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN)))
            // login/logout are our own JSON endpoints, not Spring's HTML forms
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable);

        return http.build();
    }

    private static void writeJson(HttpServletResponse res, ObjectMapper json, int status, String message)
            throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        json.writeValue(res.getOutputStream(), Map.of("error", message));
    }

    /**
     * Spring Security creates the CSRF token lazily. Touching it on every
     * request makes sure the XSRF-TOKEN cookie is always present for the page.
     */
    static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (token != null) token.getToken();
            chain.doFilter(request, response);
        }
    }
}
