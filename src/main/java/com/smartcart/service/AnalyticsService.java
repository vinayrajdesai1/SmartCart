package com.smartcart.service;

import com.smartcart.dao.AnalyticsDAO;
import com.smartcart.dao.OrderDAO;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds the admin dashboard report and the CSV export. */
@Service
public class AnalyticsService {

    public static final Set<Integer> ALLOWED_DAYS = Set.of(7, 30, 90);
    static final int LOW_STOCK_UNITS = 10;
    static final int LOW_STOCK_DAYS = 14;

    private final AnalyticsDAO dao;
    private final Clock clock;

    public AnalyticsService(AnalyticsDAO dao, Clock clock) {
        this.dao = dao;
        this.clock = clock;
    }

    public Map<String, Object> report(int days) {
        if (!ALLOWED_DAYS.contains(days)) throw new IllegalArgumentException("days must be 7, 30 or 90");

        LocalDate today = LocalDate.now(clock);
        LocalDateTime to = today.plusDays(1).atStartOfDay();          // end of today
        LocalDateTime from = to.minusDays(days);                      // start of the period
        LocalDateTime prevFrom = from.minusDays(days);                // the period before, for growth %

        Map<String, Object> current = dao.periodTotals(from, to);
        Map<String, Object> previous = dao.periodTotals(prevFrom, from);

        BigDecimal revenue = OrderDAO.toMoney(current.get("revenue"));
        BigDecimal prevRevenue = OrderDAO.toMoney(previous.get("revenue"));
        long orders = toLong(current.get("orders"));
        long prevOrders = toLong(previous.get("orders"));
        long cancelled = dao.cancelledCount(from, to);

        Map<String, Object> kpis = new LinkedHashMap<>();
        kpis.put("revenue", revenue);
        kpis.put("revenueGrowthPct", growth(revenue, prevRevenue));
        kpis.put("orders", orders);
        kpis.put("ordersGrowthPct", growth(BigDecimal.valueOf(orders), BigDecimal.valueOf(prevOrders)));
        kpis.put("avgOrderValue", orders == 0 ? BigDecimal.ZERO
                : revenue.divide(BigDecimal.valueOf(orders), 2, RoundingMode.HALF_UP));
        kpis.put("customers", toLong(current.get("customers")));
        kpis.put("discountsGiven", OrderDAO.toMoney(current.get("discounts")));
        kpis.put("cancellationRatePct", orders + cancelled == 0 ? 0.0
                : round1(100.0 * cancelled / (orders + cancelled)));

        Map<String, Object> repeat = dao.repeatRate();
        long customersAllTime = toLong(repeat.get("customers"));
        kpis.put("repeatCustomerRatePct", customersAllTime == 0 ? 0.0
                : round1(100.0 * toLong(repeat.get("repeaters")) / customersAllTime));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("days", days);
        res.put("from", from.toLocalDate().toString());
        res.put("to", today.toString());
        res.put("kpis", kpis);
        res.put("revenueByDay", fillDays(dao.revenueByDay(from, to), from.toLocalDate(), today));
        res.put("topProducts", dao.topProducts(from, to, 5));
        res.put("categories", dao.categoryShare(from, to));
        res.put("customers", newVsReturning(dao.newVsReturning(from, to)));
        res.put("topCustomers", dao.topCustomers(5));
        res.put("lowStock", lowStock());
        res.put("statusCounts", dao.statusCounts());
        return res;
    }

