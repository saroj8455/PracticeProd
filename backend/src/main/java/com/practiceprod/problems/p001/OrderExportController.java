package com.practiceprod.problems.p001;

import com.practiceprod.common.error.BadRequestException;
import com.practiceprod.problems.p001.OrderCsvWriter.OrderRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** P001: GET /api/problems/p001/export?rows=200000. Logs database time and CSV time separately. */
@RestController
@RequestMapping("/api/problems/p001")
public class OrderExportController {

    private static final Logger log = LoggerFactory.getLogger(OrderExportController.class);
    private static final int MAX_ROWS = 200_000;

    private final JdbcTemplate jdbc;
    private final OrderCsvWriter writer;

    public OrderExportController(JdbcTemplate jdbc, OrderCsvWriter writer) {
        this.jdbc = jdbc;
        this.writer = writer;
    }

    @GetMapping("/export")
    public ResponseEntity<String> export(@RequestParam(defaultValue = "" + MAX_ROWS) int rows) {
        if (rows < 1 || rows > MAX_ROWS) throw new BadRequestException("rows must be between 1 and " + MAX_ROWS);

        long start = System.nanoTime();
        List<OrderRow> orders = jdbc.query("""
                select o.id, c.first_name || ' ' || c.last_name as customer, c.city, o.status, o.total
                from orders o join customer c on c.id = o.customer_id
                order by o.id limit ?
                """,
                (rs, i) -> new OrderRow(rs.getLong("id"), rs.getString("customer"), rs.getString("city"),
                        rs.getString("status"), rs.getBigDecimal("total")),
                rows);
        long loaded = System.nanoTime();
        String csv = writer.toCsv(orders);
        long built = System.nanoTime();

        log.info("P001 export: rows={} db={} ms csv={} ms", orders.size(), (loaded - start) / 1_000_000, (built - loaded) / 1_000_000);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"orders.csv\"")
                .body(csv);
    }
}
