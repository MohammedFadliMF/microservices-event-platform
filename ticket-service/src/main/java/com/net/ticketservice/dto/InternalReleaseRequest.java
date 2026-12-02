package com.net.ticketservice.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalReleaseRequest {
    private Long eventId;
    private List<ReleaseItemRequest> items;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReleaseItemRequest {
        private Long ticketTypeId;
        private Integer quantity;
    }
}