    /** Every day in the range appears, including days with no sales. */
    private List<Map<String, Object>> fillDays(List<AnalyticsDAO.DayRow> rows, LocalDate first, LocalDate last) {
        Map<LocalDate, AnalyticsDAO.DayRow> byDay = new HashMap<>();
        for (AnalyticsDAO.DayRow r : rows) byDay.put(r.day(), r);
        List<Map<String, Object>> out = new ArrayList<>();
        BigDecimal running = BigDecimal.ZERO;
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            AnalyticsDAO.DayRow r = byDay.get(d);
            if (r != null) running = r.runningRevenue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d.toString());
            m.put("orders", r == null ? 0 : r.orders());
            m.put("revenue", r == null ? BigDecimal.ZERO : r.revenue());
            m.put("runningRevenue", running);
            out.add(m);
        }
        return out;
    }

    private Map<String, Object> newVsReturning(Map<String, Object> row) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("newCustomers", toLong(row.get("new_customers")));
        m.put("returningCustomers", toLong(row.get("returning_customers")));
        m.put("returningRevenue", OrderDAO.toMoney(row.get("returning_revenue")));
        return m;
    }

    /**
     * Products that will run out soon: under 10 units, or under 14 days of
     * stock at the last 30 days' sales rate. Most urgent first.
     */
    List<Map<String, Object>> lowStock() {
        LocalDateTime since = LocalDate.now(clock).plusDays(1).atStartOfDay().minusDays(30);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> p : dao.stockAndVelocity(since)) {
            int stock = (int) p.get("stock");
            double perDay = toLong(p.get("unitsSold")) / 30.0;
            Double daysLeft = perDay > 0 ? round1(stock / perDay) : null;
            boolean low = stock <= LOW_STOCK_UNITS || (daysLeft != null && daysLeft <= LOW_STOCK_DAYS);
            if (!low) continue;
            Map<String, Object> m = new LinkedHashMap<>(p);
            m.put("dailySales", round1(perDay));
            m.put("daysLeft", daysLeft);
            m.put("severity", stock == 0 || (daysLeft != null && daysLeft <= 3) ? "critical" : "warning");
            out.add(m);
        }
        out.sort(Comparator.comparingDouble(m -> m.get("daysLeft") == null
                ? (int) m.get("stock") * 1000.0 : (Double) m.get("daysLeft")));
        return out;
    }

    /* ---------------- CSV ---------------- */

    public void writeOrdersCsv(Writer out) throws IOException {
        out.write("order_id,created_at,customer,email,status,source,tier,coupon,items,subtotal,discount,gst,total,city,state,pincode\n");
        IOException[] failure = new IOException[1];
        dao.forEachOrderForExport(rs -> {
            if (failure[0] != null) return;
            try {
                out.write(String.join(",",
                        csv(rs.getString("order_id")),
                        csv(com.smartcart.dao.OrderDAO.formatTs(rs.getTimestamp("created_at"))),
                        csv(rs.getString("user_name")),
                        csv(rs.getString("user_email")),
                        csv(rs.getString("status")),
                        csv(rs.getString("order_source")),
                        csv(rs.getString("customer_type")),
                        csv(rs.getString("coupon_code")),
                        csv(rs.getString("items")),
                        csv(plain(rs.getBigDecimal("subtotal"))),
                        csv(plain(rs.getBigDecimal("total_discount"))),
                        csv(plain(rs.getBigDecimal("gst"))),
                        csv(plain(rs.getBigDecimal("final_amount"))),
                        csv(rs.getString("city")),
                        csv(rs.getString("state")),
                        csv(rs.getString("pincode"))));
                out.write("\n");
            } catch (IOException e) {
                failure[0] = e;
            }
        });
        if (failure[0] != null) throw failure[0];
    }

    /**
     * Quotes a CSV cell. Cells starting with = + - @ are prefixed with ' so
     * Excel does not run them as formulas (CSV injection).
     */
    static String csv(String v) {
        if (v == null || "null".equals(v)) return "";
        String s = v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private static String plain(BigDecimal b) {
        return b == null ? "" : b.toPlainString();
    }

    /* ---------------- helpers ---------------- */

    static Double growth(BigDecimal now, BigDecimal before) {
        if (before == null || before.signum() == 0) return null;   // no baseline: no % shown
        return round1(now.subtract(before).multiply(BigDecimal.valueOf(100))
                .divide(before, 4, RoundingMode.HALF_UP).doubleValue());
    }

    private static long toLong(Object v) {
        if (v == null) return 0;
        if (v instanceof Number n) return n.longValue();
        return Long.parseLong(v.toString());
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
