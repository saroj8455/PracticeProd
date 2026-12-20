package com.practiceprod.problems.p001;

import com.practiceprod.problems.p001.OrderCsvWriter.OrderRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The output must stay exactly the same after the fix; only the speed may change. */
class OrderCsvWriterTests {

    private final OrderCsvWriter writer = new OrderCsvWriter();

    @Test
    void writesHeaderAndOneLinePerOrder() {
        var rows = List.of(new OrderRow(1, "Asha Rao", "Pune", "PAID", new BigDecimal("100.50")),
                new OrderRow(2, "Kabir Iyer", null, "NEW", new BigDecimal("7.00")));

        assertThat(writer.toCsv(rows)).isEqualTo("""
                id,customer,city,status,total
                1,Asha Rao,Pune,PAID,100.50
                2,Kabir Iyer,null,NEW,7.00
                """);
    }

    @Test
    void noOrdersGivesOnlyTheHeader() {
        assertThat(writer.toCsv(List.of())).isEqualTo("id,customer,city,status,total\n");
    }
}
