package com.jodhsingh.stockroom.api.dto;

import com.jodhsingh.stockroom.domain.Order;
import com.jodhsingh.stockroom.domain.OrderItem;
import com.jodhsingh.stockroom.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        String customerEmail,
        OrderStatus status,
        BigDecimal totalAmount,
        List<Item> items,
        Instant createdAt,
        Instant updatedAt
) {
    public record Item(
            Long productId,
            String sku,
            String productName,
            BigDecimal unitPrice,
            int quantity,
            BigDecimal lineTotal
    ) {
        static Item from(OrderItem item) {
            return new Item(item.getProductId(), item.getSku(), item.getProductName(),
                    item.getUnitPrice(), item.getQuantity(), item.lineTotal());
        }
    }

    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(), order.getCustomerEmail(), order.getStatus(),
                order.getTotalAmount(),
                order.getItems().stream().map(Item::from).toList(),
                order.getCreatedAt(), order.getUpdatedAt());
    }
}
