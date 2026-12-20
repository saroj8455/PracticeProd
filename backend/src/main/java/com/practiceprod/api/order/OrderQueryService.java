package com.practiceprod.api.order;

import com.practiceprod.api.order.OrderDtos.*;
import com.practiceprod.common.error.BadRequestException;
import com.practiceprod.common.error.NotFoundException;
import com.practiceprod.domain.order.Order;
import com.practiceprod.domain.order.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class OrderQueryService {

    /** Allow-list: API sort names -> entity paths. Never pass user input straight into ORDER BY (P167). */
    private static final Map<String, String> SORTABLE = Map.of(
            "id", "id",
            "createdAt", "createdAt",
            "total", "total",
            "status", "status");

    static final int MAX_PAGE_SIZE = 100;   // P161: cap page size

    private final OrderQueryRepository repo;

    public OrderQueryService(OrderQueryRepository repo) {
        this.repo = repo;
    }

    public PageResponse<OrderSummary> list(OrderStatus status, int page, int size, String sort, String direction) {
        if (page < 0) throw new BadRequestException("page must be >= 0");
        int safeSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        String path = SORTABLE.get(sort);
        if (path == null) throw new BadRequestException("sort must be one of " + SORTABLE.keySet());
        Sort.Direction dir = "asc".equalsIgnoreCase(direction) ? Sort.Direction.ASC : Sort.Direction.DESC;

        // secondary sort on id keeps paging stable when the primary key has duplicates
        Sort order = Sort.by(dir, path).and(Sort.by(Sort.Direction.DESC, "id"));
        Page<OrderSummary> result = repo.findSummaries(status, PageRequest.of(page, safeSize, order));
        return new PageResponse<>(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    public OrderDetail get(Long id) {
        Order o = repo.findDetailById(id).orElseThrow(() -> NotFoundException.of("Order", id));
        var c = o.getCustomer();
        var customer = new CustomerInfo(c.getId(), c.getFirstName() + " " + c.getLastName(),
                c.getEmail(), c.getPhone(), c.getCity(), c.getState());
        var items = o.getItems().stream()
                .map(i -> new Item(i.getId(), i.getProduct().getId(), i.getProduct().getSku(), i.getProduct().getName(),
                        i.getQuantity(), i.getUnitPrice(), i.getUnitPrice().multiply(BigDecimal.valueOf(i.getQuantity()))))
                .toList();
        var payments = repo.findPayments(id).stream()
                .map(p -> new PaymentInfo(p.getId(), p.getMethod(), p.getStatus(), p.getAmount(),
                        p.getPaymentRef(), p.getCreatedAt()))
                .toList();
        return new OrderDetail(o.getId(), o.getStatus(), o.getTotal(), o.getCreatedAt(), o.getUpdatedAt(),
                customer, items, payments);
    }
}
