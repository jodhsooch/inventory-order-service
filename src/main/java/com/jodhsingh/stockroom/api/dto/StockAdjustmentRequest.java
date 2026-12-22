package com.jodhsingh.stockroom.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Signed adjustment: positive for restocks, negative for damage or corrections. */
public record StockAdjustmentRequest(
        @NotNull Integer delta,
        @Size(max = 200) String reason
) {
}
