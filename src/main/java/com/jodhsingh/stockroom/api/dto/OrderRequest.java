package com.jodhsingh.stockroom.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record OrderRequest(
        @NotBlank @Email @Size(max = 320) String customerEmail,
        @NotEmpty @Size(max = 20) List<@Valid Line> items
) {
    public record Line(
            @NotNull Long productId,
            @Min(1) @Max(100) int quantity
    ) {
    }

    public OrderRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
