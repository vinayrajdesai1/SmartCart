package com.smartcart.integration;

import com.smartcart.dao.FlashSaleDAO;
import com.smartcart.dao.OrderDAO;
import com.smartcart.dao.ProductDAO;
import com.smartcart.model.*;
import com.smartcart.service.FlashSaleService;
import com.smartcart.service.OrderService;
import com.smartcart.support.IntegrationTest;
import com.smartcart.web.NotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;

/**
 * The flash sale must never oversell, never double-charge a retry, and always
 * give unpaid units back. Each test uses its own product so they can't collide.
 */
class FlashSaleTest extends IntegrationTest {

    @Autowired FlashSaleService flash;
    @Autowired FlashSaleDAO flashDAO;
    @Autowired ProductDAO productDAO;
    @Autowired OrderDAO orderDAO;
    @Autowired OrderService orders;
    @Autowired JdbcTemplate jdbc;

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private FlashSale liveSale(String productId, int units, int perUser) {
        BigDecimal price = productDAO.getById(productId).getPrice().multiply(new BigDecimal("0.5"));
        return flash.createSale(productId, price, units, perUser, null, 60);
    }

    private void endAnySale(String productId) {
        // Tests in this class may run in any order; clear earlier deals on the same product.
        LocalDateTime now = LocalDateTime.now(clock);
        jdbc.update("UPDATE flash_sales SET starts_at = LEAST(starts_at, ?), ends_at = ? WHERE product_id = ? AND ends_at > ?",
                now.minusSeconds(2), now.minusSeconds(1), productId, now.minusSeconds(1));
    }

