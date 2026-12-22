package com.jodhsingh.stockroom.service;

import com.jodhsingh.stockroom.api.dto.OrderRequest;
import com.jodhsingh.stockroom.api.dto.OrderResponse;
import com.jodhsingh.stockroom.api.dto.PageResponse;
import com.jodhsingh.stockroom.domain.Order;
import com.jodhsingh.stockroom.domain.OrderItem;
import com.jodhsingh.stockroom.domain.OrderStatus;
import com.jodhsingh.stockroom.domain.Product;
import com.jodhsingh.stockroom.repository.OrderRepository;
import com.jodhsingh.stockroom.repository.ProductRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderService {

    /** {@code replayed} is true when an Idempotency-Key matched an earlier order. */
    public record OrderOutcome(OrderResponse response, boolean replayed) {
    }

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final MeterRegistry meterRegistry;

    public OrderService(OrderRepository orderRepository, ProductRepository productRepository,
                        MeterRegistry meterRegistry) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.meterRegistry = meterRegistry;
    }

    /**
     * Places an order and reserves its stock in one transaction. Either every
     * line is reserved and the order exists, or nothing changes at all - there
     * is no state where stock was taken but no order was recorded.
     */
    @Transactional
    public OrderOutcome placeOrder(OrderRequest request, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = orderRepository.findByIdempotencyKey(idempotencyKey.trim());
            if (existing.isPresent()) {
                return new OrderOutcome(OrderResponse.from(existing.get()), true);
            }
        }

        Map<Long, Integer> quantityByProduct = mergeLines(request.items());

        // Load catalogue snapshots first, then reserve. Lines are processed in
        // product-id order so concurrent multi-line orders always touch rows in
        // the same order, which avoids deadlocks between them.
        List<OrderItem> items = new ArrayList<>();
        for (Map.Entry<Long, Integer> line : quantityByProduct.entrySet()) {
            Product product = productRepository.findById(line.getKey())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Product not found: " + line.getKey()));
            items.add(new OrderItem(product.getId(), product.getSku(), product.getName(),
                    product.getPrice(), line.getValue()));
        }
        for (OrderItem item : items) {
            int reserved = productRepository.reserveStock(item.getProductId(), item.getQuantity());
            if (reserved == 0) {
                // Rolls back the whole transaction, including earlier lines.
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Insufficient stock for product " + item.getSku()
                                + " (requested " + item.getQuantity() + ")");
            }
        }

        Order saved = orderRepository.save(new Order(
                idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.trim(),
                request.customerEmail(), items));
        meterRegistry.counter("stockroom.orders.placed").increment();
        return new OrderOutcome(OrderResponse.from(saved), false);
    }

    @Transactional
    public OrderResponse transition(UUID orderId, OrderStatus target) {
        Order order = findOrThrow(orderId);
        try {
            order.transitionTo(target);
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage());
        }
        Order saved = orderRepository.saveAndFlush(order);
        if (target == OrderStatus.CANCELLED) {
            // Give the reserved stock back in the same transaction as the
            // status change, so the two can never disagree.
            List<OrderItem> items = List.copyOf(saved.getItems());
            for (OrderItem item : items) {
                productRepository.releaseStock(item.getProductId(), item.getQuantity());
            }
            saved = findOrThrow(orderId);
        }
        meterRegistry.counter("stockroom.orders.transition", "to", target.name()).increment();
        return OrderResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public OrderResponse getById(UUID id) {
        return OrderResponse.from(findOrThrow(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> list(OrderStatus status, int page, int size) {
        var pageable = PageRequest.of(page, Math.min(size, 100),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        var orders = status == null
                ? orderRepository.findAll(pageable)
                : orderRepository.findByStatus(status, pageable);
        return PageResponse.from(orders.map(OrderResponse::from));
    }

    private Order findOrThrow(UUID id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found: " + id));
    }

    /** Combines duplicate lines for the same product and sorts by product id. */
    static Map<Long, Integer> mergeLines(List<OrderRequest.Line> lines) {
        Map<Long, Integer> merged = new LinkedHashMap<>();
        lines.stream()
                .sorted(Comparator.comparing(OrderRequest.Line::productId))
                .forEach(line -> merged.merge(line.productId(), line.quantity(), Integer::sum));
        return merged;
    }
}
