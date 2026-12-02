package com.net.ticketservice.dto;

import com.net.ticketservice.enums.TicketStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class TicketDTO {
    private Long id;
    private Long eventId;
    private Long ticketTypeId;
    private String ticketTypeName;
    private BigDecimal pricePaid;
    private TicketStatus status;
    private String ticketCode;
    private String qrCode;
}
