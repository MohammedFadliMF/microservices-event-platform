package com.net.ticketservice.dto;

import com.net.ticketservice.enums.QRScanStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QRScanResponse {
    private QRScanStatus status;
    private Long ticketId;
    private Long eventId;
    private String ticketTypeName;
    private LocalDateTime scannedAt;
    private String message;
}
