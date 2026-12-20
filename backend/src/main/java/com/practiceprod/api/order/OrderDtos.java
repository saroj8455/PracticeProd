package com.practiceprod.api.order;

import com.practiceprod.domain.order.OrderStatus;
import com.practiceprod.domain.payment.PaymentMethod;
import com.practiceprod.domain.payment.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Read models for the UI. Controllers return these, never JPA entities (P093/P065). */
public final class OrderDtos {

    private OrderDtos() {}

    /** One row of the order list. Built by a JPQL constructor projection: one query, no N+1. */
    public record OrderSummary(Long id, Long customerId, String customerName, String city,
                               OrderStatus status, BigDecimal total, Instant createdAt) {}

    public record OrderDetail(Long id, OrderStatus status, BigDecimal total, Instant createdAt, Instant updatedAt,
                              CustomerInfo customer, List<Item> items, List<PaymentInfo> payments) {}

    public record CustomerInfo(Long id, String name, String email, String phone, String city, String state) {}

    public record Item(Long id, Long productId, String sku, String productName,
                       int quantity, BigDecimal unitPrice, BigDecimal lineTotal) {}

    public record PaymentInfo(Long id, PaymentMethod method, PaymentStatus status, BigDecimal amount,
                              String paymentRef, Instant createdAt) {}

    /** Spring Data's Page JSON is not a stable contract, so the API uses its own page shape. */
    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {}
}
