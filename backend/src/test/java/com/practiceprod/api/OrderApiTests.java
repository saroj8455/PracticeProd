package com.practiceprod.api;

import com.practiceprod.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract tests for the read API used by the Angular app. Small fixed dataset per test. */
class OrderApiTests extends IntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void data() {
        jdbc.execute("TRUNCATE payment, order_item, orders, users, customer, product, category RESTART IDENTITY CASCADE");
        jdbc.update("insert into customer(id, first_name, last_name, email, city, state) values (1,'Diya','Sharma','diya@example.com','Bengaluru','KA'), (2,'Rohan','Das','rohan@example.com','Kolkata','WB')");
        jdbc.update("insert into product(id, sku, name, price, stock) values (1,'SKU-1','Laptop',50000.00,10), (2,'SKU-2','Mouse',500.00,100)");
        jdbc.update("insert into orders(id, customer_id, status, total, created_at) values " +
                "(1,1,'PAID',51000.00, now() - interval '3 days'), (2,2,'NEW',500.00, now() - interval '2 days'), (3,1,'PAID',1000.00, now() - interval '1 day')");
        jdbc.update("insert into order_item(order_id, product_id, quantity, unit_price) values (1,1,1,50000.00), (1,2,2,500.00), (2,2,1,500.00), (3,2,2,500.00)");
        jdbc.update("insert into payment(order_id, amount, method, status, payment_ref) values (1,51000.00,'UPI','SUCCEEDED','PAY-1')");
    }

    @Test
    void listIsNewestFirstWithCustomerName() throws Exception {
        mvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].id", contains(3, 2, 1)))
                .andExpect(jsonPath("$.content[0].customerName").value("Diya Sharma"))
                .andExpect(jsonPath("$.content[0].createdAt", endsWith("Z")));
    }

    @Test
    void filterSortAndPage() throws Exception {
        mvc.perform(get("/api/orders").param("status", "PAID").param("sort", "total").param("direction", "asc"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].id", contains(3, 1)));
        mvc.perform(get("/api/orders").param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.content[*].id", contains(1)))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void pageSizeIsCapped() throws Exception {
        mvc.perform(get("/api/orders").param("size", "100000"))
                .andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void badInputIs400NotServerError() throws Exception {
        mvc.perform(get("/api/orders").param("sort", "name;drop table orders"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", startsWith("sort must be one of")));
        mvc.perform(get("/api/orders").param("status", "NOPE"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/orders").param("page", "-1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void detailHasCustomerItemsAndPayments() throws Exception {
        mvc.perform(get("/api/orders/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customer.name").value("Diya Sharma"))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.sku=='SKU-2')].lineTotal", contains(1000.00)))
                .andExpect(jsonPath("$.payments[0].method").value("UPI"));
    }

    @Test
    void unknownOrderIs404ProblemDetail() throws Exception {
        mvc.perform(get("/api/orders/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order 999 not found"));
    }

    @Test
    void dashboardStats() throws Exception {
        mvc.perform(get("/api/dashboard/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders").value(3))
                .andExpect(jsonPath("$.customers").value(2))
                .andExpect(jsonPath("$.ordersByStatus.PAID").value(2))
                .andExpect(jsonPath("$.ordersByStatus.CANCELLED").value(0))
                .andExpect(jsonPath("$.revenue").value(52000.00));
    }
}
