package com.net.eventservice.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalReserveRequest {

    @NotNull(message = "Event ID is required")
    private Long eventId;

    @NotEmpty(message = "At least one item is required")
    @Valid
    private List<ReserveItemRequest> items;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReserveItemRequest {
        @NotNull(message = "ticketTypeId is required")
        private Long ticketTypeId;

        @NotNull(message = "quantity is required")
        @Min(value = 1, message = "quantity must be at least 1")
        private Integer quantity;
    }
}