    private int heldUnits(int saleId) {
        Integer n = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity),0) FROM stock_holds WHERE sale_id = ? AND status IN ('HELD','CONSUMED')",
                Integer.class, saleId);
        return n == null ? 0 : n;
    }

    @Test
    void twoHundredShoppersRaceForTwentyFiveUnitsAndExactlyTwentyFiveWin() throws Exception {
        endAnySale("P109");
        FlashSale sale = liveSale("P109", 25, 1);
        int stockBefore = productDAO.getById("P109").getStock();
        List<User> shoppers = IntStream.range(0, 200).mapToObj(i -> newCustomer()).toList();

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger won = new AtomicInteger(), soldOut = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();
        for (User u : shoppers) {
            futures.add(pool.submit(() -> {
                go.await();
                try {
                    flash.reserve(sale.getSaleId(), u, 1, key());
                    won.incrementAndGet();
                } catch (IllegalStateException e) {
                    if (e.getMessage().startsWith("Sold out")) soldOut.incrementAndGet();
                    else unexpected.add(e);
                } catch (Throwable t) {
                    unexpected.add(t);
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(unexpected).isEmpty();
        assertThat(won.get()).isEqualTo(25);
        assertThat(soldOut.get()).isEqualTo(175);
        assertThat(flashDAO.findSale(sale.getSaleId()).getClaimedQty()).isEqualTo(25);
        assertThat(heldUnits(sale.getSaleId())).isEqualTo(25);
        assertThat(productDAO.getById("P109").getStock()).isEqualTo(stockBefore - 25);
    }

    @Test
    void retryWithSameKeyReturnsTheSameHoldEvenInParallel() throws Exception {
        endAnySale("P110");
        FlashSale sale = liveSale("P110", 10, 1);
        User u = newCustomer();
        String k = key();

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<StockHold>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) results.add(pool.submit(() -> flash.reserve(sale.getSaleId(), u, 1, k)));
        Set<Integer> holdIds = new HashSet<>();
        for (Future<StockHold> f : results) holdIds.add(f.get(30, TimeUnit.SECONDS).getHoldId());
        pool.shutdown();

        assertThat(holdIds).hasSize(1);
        assertThat(flashDAO.findSale(sale.getSaleId()).getClaimedQty()).isEqualTo(1);

        // The same key can't be reused for a different deal.
        endAnySale("P101");
        FlashSale other = liveSale("P101", 5, 1);
        assertThatThrownBy(() -> flash.reserve(other.getSaleId(), u, 1, k))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void oneShopperClickingManyTimesWithNewKeysStillGetsOnlyTheirLimit() throws Exception {
        endAnySale("P102");
        FlashSale sale = liveSale("P102", 10, 1);
        User u = newCustomer();

        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 10; i++) results.add(pool.submit(() -> flash.reserve(sale.getSaleId(), u, 1, key()).getHoldId()));
        Set<Integer> holdIds = new HashSet<>();
        for (Future<Integer> f : results) holdIds.add(f.get(30, TimeUnit.SECONDS));
        pool.shutdown();

        assertThat(holdIds).hasSize(1);   // every click gets the one existing reservation back
        assertThat(flashDAO.findSale(sale.getSaleId()).getClaimedQty()).isEqualTo(1);
    }

    @Test
    void checkoutTwiceGivesOneOrderAtTheDealPrice() throws Exception {
        endAnySale("P115");
        FlashSale sale = liveSale("P115", 5, 1);
        User u = newCustomer();
        StockHold hold = flash.reserve(sale.getSaleId(), u, 1, key());

        ExecutorService pool = Executors.newFixedThreadPool(5);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 5; i++) results.add(pool.submit(() -> flash.checkout(hold.getHoldId(), u, address())));
        Set<Integer> orderIds = new HashSet<>();
        for (Future<Integer> f : results) orderIds.add(f.get(30, TimeUnit.SECONDS));
        pool.shutdown();

        assertThat(orderIds).hasSize(1);
        assertThat(orders.ordersFor(u)).hasSize(1);
        Order o = orderDAO.findById(orderIds.iterator().next());
        assertThat(o.getOrderSource()).isEqualTo("FLASH_SALE");
        assertThat(o.getFinalAmount()).isEqualByComparingTo(
                sale.getSalePrice().multiply(new BigDecimal("1.18")).setScale(2, java.math.RoundingMode.HALF_UP));
        assertThat(flashDAO.findSale(sale.getSaleId()).getSoldQty()).isEqualTo(1);

        // Bought: the limit is used up, a new click is refused.
        assertThatThrownBy(() -> flash.reserve(sale.getSaleId(), u, 1, key()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Limit");
    }

    @Test
    void unpaidHoldExpiresAndGivesTheUnitBack() {
        endAnySale("P108");
        FlashSale sale = liveSale("P108", 3, 1);
        int stockBefore = productDAO.getById("P108").getStock();
        User u = newCustomer();
        StockHold hold = flash.reserve(sale.getSaleId(), u, 1, key());
        assertThat(productDAO.getById("P108").getStock()).isEqualTo(stockBefore - 1);

        clock.advance(Duration.ofMinutes(11));
        // Too late to pay, even before the cleanup job has run.
        assertThatThrownBy(() -> flash.checkout(hold.getHoldId(), u, address()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("expired");

        assertThat(flash.expireHolds()).isGreaterThanOrEqualTo(1);
        assertThat(flashDAO.findHold(hold.getHoldId()).getStatus()).isEqualTo("EXPIRED");
        assertThat(flashDAO.findSale(sale.getSaleId()).getClaimedQty()).isZero();
        assertThat(productDAO.getById("P108").getStock()).isEqualTo(stockBefore);

        // Running the job again changes nothing (no double restock).
        flash.expireHolds();
        assertThat(productDAO.getById("P108").getStock()).isEqualTo(stockBefore);

        // The same shopper may try again: an expired hold doesn't count toward the limit.
        assertThat(flash.reserve(sale.getSaleId(), u, 1, key()).getStatus()).isEqualTo("HELD");
    }

    @Test
    void releasingAHoldReturnsTheUnitImmediately() {
        endAnySale("P103");
        FlashSale sale = liveSale("P103", 2, 1);
        int stockBefore = productDAO.getById("P103").getStock();
        User u = newCustomer();
        StockHold hold = flash.reserve(sale.getSaleId(), u, 1, key());

        User stranger = newCustomer();
        assertThatThrownBy(() -> flash.release(hold.getHoldId(), stranger)).isInstanceOf(NotFoundException.class);

        flash.release(hold.getHoldId(), u);
        assertThat(flashDAO.findHold(hold.getHoldId()).getStatus()).isEqualTo("RELEASED");
        assertThat(flashDAO.findSale(sale.getSaleId()).getClaimedQty()).isZero();
        assertThat(productDAO.getById("P103").getStock()).isEqualTo(stockBefore);
        flash.release(hold.getHoldId(), u);   // second release is a no-op
        assertThat(productDAO.getById("P103").getStock()).isEqualTo(stockBefore);
    }

    @Test
    void cancellingAFlashOrderPutsTheUnitBackIntoTheDeal() {
        endAnySale("P104");
        FlashSale sale = liveSale("P104", 2, 1);
        int stockBefore = productDAO.getById("P104").getStock();
        User u = newCustomer();
        int orderId = flash.checkout(flash.reserve(sale.getSaleId(), u, 1, key()).getHoldId(), u, address());
        assertThat(flashDAO.findSale(sale.getSaleId()).getRemainingQty()).isEqualTo(1);

        orders.customerCancel(orderId, u, "Ordered by mistake");
        assertThat(flashDAO.findSale(sale.getSaleId()).getClaimedQty()).isZero();
        assertThat(productDAO.getById("P104").getStock()).isEqualTo(stockBefore);
    }

    @Test
    void cannotGrabBeforeTheStartOrAfterTheEnd() {
        endAnySale("P106");
        FlashSale later = flash.createSale("P106", new BigDecimal("999"), 5, 1, LocalDateTime.now(clock).plusHours(2), 30);
        User u = newCustomer();
        assertThatThrownBy(() -> flash.reserve(later.getSaleId(), u, 1, key()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("hasn't started");

        endAnySale("P107");
        FlashSale now = liveSale("P107", 5, 1);
        flash.endSale(now.getSaleId());
        assertThatThrownBy(() -> flash.reserve(now.getSaleId(), u, 1, key()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ended");
    }

    @Test
    void adminInputIsValidated() {
        endAnySale("P105");
        Product p = productDAO.getById("P105");
        assertThatThrownBy(() -> flash.createSale("P105", p.getPrice(), 5, 1, null, 60))
                .hasMessageContaining("lower than the regular price");
        assertThatThrownBy(() -> flash.createSale("P105", new BigDecimal("10"), p.getStock() + 1, 1, null, 60))
                .hasMessageContaining("in stock");
        assertThatThrownBy(() -> flash.createSale("P105", new BigDecimal("10"), 1, 1, LocalDateTime.now(clock).minusHours(1), 60))
                .hasMessageContaining("past");
        flash.createSale("P105", new BigDecimal("10"), 1, 1, null, 60);
        assertThatThrownBy(() -> flash.createSale("P105", new BigDecimal("10"), 1, 1, null, 60))
                .hasMessageContaining("already has a deal");
        assertThatThrownBy(() -> flash.reserve(1, newCustomer(), 1, "short"))
                .hasMessageContaining("Idempotency-Key");
    }
}
