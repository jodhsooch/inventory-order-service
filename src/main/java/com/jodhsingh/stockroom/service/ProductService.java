package com.jodhsingh.stockroom.service;

import com.jodhsingh.stockroom.api.dto.PageResponse;
import com.jodhsingh.stockroom.api.dto.ProductRequest;
import com.jodhsingh.stockroom.api.dto.ProductResponse;
import com.jodhsingh.stockroom.api.dto.ProductUpdateRequest;
import com.jodhsingh.stockroom.domain.Product;
import com.jodhsingh.stockroom.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        if (productRepository.existsBySkuIgnoreCase(request.sku().trim())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A product with SKU '" + request.sku().trim() + "' already exists");
        }
        Product saved = productRepository.save(new Product(
                request.sku().trim(), request.name().trim(), request.description(),
                request.price(), request.stockQuantity()));
        return ProductResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public ProductResponse getById(Long id) {
        return ProductResponse.from(findOrThrow(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> list(String query, int page, int size) {
        var pageable = PageRequest.of(page, Math.min(size, 100), Sort.by("name"));
        var products = (query == null || query.isBlank())
                ? productRepository.findAll(pageable)
                : productRepository.findByNameContainingIgnoreCaseOrSkuContainingIgnoreCase(
                        query.trim(), query.trim(), pageable);
        return PageResponse.from(products.map(ProductResponse::from));
    }

    @Transactional
    public ProductResponse update(Long id, ProductUpdateRequest request) {
        Product product = findOrThrow(id);
        product.updateDetails(request.name().trim(), request.description(), request.price());
        return ProductResponse.from(productRepository.save(product));
    }

    @Transactional
    public ProductResponse adjustStock(Long id, int delta, String reason) {
        findOrThrow(id);
        if (delta == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Stock adjustment delta must not be zero");
        }
        int updated = productRepository.adjustStock(id, delta);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Adjustment of " + delta + " would drive stock below zero for product " + id);
        }
        log.info("Adjusted stock of product {} by {} ({})", id, delta,
                reason == null || reason.isBlank() ? "no reason given" : reason);
        return ProductResponse.from(findOrThrow(id));
    }

    private Product findOrThrow(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Product not found: " + id));
    }
}
