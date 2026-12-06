package com.smartcart.dev;

import com.smartcart.dao.*;
import com.smartcart.model.*;
import com.smartcart.security.PasswordService;
import com.smartcart.service.DiscountService;
import com.smartcart.service.FlashSaleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Demo data for the "dev" profile only (in-memory H2 database):
 * customers, ~45 orders over the last 30 days in every status, reviews,
 * a wishlist, and one live plus one upcoming flash sale.
 * Never runs against MySQL / production.
 */
@Component
@Profile("dev")
@ConditionalOnProperty(name = "smartcart.dev.seed", havingValue = "true")
@org.springframework.core.annotation.Order(2)
public class DevDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);
    public static final String DEMO_EMAIL = "priya@smartcart.dev";
    public static final String DEMO_PASSWORD = "Demo@12345";

    private static final String[][] CUSTOMERS = {
            {"Priya Sharma", DEMO_EMAIL, "VIP"},
            {"Arjun Mehta", "arjun@smartcart.dev", "PREMIUM"},
            {"Sneha Iyer", "sneha@smartcart.dev", "REGULAR"},
            {"Rahul Verma", "rahul@smartcart.dev", "REGULAR"},
            {"Ananya Gupta", "ananya@smartcart.dev", "PREMIUM"},
            {"Karan Singh", "karan@smartcart.dev", "REGULAR"},
            {"Meera Nair", "meera@smartcart.dev", "VIP"},
            {"Vikram Rao", "vikram@smartcart.dev", "REGULAR"},
            {"Isha Kapoor", "isha@smartcart.dev", "REGULAR"},
            {"Rohan Das", "rohan@smartcart.dev", "PREMIUM"},
    };
    private static final String[][] PLACES = {
            {"Pune", "Maharashtra", "411001"}, {"Bengaluru", "Karnataka", "560001"},
            {"Mumbai", "Maharashtra", "400001"}, {"Hyderabad", "Telangana", "500001"},
            {"Chennai", "Tamil Nadu", "600001"}, {"Delhi", "Delhi", "110001"}};
    private static final String[] FEEDBACK = {
            "Great value, works perfectly.", "Good build quality.", "Exactly as described, fast delivery.",
            "Solid product for the price.", "Looks premium on my desk.", "Does the job well."};

    private final UserDAO userDAO;
    private final ProductDAO productDAO;
    private final OrderDAO orderDAO;
    private final ReviewDAO reviewDAO;
    private final WishlistDAO wishlistDAO;
    private final MembershipDAO membershipDAO;
    private final DiscountService discountService;
    private final FlashSaleService flashSaleService;
    private final PasswordService passwords;
    private final Clock clock;

    public DevDataSeeder(UserDAO userDAO, ProductDAO productDAO, OrderDAO orderDAO, ReviewDAO reviewDAO,
                         WishlistDAO wishlistDAO, MembershipDAO membershipDAO, DiscountService discountService,
                         FlashSaleService flashSaleService, PasswordService passwords, Clock clock) {
        this.userDAO = userDAO;
        this.productDAO = productDAO;
        this.orderDAO = orderDAO;
        this.reviewDAO = reviewDAO;
        this.wishlistDAO = wishlistDAO;
        this.membershipDAO = membershipDAO;
        this.discountService = discountService;
        this.flashSaleService = flashSaleService;
        this.passwords = passwords;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userDAO.countUsers() > 0) return;
        Random rnd = new Random(42);
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);

        // One hash for all demo customers: BCrypt is slow on purpose.
        String hash = passwords.hash(DEMO_PASSWORD);
        List<User> users = new ArrayList<>();
        for (String[] c : CUSTOMERS) {
            int id = userDAO.createUser(c[0], c[1], hash, c[2], false);
            LocalDateTime joined = now.minusDays(40 + rnd.nextInt(60));
            if (!"REGULAR".equals(c[2])) {
                BigDecimal price = "VIP".equals(c[2]) ? new BigDecimal("2999.00") : new BigDecimal("999.00");
                membershipDAO.insertPayment(id, c[2], price, "UPI", "SC-DEMO-" + id, joined, joined.plusYears(1));
                membershipDAO.upsert(id, c[2], joined, joined.plusYears(1));
            } else {
                membershipDAO.upsert(id, "REGULAR", joined, null);
            }
            users.add(new User(id, c[0], c[1], c[2], false));
        }

        List<Product> products = productDAO.getAllProducts();
        User priya = users.get(0);

        // Priya's orders cover every stage, so the tracking page shows them all.
        int[][] priyaOrders = {{26, 5}, {9, 5}, {2, 3}, {1, 2}, {0, 0}};
        for (int[] spec : priyaOrders) seedOrder(rnd, priya, products, now.minusDays(spec[0]).minusHours(2), spec[1]);

        // Everyone else: random orders spread over 30 days, more of them recently.
        for (int i = 0; i < 40; i++) {
            User u = users.get(1 + rnd.nextInt(users.size() - 1));
            int daysAgo = (int) Math.floor(Math.pow(rnd.nextDouble(), 1.6) * 30);
            LocalDateTime at = now.minusDays(daysAgo).withHour(9 + rnd.nextInt(13)).withMinute(rnd.nextInt(60));
            if (at.isAfter(now)) at = now.minusMinutes(5 + rnd.nextInt(120));
            int stage;
            if (rnd.nextDouble() < 0.08) stage = -1;                       // cancelled
            else if (daysAgo >= 4) stage = 5;                               // delivered
            else if (daysAgo >= 2) stage = 3 + rnd.nextInt(2);             // shipped / out for delivery
            else stage = rnd.nextInt(3);                                    // placed / packed / shipped
            seedOrder(rnd, u, products, at, stage);
        }

        for (String pid : List.of("P105", "P112", "P107")) wishlistDAO.add(priya.getId(), pid, now.minusDays(3));

        // Flash sales: one live now, one starting later today.
        flashSaleService.createSale("P106", new BigDecimal("1299.00"), 15, 1, now, 180);
        flashSaleService.createSale("P102", new BigDecimal("1799.00"), 10, 1, now.plusHours(3), 60);

        log.info("Dev data ready. Customer login: {} / {}", DEMO_EMAIL, DEMO_PASSWORD);
    }

    /**
     * stage: 0 placed, 1 packed, 2 shipped, 3 out for delivery, 4 delivered (no review), 5 delivered + reviews,
     *        -1 cancelled
     */
    private void seedOrder(Random rnd, User user, List<Product> products, LocalDateTime at, int stage) {
        Cart cart = new Cart();
        cart.setCustomerType(user.getCustomerType());
        int lines = 1 + rnd.nextInt(3);
        Set<String> used = new HashSet<>();
        for (int i = 0; i < lines; i++) {
            Product p = products.get(rnd.nextInt(products.size()));
            if (!used.add(p.getProductId())) continue;
            Product fresh = productDAO.getById(p.getProductId());
            int qty = p.getPrice().compareTo(new BigDecimal("500")) < 0 && rnd.nextInt(4) == 0 ? 5 : 1 + rnd.nextInt(2);
            if (fresh.getStock() - qty < 2) continue; // keep a little stock on every product
            cart.getItems().add(new CartItem(fresh, qty));
        }
        if (cart.isEmpty()) return;

        Bill bill = discountService.calculate(cart);
        String[] place = PLACES[rnd.nextInt(PLACES.length)];
        Order o = new Order();
        o.setUserId(user.getId());
        o.setUserName(user.getName());
        o.setUserEmail(user.getEmail());
        o.setCustomerType(user.getCustomerType());
        o.setSubtotal(bill.getSubtotal());
        o.setTotalDiscount(bill.getBulkDiscount().add(bill.getCategoryDiscount()).add(bill.getCustomerDiscount()));
        o.setGst(bill.getGst());
        o.setFinalAmount(bill.getFinalAmount());
        o.setAddressLine((10 + rnd.nextInt(80)) + ", MG Road, Near City Mall");
        o.setCity(place[0]);
        o.setState(place[1]);
        o.setPincode(place[2]);
        o.setPhone("98" + (10000000 + rnd.nextInt(89999999)));
        o.setOrderSource("CART");

        int orderId = orderDAO.insertOrder(o, at);
        List<OrderItem> items = new ArrayList<>();
        for (CartItem it : cart.getItems()) {
            OrderItem oi = new OrderItem();
            oi.setProductId(it.getProduct().getProductId());
            oi.setQuantity(it.getQuantity());
            oi.setUnitPrice(it.getProduct().getPrice());
            oi.setLineTotal(it.getLineTotal());
            items.add(oi);
            productDAO.reduceStock(oi.getProductId(), oi.getQuantity());
        }
        orderDAO.insertItems(orderId, items);
        orderDAO.insertHistory(orderId, OrderStatus.PLACED, at, "customer", null);

        if (stage == -1) {
            LocalDateTime t = at.plusHours(1);
            orderDAO.cancelIfCurrent(orderId, OrderStatus.PLACED, "Ordered by mistake", t);
            for (OrderItem it : items) productDAO.restoreStock(it.getProductId(), it.getQuantity());
            orderDAO.insertHistory(orderId, OrderStatus.CANCELLED, t, "customer", "Ordered by mistake");
            return;
        }

        OrderStatus[] path = {OrderStatus.PACKED, OrderStatus.SHIPPED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED};
        int[] hoursAfter = {3, 18, 40, 46};
        OrderStatus current = OrderStatus.PLACED;
        int steps = Math.min(stage, 4);
        LocalDateTime nowCap = LocalDateTime.now(clock);
        for (int i = 0; i < steps; i++) {
            LocalDateTime t = at.plusHours(hoursAfter[i]);
            if (t.isAfter(nowCap)) t = nowCap.minusMinutes(5L * (steps - i));
            orderDAO.updateStatusIfCurrent(orderId, current, path[i]);
            orderDAO.insertHistory(orderId, path[i], t, "admin:seed", null);
            current = path[i];
        }
        if (stage == 5) {
            for (OrderItem it : items) {
                if (rnd.nextInt(3) == 0 || reviewDAO.hasReviewed(user.getId(), it.getProductId())) continue;
                int rating = rnd.nextInt(10) < 7 ? 5 : 4 - rnd.nextInt(2);
                reviewDAO.insert(orderId, it.getProductId(), user.getId(), user.getName(), rating,
                        FEEDBACK[rnd.nextInt(FEEDBACK.length)], at.plusDays(3));
            }
        }
    }
}
