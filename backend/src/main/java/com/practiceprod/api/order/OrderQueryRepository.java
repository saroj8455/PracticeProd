package com.practiceprod.api.order;

import com.practiceprod.api.order.OrderDtos.OrderSummary;
import com.practiceprod.domain.order.Order;
import com.practiceprod.domain.order.OrderStatus;
import com.practiceprod.domain.payment.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** Read-side queries for the UI API. */
public interface OrderQueryRepository extends Repository<Order, Long> {

    String SUMMARY = """
            select new com.practiceprod.api.order.OrderDtos$OrderSummary(
                o.id, c.id, concat(c.firstName, ' ', c.lastName), c.city, o.status, o.total, o.createdAt)
            from Order o join o.customer c
            """;

    @Query(value = SUMMARY + " where (:status is null or o.status = :status)",
           countQuery = "select count(o) from Order o where (:status is null or o.status = :status)")
    Page<OrderSummary> findSummaries(@Param("status") OrderStatus status, Pageable pageable);

    @Query("""
            select distinct o from Order o
            join fetch o.customer
            left join fetch o.items i
            left join fetch i.product
            where o.id = :id
            """)
    Optional<Order> findDetailById(@Param("id") Long id);

    @Query("select p from Payment p where p.order.id = :orderId order by p.createdAt")
    List<Payment> findPayments(@Param("orderId") Long orderId);
}
