package com.jodhsingh.stockroom.repository;

import com.jodhsingh.stockroom.domain.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, Long> {

    boolean existsBySkuIgnoreCase(String sku);

    Page<Product> findByNameContainingIgnoreCaseOrSkuContainingIgnoreCase(
            String name, String sku, Pageable pageable);

    /**
     * Atomically reserves stock. The {@code stockQuantity >= :quantity} guard is
     * evaluated by the database in the same statement that decrements, so two
     * concurrent orders for the last unit cannot both succeed - one updates one
     * row, the other updates zero rows and is rejected. A read-check-write in
     * application code would race; this cannot oversell.
     *
     * @return 1 if stock was reserved, 0 if there was not enough
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Product p set p.stockQuantity = p.stockQuantity - :quantity, "
            + "p.version = p.version + 1 "
            + "where p.id = :id and p.stockQuantity >= :quantity")
    int reserveStock(@Param("id") Long id, @Param("quantity") int quantity);

    /** Returns reserved stock, e.g. when an order is cancelled. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Product p set p.stockQuantity = p.stockQuantity + :quantity, "
            + "p.version = p.version + 1 where p.id = :id")
    int releaseStock(@Param("id") Long id, @Param("quantity") int quantity);

    /**
     * Applies a signed stock adjustment (restock, damage, correction) only if
     * the result stays non-negative.
     *
     * @return 1 if applied, 0 if it would drive stock below zero
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Product p set p.stockQuantity = p.stockQuantity + :delta, "
            + "p.version = p.version + 1 "
            + "where p.id = :id and p.stockQuantity + :delta >= 0")
    int adjustStock(@Param("id") Long id, @Param("delta") int delta);
}
