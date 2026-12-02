package com.net.ticketservice.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InternalReserveResponse {
    private Long eventId;
    private List<ReservedItemResult> items;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ReservedItemResult {
        private Long ticketTypeId;
        private String name;
        private Integer quantity;
        private BigDecimal unitPrice;
    }
}
