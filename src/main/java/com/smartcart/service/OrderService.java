package com.smartcart.service;

import com.smartcart.dao.OrderDAO;
import com.smartcart.dao.ProductDAO;
import com.smartcart.model.*;
import com.smartcart.web.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Placing orders and moving them through their lifecycle.
 * All status rules come from {@link OrderStatus}; this class applies them
 * safely against the database and records every change in the history table.
 */
@Service
public class OrderService {

    private static final Pattern PINCODE = Pattern.compile("^\\d{6}$");
    private static final Pattern PHONE = Pattern.compile("^\\d{10}$");

    private final OrderDAO orderDAO;
    private final ProductDAO productDAO;
    private final com.smartcart.dao.FlashSaleDAO flashSaleDAO;
    private final DiscountService discountService;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public OrderService(OrderDAO orderDAO, ProductDAO productDAO, com.smartcart.dao.FlashSaleDAO flashSaleDAO,
                        DiscountService discountService, ApplicationEventPublisher events, Clock clock) {
        this.orderDAO = orderDAO;
        this.productDAO = productDAO;
        this.flashSaleDAO = flashSaleDAO;
        this.discountService = discountService;
        this.events = events;
        this.clock = clock;
    }

    /* =====================================================================
       PLACING ORDERS
       ===================================================================== */

    /** Result of a successful checkout. */
    public record Placed(int orderId, Bill bill) {
    }

    /**
     * Turns the cart into an order in ONE transaction: order row, items,
     * stock reduction and history all succeed together or not at all.
     * Prices are re-read from the database first, so a price the admin
     * changed after the item went into the cart is the price that is charged.
     */
    @Transactional
    public Placed placeFromCart(Cart cart, User user, Address address) {
        if (cart == null || cart.isEmpty()) throw new IllegalArgumentException("Your bag is empty");
        address.validate();

        // Re-price every line from the database and refuse unavailable products.
        for (CartItem it : cart.getItems()) {
            if (it.getQuantity() <= 0) throw new IllegalArgumentException("Quantity must be at least 1");
            Product db = productDAO.getActiveById(it.getProduct().getProductId());
            if (db == null)
                throw new IllegalArgumentException(it.getProduct().getName() + " is no longer available");
            if (it.getQuantity() > db.getStock())
                throw new IllegalStateException("Only " + db.getStock() + " left of " + db.getName());
            it.setProduct(db);
        }
        cart.setCustomerType(user.getCustomerType() == null ? "REGULAR" : user.getCustomerType());
        Bill bill = discountService.calculate(cart);

        Order o = newOrderHeader(user, address, cart.getCustomerType(), "CART");
        o.setCouponCode(cart.getCouponCode());
        o.setSubtotal(bill.getSubtotal());
        o.setTotalDiscount(bill.getBulkDiscount().add(bill.getCategoryDiscount())
                .add(bill.getCustomerDiscount()).add(bill.getCouponDiscount()));
        o.setGst(bill.getGst());
        o.setFinalAmount(bill.getFinalAmount());

        List<OrderItem> items = new ArrayList<>();
        for (CartItem it : cart.getItems()) {
            items.add(item(it.getProduct().getProductId(), it.getQuantity(), it.getProduct().getPrice()));
        }

        // Take stock in a fixed order (by product id). Two carts holding the
        // same products in different orders can then never deadlock.
        List<OrderItem> byProduct = new ArrayList<>(items);
        byProduct.sort(Comparator.comparing(OrderItem::getProductId));
        for (OrderItem it : byProduct) {
            if (!productDAO.reduceStock(it.getProductId(), it.getQuantity())) {
                // Throwing rolls back everything done so far in this transaction.
                throw new IllegalStateException("Sorry, " + it.getProductId() + " just sold out. Please update your bag.");
            }
        }

        int orderId = createOrder(o, items, "customer");
        return new Placed(orderId, bill);
    }

    /**
     * Inserts an order whose stock has already been taken (cart checkout above,
     * or a flash-sale reservation). Must run inside the caller's transaction.
     */
    @Transactional
    public int createOrder(Order o, List<OrderItem> items, String changedBy) {
        LocalDateTime now = LocalDateTime.now(clock);
        int orderId = orderDAO.insertOrder(o, now);
        orderDAO.insertItems(orderId, items);
        orderDAO.insertHistory(orderId, OrderStatus.PLACED, now, changedBy, null);
        events.publishEvent(new OrderEvents.OrderPlaced(orderId, o.getUserId(), o.getUserName(),
                o.getFinalAmount().toPlainString()));
        return orderId;
    }

    public Order newOrderHeader(User user, Address address, String customerType, String source) {
        Order o = new Order();
        o.setUserId(user.getId());
        o.setUserName(user.getName());
        o.setUserEmail(user.getEmail());
        o.setCustomerType(customerType);
        o.setOrderSource(source);
        o.setAddressLine(address.addressLine());
        o.setCity(address.city());
        o.setState(address.state());
        o.setPincode(address.pincode());
        o.setPhone(address.phone());
        return o;
    }

    public static OrderItem item(String productId, int qty, BigDecimal unitPrice) {
        OrderItem it = new OrderItem();
        it.setProductId(productId);
        it.setQuantity(qty);
        it.setUnitPrice(unitPrice);
        it.setLineTotal(unitPrice.multiply(BigDecimal.valueOf(qty)));
        return it;
    }

