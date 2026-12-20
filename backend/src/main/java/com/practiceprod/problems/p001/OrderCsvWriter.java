package com.practiceprod.problems.p001;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** P001: turns order rows into CSV text. This is the class to fix. */
@Component
public class OrderCsvWriter {

    static final String HEADER = "id,customer,city,status,total\n";

    public record OrderRow(long id, String customer, String city, String status, BigDecimal total) {}

    public String toCsv(List<OrderRow> rows) {
        String csv = HEADER;
        for (OrderRow r : rows) {
            String line = r.id() + "," + r.customer() + "," + r.city() + "," + r.status() + "," + r.total() + "\n";
            csv = csv + line;   // BUG (P001): copies the whole text so far for every row, O(n²)
        }
        return csv;
    }
}
