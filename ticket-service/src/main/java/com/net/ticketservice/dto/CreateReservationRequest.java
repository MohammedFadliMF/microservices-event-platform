package com.net.ticketservice.dto;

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
public class CreateReservationRequest {

    @NotNull(message = "Event ID is required")
    private Long eventId;

    @NotEmpty(message = "At least one ticket item is required")
    @Valid
    private List<ReservationItemRequest> items;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReservationItemRequest {
        @NotNull(message = "ticketTypeId is required")
        private Long ticketTypeId;

        @NotNull(message = "quantity is required")
        @Min(value = 1, message = "quantity must be at least 1")
        private Integer quantity;
    }
}