    /* =====================================================================
       READING
       ===================================================================== */

    public List<Order> ordersFor(User user) {
        return orderDAO.findByUser(user.getId());
    }

    public List<Order> allOrders() {
        return orderDAO.findAll();
    }

    /* =====================================================================
       STATUS CHANGES
       ===================================================================== */

    /** Admin moves an order forward (PLACED -> PACKED -> ... -> DELIVERED) or cancels it. */
    @Transactional
    public Order adminChangeStatus(int orderId, OrderStatus target, User admin, String note) {
        Order order = orderDAO.findById(orderId);
        if (order == null) throw new NotFoundException("Order not found");
        if (target == OrderStatus.CANCELLED) {
            String reason = note == null || note.isBlank() ? "Cancelled by store" : note.trim();
            cancel(order, reason, "admin:" + admin.getEmail());
        } else {
            move(order, target, "admin:" + admin.getEmail(), note);
        }
        return orderDAO.findById(orderId);
    }

    /** A customer cancels their own order; allowed only before it ships. */
    @Transactional
    public void customerCancel(int orderId, User user, String reason) {
        Order order = orderDAO.findById(orderId);
        // Someone else's order looks exactly like a missing one: no information leak.
        if (order == null || order.getUserId() != user.getId()) throw new NotFoundException("Order not found");
        String r = reason == null || reason.isBlank() ? "Not specified" : reason.trim();
        if (r.length() > 200) r = r.substring(0, 200);
        cancel(order, r, "customer");
    }

    private void move(Order order, OrderStatus target, String actor, String note) {
        OrderStatus current = OrderStatus.parse(order.getStatus());
        if (!current.canMoveTo(target)) {
            throw new IllegalStateException("Order #" + order.getOrderId() + " is " + current.label()
                    + " and cannot be marked " + target.label());
        }
        // Optimistic check: only succeeds if nobody changed the status since we read it.
        if (!orderDAO.updateStatusIfCurrent(order.getOrderId(), current, target)) {
            throw new IllegalStateException("Order #" + order.getOrderId() + " was just updated by someone else. Refresh and try again.");
        }
        orderDAO.insertHistory(order.getOrderId(), target, LocalDateTime.now(clock), actor, trimNote(note));
        events.publishEvent(new OrderEvents.OrderStatusChanged(order.getOrderId(), order.getUserId(),
                target.name(), target.label()));
    }

    private void cancel(Order order, String reason, String actor) {
        OrderStatus current = OrderStatus.parse(order.getStatus());
        if (current == OrderStatus.CANCELLED) throw new IllegalStateException("Order is already cancelled");
        if (!current.isCancellable()) {
            throw new IllegalStateException("Order #" + order.getOrderId() + " is " + current.label()
                    + " and can no longer be cancelled");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!orderDAO.cancelIfCurrent(order.getOrderId(), current, reason, now)) {
            throw new IllegalStateException("Order #" + order.getOrderId() + " was just updated. Refresh and try again.");
        }
        // A flash-sale order gives its unit back to the deal, so someone else can grab it.
        flashSaleDAO.releaseHoldOfCancelledOrder(order.getOrderId());

        // Put the stock back, in product-id order like checkout does.
        List<OrderItem> items = new ArrayList<>(orderDAO.findItems(order.getOrderId()));
        items.sort(Comparator.comparing(OrderItem::getProductId));
        for (OrderItem it : items) productDAO.restoreStock(it.getProductId(), it.getQuantity());

        orderDAO.insertHistory(order.getOrderId(), OrderStatus.CANCELLED, now, actor, reason);
        events.publishEvent(new OrderEvents.OrderStatusChanged(order.getOrderId(), order.getUserId(),
                OrderStatus.CANCELLED.name(), OrderStatus.CANCELLED.label()));
    }

    private static String trimNote(String note) {
        if (note == null || note.isBlank()) return null;
        note = note.trim();
        return note.length() > 200 ? note.substring(0, 200) : note;
    }

    /* =====================================================================
       ADDRESS
       ===================================================================== */

    public record Address(String addressLine, String city, String state, String pincode, String phone) {

        public static Address of(java.util.Map<String, ?> body) {
            if (body == null) throw new IllegalArgumentException("Please fill in your delivery address");
            return new Address(str(body.get("addressLine")), str(body.get("city")), str(body.get("state")),
                    str(body.get("pincode")), digits(str(body.get("phone"))));
        }

        void validate() {
            if (addressLine.isEmpty() || city.isEmpty() || pincode.isEmpty() || phone.isEmpty())
                throw new IllegalArgumentException("Please fill all address fields");
            if (addressLine.length() > 255 || city.length() > 100 || state.length() > 100)
                throw new IllegalArgumentException("Address is too long");
            if (!PINCODE.matcher(pincode).matches())
                throw new IllegalArgumentException("PIN code must be 6 digits");
            if (!PHONE.matcher(phone).matches())
                throw new IllegalArgumentException("Mobile number must be 10 digits");
        }

        private static String str(Object v) {
            return v == null ? "" : v.toString().trim();
        }

        /** "+91 98765 43210" -> "9876543210" */
        private static String digits(String phone) {
            String d = phone.replaceAll("\\D", "");
            if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
            if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
            return d;
        }
    }
}
