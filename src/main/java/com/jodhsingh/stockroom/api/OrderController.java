package com.jodhsingh.stockroom.api;

import com.jodhsingh.stockroom.api.dto.OrderRequest;
import com.jodhsingh.stockroom.api.dto.OrderResponse;
import com.jodhsingh.stockroom.api.dto.PageResponse;
import com.jodhsingh.stockroom.domain.OrderStatus;
import com.jodhsingh.stockroom.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
@Validated
@Tag(name = "Orders", description = "Place orders and move them through their lifecycle")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @Operation(summary = "Place an order and reserve its stock atomically",
            description = "Send an Idempotency-Key header to make checkout retries safe: "
                    + "a replay returns the original order instead of placing a second one.")
    public ResponseEntity<OrderResponse> placeOrder(
            @Valid @RequestBody OrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        OrderService.OrderOutcome outcome = orderService.placeOrder(request, idempotencyKey);
        return ResponseEntity
                .status(outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(outcome.response());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one order by id")
    public OrderResponse getById(@PathVariable UUID id) {
        return orderService.getById(id);
    }

    @GetMapping
    @Operation(summary = "List orders, newest first, optionally filtered by status")
    public PageResponse<OrderResponse> list(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return orderService.list(status, page, size);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Move an order to a new status",
            description = "PENDING -> CONFIRMED -> SHIPPED -> DELIVERED, or CANCELLED from "
                    + "PENDING/CONFIRMED (which returns the reserved stock).")
    public OrderResponse transition(@PathVariable UUID id, @RequestParam OrderStatus status) {
        return orderService.transition(id, status);
    }
}
