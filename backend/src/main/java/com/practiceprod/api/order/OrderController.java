package com.practiceprod.api.order;

import com.practiceprod.api.order.OrderDtos.OrderDetail;
import com.practiceprod.api.order.OrderDtos.OrderSummary;
import com.practiceprod.api.order.OrderDtos.PageResponse;
import com.practiceprod.domain.order.OrderStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderQueryService service;

    public OrderController(OrderQueryService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<OrderSummary> list(@RequestParam(required = false) OrderStatus status,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size,
                                           @RequestParam(defaultValue = "id") String sort,
                                           @RequestParam(defaultValue = "desc") String direction) {
        return service.list(status, page, size, sort, direction);
    }

    @GetMapping("/{id}")
    public OrderDetail get(@PathVariable Long id) {
        return service.get(id);
    }
}
