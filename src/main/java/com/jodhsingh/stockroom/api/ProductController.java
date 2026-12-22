package com.jodhsingh.stockroom.api;

import com.jodhsingh.stockroom.api.dto.PageResponse;
import com.jodhsingh.stockroom.api.dto.ProductRequest;
import com.jodhsingh.stockroom.api.dto.ProductResponse;
import com.jodhsingh.stockroom.api.dto.ProductUpdateRequest;
import com.jodhsingh.stockroom.api.dto.StockAdjustmentRequest;
import com.jodhsingh.stockroom.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
@Validated
@Tag(name = "Products", description = "Catalogue and stock management")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a product")
    public ProductResponse create(@Valid @RequestBody ProductRequest request) {
        return productService.create(request);
    }

    @GetMapping
    @Operation(summary = "List products, optionally searching by name or SKU")
    public PageResponse<ProductResponse> list(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return productService.list(q, page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one product by id")
    public ProductResponse getById(@PathVariable Long id) {
        return productService.getById(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update catalogue details (name, description, price)")
    public ProductResponse update(@PathVariable Long id,
                                  @Valid @RequestBody ProductUpdateRequest request) {
        return productService.update(id, request);
    }

    @PostMapping("/{id}/stock-adjustments")
    @Operation(summary = "Adjust stock by a signed delta; stock can never go below zero")
    public ProductResponse adjustStock(@PathVariable Long id,
                                       @Valid @RequestBody StockAdjustmentRequest request) {
        return productService.adjustStock(id, request.delta(), request.reason());
    }
}
