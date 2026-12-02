package com.net.ticketservice.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalReserveRequest {
    private Long eventId;
    private List<ReserveItemRequest> items;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReserveItemRequest {
        private Long ticketTypeId;
        private Integer quantity;
    }
}
