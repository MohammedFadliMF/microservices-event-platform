package com.net.eventservice.dto;

import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateTicketTypeRequest {

    @NotBlank(message = "Ticket type name is required")
    @Size(min = 2, max = 100, message = "Name must be between 2 and 100 characters")
    private String name;

    @Size(max = 500, message = "Description cannot exceed 500 characters")
    private String description;

    @NotNull(message = "Price is required")
    @DecimalMin(value = "0.00", message = "Price must be >= 0")
    private BigDecimal price;

    @NotNull(message = "Quota is required")
    @Min(value = 1, message = "Quota must be at least 1")
    private Integer quota;

    @NotNull(message = "Sale start date is required")
    private LocalDateTime saleStart;

    @NotNull(message = "Sale end date is required")
    private LocalDateTime saleEnd;

    @Min(value = 1, message = "minPerOrder must be at least 1")
    private Integer minPerOrder = 1;

    @Min(value = 1, message = "maxPerOrder must be at least 1")
    private Integer maxPerOrder = 10;
}
