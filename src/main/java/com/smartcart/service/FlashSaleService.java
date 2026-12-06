package com.smartcart.service;

import com.smartcart.dao.FlashSaleDAO;
import com.smartcart.dao.ProductDAO;
import com.smartcart.dao.UserDAO;
import com.smartcart.model.*;
import com.smartcart.web.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Flash sales: a few units at a big discount, for a short time, with many
 * buyers clicking at once.
 *
 *  1. reserve():  atomically claims units and takes them out of stock, then
 *                 gives the buyer a HOLD that lasts a few minutes.
 *  2. checkout(): turns the hold into an order (HELD -> CONSUMED).
 *  3. A scheduler expires holds nobody paid for and puts the units back.
 *
 * Guarantees, each backed by the database rather than by Java locks
 * (so they also hold with several app servers):
 *  - never more units sold than the deal has      (conditional UPDATE + CHECK constraint)
 *  - never more than the per-customer limit       (row lock on the customer)
 *  - a retried or double-clicked request never creates a second hold or order
 *                                                 (Idempotency-Key + hold status guard)
 */
@Service
public class FlashSaleService {

    private static final Logger log = LoggerFactory.getLogger(FlashSaleService.class);
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");
    private static final BigDecimal GST = new BigDecimal("0.18");

    private final FlashSaleDAO dao;
    private final ProductDAO productDAO;
    private final UserDAO userDAO;
    private final OrderService orderService;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int holdMinutes;

    public FlashSaleService(FlashSaleDAO dao, ProductDAO productDAO, UserDAO userDAO, OrderService orderService,
                            PlatformTransactionManager txManager, Clock clock,
                            @Value("${smartcart.flash.hold-minutes:10}") int holdMinutes) {
        this.dao = dao;
        this.productDAO = productDAO;
        this.userDAO = userDAO;
        this.orderService = orderService;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.holdMinutes = holdMinutes;
    }

    /* =====================================================================
       BUYER SIDE
       ===================================================================== */

    @Transactional
    public StockHold reserve(int saleId, User user, int qty, String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches())
            throw new IllegalArgumentException("Missing or invalid Idempotency-Key header");

        // Same request sent again (network retry, double click): return the original result.
        StockHold replay = dao.findHoldByIdempotencyKey(user.getId(), idempotencyKey);
        if (replay != null) return checkReplay(replay, saleId);

        // Serialise this customer's reservations so two parallel requests
        // cannot both pass the per-customer limit check below.
        userDAO.lockUserRow(user.getId());
        replay = dao.findHoldByIdempotencyKey(user.getId(), idempotencyKey);
        if (replay != null) return checkReplay(replay, saleId);

        LocalDateTime now = LocalDateTime.now(clock);
        FlashSale sale = dao.findSale(saleId);
        if (sale == null) throw new NotFoundException("Deal not found");
        switch (sale.phaseAt(now)) {
            case "UPCOMING" -> throw new IllegalStateException("This deal hasn't started yet");
            case "ENDED" -> throw new IllegalStateException("This deal has ended");
            default -> { /* LIVE or SOLD_OUT: SOLD_OUT is decided atomically by claimUnits below */ }
        }
        if (qty < 1 || qty > sale.getPerUserLimit())
            throw new IllegalArgumentException("You can buy up to " + sale.getPerUserLimit() + " of this deal");

        // Already holding this deal (e.g. opened it in a second tab): give that hold back.
        StockHold active = dao.findActiveHold(saleId, user.getId(), now);
        if (active != null) return active;

        int taken = dao.unitsTakenByUser(saleId, user.getId(), now);
        if (taken + qty > sale.getPerUserLimit())
            throw new IllegalStateException("Limit " + sale.getPerUserLimit() + " per customer. You already have this deal.");

        // The two atomic steps. If either fails, the exception rolls back both.
        if (!dao.claimUnits(saleId, qty, now))
            throw new IllegalStateException("Sold out! Every unit of this deal has been claimed.");
        if (!productDAO.reduceStock(sale.getProductId(), qty))
            throw new IllegalStateException("Sold out! This product has no stock left.");

