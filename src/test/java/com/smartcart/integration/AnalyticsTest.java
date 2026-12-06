package com.smartcart.integration;

import com.smartcart.dao.ProductDAO;
import com.smartcart.model.*;
import com.smartcart.service.AnalyticsService;
import com.smartcart.service.OrderService;
import com.smartcart.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

/** Checks the SQL window-function report against totals computed independently in Java. */
class AnalyticsTest extends IntegrationTest {

    @Autowired AnalyticsService analytics;
    @Autowired OrderService orders;
    @Autowired ProductDAO productDAO;

    private int order(User u, String productId, int qty) {
        Cart c = new Cart();
        c.getItems().add(new CartItem(productDAO.getById(productId), qty));
        return orders.placeFromCart(c, u, address()).orderId();
    }

    @SuppressWarnings("unchecked")
    @Test
    void revenueMatchesAnIndependentSumAndTheDailySeriesAddsUp() {
        User u = newCustomer();
        order(u, "P101", 1);
        int cancelled = order(u, "P101", 1);
        orders.customerCancel(cancelled, u, "test");

        Map<String, Object> r = analytics.report(7);
        Map<String, Object> kpis = (Map<String, Object>) r.get("kpis");

        LocalDateTime from = LocalDate.now(clock).minusDays(6).atStartOfDay();
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        BigDecimal expected = orders.allOrders().stream()
                .filter(o -> !"CANCELLED".equals(o.getStatus()))
                .filter(o -> !LocalDateTime.parse(o.getCreatedAt(), f).isBefore(from))
                .map(Order::getFinalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat((BigDecimal) kpis.get("revenue")).isEqualByComparingTo(expected);

        List<Map<String, Object>> days = (List<Map<String, Object>>) r.get("revenueByDay");
        assertThat(days).hasSize(7);   // gaps filled with zero days
        BigDecimal sum = days.stream().map(d -> new BigDecimal(d.get("revenue").toString()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo(expected);
        assertThat(new BigDecimal(days.get(6).get("runningRevenue").toString())).isEqualByComparingTo(expected);

        Map<String, Object> status = (Map<String, Object>) r.get("statusCounts");
        assertThat(((Number) status.get("CANCELLED")).longValue()).isPositive();
    }

    @SuppressWarnings("unchecked")
    @Test
    void topProductsAreRankedByRevenue() {
        order(newCustomer(), "P107", 1);
        List<Map<String, Object>> top = (List<Map<String, Object>>) analytics.report(30).get("topProducts");
        assertThat(top).isNotEmpty();
        for (int i = 1; i < top.size(); i++) {
            BigDecimal prev = new BigDecimal(top.get(i - 1).get("revenue").toString());
            BigDecimal cur = new BigDecimal(top.get(i).get("revenue").toString());
            assertThat(prev).isGreaterThanOrEqualTo(cur);
            assertThat(((Number) top.get(i).get("rank")).intValue())
                    .isGreaterThanOrEqualTo(((Number) top.get(i - 1).get("rank")).intValue());
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    void eachBuyerIsEitherNewOrReturningNeverBoth() {
        Map<String, Object> r = analytics.report(30);
        Map<String, Object> kpis = (Map<String, Object>) r.get("kpis");
        Map<String, Object> c = (Map<String, Object>) r.get("customers");
        long buyers = ((Number) kpis.get("customers")).longValue();
        long split = ((Number) c.get("newCustomers")).longValue() + ((Number) c.get("returningCustomers")).longValue();
        assertThat(split).isEqualTo(buyers);
    }

    @Test
    void onlySevenThirtyOrNinetyDaysAreAllowed() {
        assertThatThrownBy(() -> analytics.report(13)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void csvExportNeutralisesSpreadsheetFormulas() throws Exception {
        int id = userDAO.createUser("=HYPERLINK(\"http://evil\")", "csv" + System.nanoTime() + "@test.local",
                passwords.hash("Test@1234"), "REGULAR", false);
        order(userDAO.findById(id), "P101", 1);
        StringWriter out = new StringWriter();
        analytics.writeOrdersCsv(out);
        String line = out.toString().lines().filter(l -> l.contains("HYPERLINK")).findFirst().orElseThrow();
        assertThat(line).contains("\"'=HYPERLINK(\"\"http://evil\"\")\"");
    }
}
