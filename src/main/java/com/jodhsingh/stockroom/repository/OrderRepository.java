package com.jodhsingh.stockroom.repository;

import com.jodhsingh.stockroom.domain.Order;
import com.jodhsingh.stockroom.domain.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    Optional<Order> findByIdempotencyKey(String idempotencyKey);

    Page<Order> findByStatus(OrderStatus status, Pageable pageable);
}