        int holdId = dao.insertHold(saleId, user.getId(), qty, now.plusMinutes(holdMinutes), idempotencyKey);
        return dao.findHold(holdId);
    }

    private static StockHold checkReplay(StockHold hold, int saleId) {
        if (hold.getSaleId() != saleId)
            throw new IllegalArgumentException("Idempotency-Key was already used for a different deal");
        return hold;
    }

    /**
     * Places the order for a hold. Calling it twice for the same hold returns
     * the same order id instead of creating a second order.
     */
    @Transactional
    public int checkout(int holdId, User user, OrderService.Address address) {
        // Lock the hold row: a second click waits here until the first one commits.
        StockHold hold = dao.findHoldForUpdate(holdId);
        if (hold == null || hold.getUserId() != user.getId()) throw new NotFoundException("Reservation not found");
        if (StockHold.CONSUMED.equals(hold.getStatus()) && hold.getOrderId() != null) return hold.getOrderId();

        LocalDateTime now = LocalDateTime.now(clock);
        if (!StockHold.HELD.equals(hold.getStatus()) || !hold.getExpiresAt().isAfter(now))
            throw new IllegalStateException("Your reservation has expired. Grab the deal again if units are left.");

        // Validate the address before consuming the hold, so a typo does not burn the reservation.
        address.validate();
        if (!dao.consumeHold(holdId, user.getId(), now))
            throw new IllegalStateException("Your reservation has expired. Grab the deal again if units are left.");

        FlashSale sale = dao.findSale(hold.getSaleId());
        int qty = hold.getQuantity();
        BigDecimal mrp = sale.getRegularPrice().multiply(BigDecimal.valueOf(qty));
        BigDecimal dealTotal = sale.getSalePrice().multiply(BigDecimal.valueOf(qty));
        BigDecimal gst = dealTotal.multiply(GST).setScale(2, RoundingMode.HALF_UP);

        Order o = orderService.newOrderHeader(user, address,
                user.getCustomerType() == null ? "REGULAR" : user.getCustomerType(), "FLASH_SALE");
        o.setSubtotal(mrp);
        o.setTotalDiscount(mrp.subtract(dealTotal));
        o.setGst(gst);
        o.setFinalAmount(dealTotal.add(gst).setScale(2, RoundingMode.HALF_UP));

        // Stock was already taken at reserve time, so createOrder does not touch it.
        int orderId = orderService.createOrder(o,
                List.of(OrderService.item(sale.getProductId(), qty, sale.getSalePrice())), "customer");
        dao.attachOrder(holdId, orderId);
        return orderId;
    }

    /** Buyer changed their mind: units go back to the deal and to stock straight away. */
    @Transactional
    public void release(int holdId, User user) {
        StockHold hold = dao.findHoldForUpdate(holdId);
        if (hold == null || hold.getUserId() != user.getId()) throw new NotFoundException("Reservation not found");
        returnUnits(hold, StockHold.RELEASED);
    }

    /* =====================================================================
       EXPIRY
       ===================================================================== */

    /** Every 15 s: holds whose timer ran out give their units back. Each hold in its own transaction. */
    @Scheduled(fixedDelay = 15_000, initialDelay = 15_000)
    public int expireHolds() {
        LocalDateTime now = LocalDateTime.now(clock);
        int expired = 0;
        for (StockHold candidate : dao.findExpiredHolds(now, 500)) {
            Boolean done = tx.execute(status -> {
                StockHold hold = dao.findHoldForUpdate(candidate.getHoldId());
                if (hold == null || hold.getExpiresAt().isAfter(now)) return false; // not expired after all
                return returnUnits(hold, StockHold.EXPIRED);
            });
            if (Boolean.TRUE.equals(done)) expired++;
        }
        if (expired > 0) log.info("Expired {} flash-sale hold(s)", expired);
        return expired;
    }

    /** HELD -> RELEASED/EXPIRED and give the units back. False if it was not HELD any more. */
    private boolean returnUnits(StockHold hold, String newStatus) {
        if (!dao.endHold(hold.getHoldId(), newStatus)) return false;
        FlashSale sale = dao.findSale(hold.getSaleId());
        dao.unclaimUnits(hold.getSaleId(), hold.getQuantity());
        productDAO.restoreStock(sale.getProductId(), hold.getQuantity());
        return true;
    }

    /* =====================================================================
       READING
       ===================================================================== */

    public List<FlashSale> currentAndUpcoming() {
        return dao.findCurrentAndUpcoming(LocalDateTime.now(clock));
    }

    /** Units this customer has bought or is holding in a sale (counts toward the per-customer limit). */
    public int unitsTakenBy(FlashSale sale, User user) {
        return dao.unitsTakenByUser(sale.getSaleId(), user.getId(), LocalDateTime.now(clock));
    }

    public List<StockHold> activeHolds(User user) {
        return dao.findActiveHoldsForUser(user.getId(), LocalDateTime.now(clock));
    }

    public List<FlashSale> allSales() {
        return dao.findAll();
    }

    public String phase(FlashSale sale) {
        return sale.phaseAt(LocalDateTime.now(clock));
    }

    /* =====================================================================
       ADMIN
       ===================================================================== */

    @Transactional
    public FlashSale createSale(String productId, BigDecimal salePrice, int quantity, int perUserLimit,
                                LocalDateTime startsAt, int durationMinutes) {
        LocalDateTime now = LocalDateTime.now(clock);
        Product p = productDAO.getActiveById(productId);
        if (p == null) throw new IllegalArgumentException("Choose an active product");
        if (salePrice == null || salePrice.signum() <= 0) throw new IllegalArgumentException("Deal price must be above zero");
        if (salePrice.compareTo(p.getPrice()) >= 0)
            throw new IllegalArgumentException("Deal price must be lower than the regular price (" + p.getPrice() + ")");
        if (quantity < 1) throw new IllegalArgumentException("Quantity must be at least 1");
        if (quantity > p.getStock())
            throw new IllegalArgumentException("Only " + p.getStock() + " in stock for " + p.getName());
        if (perUserLimit < 1 || perUserLimit > 5) throw new IllegalArgumentException("Per-customer limit must be 1 to 5");
        if (durationMinutes < 5 || durationMinutes > 24 * 60)
            throw new IllegalArgumentException("Duration must be between 5 minutes and 24 hours");
        if (startsAt == null) startsAt = now;
        if (startsAt.isBefore(now.minusMinutes(1))) throw new IllegalArgumentException("Start time is in the past");
        LocalDateTime endsAt = startsAt.plusMinutes(durationMinutes);
        if (dao.overlapsExistingSale(productId, startsAt, endsAt))
            throw new IllegalArgumentException("This product already has a deal in that time window");

        int saleId = dao.createSale(productId, salePrice.setScale(2, RoundingMode.HALF_UP), quantity, perUserLimit,
                startsAt.withNano(0), endsAt.withNano(0));
        return dao.findSale(saleId);
    }

    @Transactional
    public void endSale(int saleId) {
        if (dao.findSale(saleId) == null) throw new NotFoundException("Deal not found");
        if (!dao.endSale(saleId, LocalDateTime.now(clock))) throw new IllegalStateException("This deal has already ended");
    }
}
