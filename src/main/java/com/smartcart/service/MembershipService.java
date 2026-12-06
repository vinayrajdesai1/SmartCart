package com.smartcart.service;

import com.smartcart.dao.MembershipDAO;
import com.smartcart.dao.UserDAO;
import com.smartcart.model.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Membership tiers. Prices live here on the server; the amount the browser
 * sends is never trusted.
 *
 * NOTE: payment is still simulated (no gateway yet). The endpoint records a
 * "paid" invoice for the fixed server-side price. A real gateway (Razorpay)
 * with server-side signature verification is the planned next step.
 */
@Service
public class MembershipService {

    private static final Map<String, BigDecimal> PRICES = Map.of(
            "PREMIUM", new BigDecimal("999.00"),
            "VIP", new BigDecimal("2999.00"));
    private static final Map<String, Integer> RANK = Map.of("REGULAR", 0, "PREMIUM", 1, "VIP", 2);
    private static final Set<String> METHODS = Set.of("UPI", "CARD", "NETBANKING", "WALLET");

    private final UserDAO userDAO;
    private final MembershipDAO membershipDAO;
    private final Clock clock;

    public MembershipService(UserDAO userDAO, MembershipDAO membershipDAO, Clock clock) {
        this.userDAO = userDAO;
        this.membershipDAO = membershipDAO;
        this.clock = clock;
    }

    public Map<String, Object> membership(User user) {
        Map<String, Object> res = new HashMap<>();
        Map<String, Object> row = membershipDAO.find(user.getId());
        res.put("membership", row != null ? row : Map.of("tier", user.getCustomerType(), "autoRenew", true));
        res.put("history", membershipDAO.payments(user.getId()));
        res.put("prices", PRICES);
        return res;
    }

    /**
     * The old /upgrade endpoint let any logged-in user set themselves to VIP
     * for free. Now it can only move a user DOWN to REGULAR.
     */
    @Transactional
    public User downgradeToRegular(User user, String requestedTier) {
        String tier = requestedTier == null ? "" : requestedTier.trim().toUpperCase();
        if (!"REGULAR".equals(tier))
            throw new IllegalArgumentException("Upgrades require payment. Use the membership page to upgrade.");
        LocalDateTime now = LocalDateTime.now(clock);
        userDAO.updateTier(user.getId(), "REGULAR");
        membershipDAO.upsert(user.getId(), "REGULAR", now, null);
        user.setCustomerType("REGULAR");
        return user;
    }

    /** Simulated paid upgrade: the price comes from the server, never from the request. */
    @Transactional
    public Map<String, Object> upgradePaid(User user, String requestedTier, String paymentMethod) {
        String tier = requestedTier == null ? "" : requestedTier.trim().toUpperCase();
        BigDecimal price = PRICES.get(tier);
        if (price == null) throw new IllegalArgumentException("Choose PREMIUM or VIP");

        String method = paymentMethod == null ? "" : paymentMethod.trim().toUpperCase();
        if (!METHODS.contains(method)) throw new IllegalArgumentException("Choose a payment method");

        int current = RANK.getOrDefault(user.getCustomerType(), 0);
        if (current >= RANK.get(tier))
            throw new IllegalStateException("You are already on " + user.getCustomerType());

        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        LocalDateTime renews = now.plusYears(1);
        String invoiceNo = "SC-" + now.toLocalDate().toString().replace("-", "") + "-" + user.getId() + "-"
                + (System.nanoTime() % 100000);

        membershipDAO.insertPayment(user.getId(), tier, price, method, invoiceNo, now, renews);
        membershipDAO.upsert(user.getId(), tier, now, renews);
        userDAO.updateTier(user.getId(), tier);
        user.setCustomerType(tier);

        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        res.put("user", user);
        res.put("amountPaid", price);
        res.put("paymentMethod", method);
        res.put("invoiceNo", invoiceNo);
        res.put("renewsAt", renews.toString().replace('T', ' '));
        return res;
    }

    @Transactional
    public User cancel(User user, String reason) {
        String note = reason == null || reason.isBlank() ? "Not specified" : reason.trim();
        if (note.length() > 200) note = note.substring(0, 200);
        if ("REGULAR".equals(user.getCustomerType())) throw new IllegalStateException("No active membership to cancel");
        LocalDateTime now = LocalDateTime.now(clock);
        if (!membershipDAO.cancel(user.getId(), note, now)) {
            // No membership row (e.g. tier was set before memberships existed): create one as cancelled.
            membershipDAO.upsert(user.getId(), "REGULAR", now, null);
        }
        userDAO.updateTier(user.getId(), "REGULAR");
        user.setCustomerType("REGULAR");
        return user;
    }

    public static List<String> paymentMethods() {
        return List.copyOf(METHODS);
    }
}
