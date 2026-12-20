package com.practiceprod.api.dashboard;

import com.practiceprod.domain.order.OrderStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;

/** Headline numbers for the dashboard: aggregated in SQL (one GROUP BY), not in Java (P006). */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final JdbcTemplate jdbc;

    public DashboardController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record DashboardStats(long customers, long products, long orders, BigDecimal revenue,
                                 Map<OrderStatus, Long> ordersByStatus) {}

    @GetMapping("/stats")
    @Transactional(readOnly = true)
    public DashboardStats stats() {
        Map<OrderStatus, Long> byStatus = new EnumMap<>(OrderStatus.class);
        for (OrderStatus s : OrderStatus.values()) byStatus.put(s, 0L);
        BigDecimal[] revenue = {BigDecimal.ZERO};
        long[] orders = {0};
        jdbc.query("select status, count(*) as n, coalesce(sum(total) filter (where status in ('PAID','SHIPPED','DELIVERED')), 0) as rev from orders group by status",
                rs -> {
                    long n = rs.getLong("n");
                    byStatus.put(OrderStatus.valueOf(rs.getString("status")), n);
                    orders[0] += n;
                    revenue[0] = revenue[0].add(rs.getBigDecimal("rev"));
                });
        Long customers = jdbc.queryForObject("select count(*) from customer", Long.class);
        Long products = jdbc.queryForObject("select count(*) from product", Long.class);
        return new DashboardStats(customers == null ? 0 : customers, products == null ? 0 : products,
                orders[0], revenue[0], byStatus);
    }
}
