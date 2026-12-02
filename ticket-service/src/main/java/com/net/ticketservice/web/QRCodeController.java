package com.net.ticketservice.web;

import com.net.ticketservice.dto.QRScanResponse;
import com.net.ticketservice.services.QRCodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/qr")
@RequiredArgsConstructor
@Tag(name = "QR Codes", description = "QR code management APIs")
@SecurityRequirement(name = "bearerAuth")
public class QRCodeController {

    private final QRCodeService qrCodeService;

    @GetMapping("/validate")
    @PreAuthorize("hasAnyAuthority('USER', 'ORGANIZER', 'ADMIN')")
    @Operation(summary = "Validate a ticket code (USER, ORGANIZER, ADMIN)")
    public ResponseEntity<QRScanResponse> validateQRCode(@RequestParam("qrCode") String qrCode) {
        return ResponseEntity.ok(qrCodeService.validateQRCode(qrCode));
    }

    @PostMapping("/scan")
    @PreAuthorize("hasAnyAuthority('ORGANIZER', 'ADMIN')")
    @Operation(summary = "Scan a ticket code at venue entrance (ORGANIZER owner, ADMIN)")
    public ResponseEntity<QRScanResponse> scanQRCode(
            @RequestParam("qrCode") String qrCode,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {

        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ADMIN".equals(a.getAuthority()));
        return ResponseEntity.ok(qrCodeService.scanQRCode(qrCode, jwt.getSubject(), isAdmin));
    }
}
