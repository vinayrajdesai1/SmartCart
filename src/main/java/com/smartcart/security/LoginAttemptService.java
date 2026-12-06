package com.smartcart.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Brute-force protection for the login endpoint.
 *
 * Failed attempts are counted in a sliding window, per email (stops guessing
 * one account's password) and per IP address (stops one machine trying many
 * accounts). Once a limit is reached, logins are refused until the oldest
 * failure falls out of the window.
 *
 * Kept in memory: fine for a single server. With several servers this would
 * move to a shared store such as Redis.
 */
@Service
public class LoginAttemptService {

    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    private final Clock clock;
    private final int maxPerEmail;
    private final int maxPerIp;
    private final Duration window;

    public LoginAttemptService(Clock clock,
                               @Value("${smartcart.login.max-failures-per-email:5}") int maxPerEmail,
                               @Value("${smartcart.login.max-failures-per-ip:20}") int maxPerIp,
                               @Value("${smartcart.login.lock-minutes:15}") int lockMinutes) {
        this.clock = clock;
        this.maxPerEmail = maxPerEmail;
        this.maxPerIp = maxPerIp;
        this.window = Duration.ofMinutes(lockMinutes);
    }

    /** Seconds until this email/IP may try again, or 0 if not blocked. */
    public long secondsUntilAllowed(String email, String ip) {
        Instant now = clock.instant();
        return Math.max(wait(emailKey(email), maxPerEmail, now), wait(ipKey(ip), maxPerIp, now));
    }

    public void recordFailure(String email, String ip) {
        Instant now = clock.instant();
        add(emailKey(email), now);
        add(ipKey(ip), now);
    }

    /** A correct password clears that account's failures (but not the IP's). */
    public void recordSuccess(String email) {
        failures.remove(emailKey(email));
    }

    /** Drops counters with no recent failures so the map cannot grow forever. */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 600_000)
    public void evictStale() {
        Instant now = clock.instant();
        failures.entrySet().removeIf(e -> {
            Deque<Instant> q = e.getValue();
            synchronized (q) {
                prune(q, now);
                return q.isEmpty();
            }
        });
    }

    private long wait(String key, int limit, Instant now) {
        Deque<Instant> q = failures.get(key);
        if (q == null) return 0;
        synchronized (q) {
            prune(q, now);
            if (q.size() < limit) return 0;
            Instant oldest = q.peekFirst();
            return Math.max(1, Duration.between(now, oldest.plus(window)).toSeconds());
        }
    }

    private void add(String key, Instant now) {
        Deque<Instant> q = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            prune(q, now);
            q.addLast(now);
        }
    }

    private void prune(Deque<Instant> q, Instant now) {
        Instant cutoff = now.minus(window);
        while (!q.isEmpty() && !q.peekFirst().isAfter(cutoff)) q.pollFirst();
    }

    private static String emailKey(String email) {
        return "email:" + (email == null ? "" : email.trim().toLowerCase());
    }

    private static String ipKey(String ip) {
        return "ip:" + (ip == null ? "" : ip);
    }
}
