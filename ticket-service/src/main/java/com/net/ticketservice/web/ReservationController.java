package com.net.ticketservice.web;

import com.net.ticketservice.dto.*;
import com.net.ticketservice.services.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/reservations")
@RequiredArgsConstructor
@Tag(name = "Reservations", description = "Reservation management APIs")
@SecurityRequirement(name = "bearerAuth")
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping
    @PreAuthorize("hasAnyAuthority('USER', 'ORGANIZER', 'ADMIN')")
    @Operation(summary = "Create a new multi-item reservation (USER, ORGANIZER, ADMIN)")
    public ResponseEntity<ReservationDTO> createReservation(
            @Valid @RequestBody CreateReservationRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        ReservationDTO reservation = reservationService.createReservation(request, jwt.getSubject());
        return ResponseEntity.status(HttpStatus.CREATED).body(reservation);
    }

    @PatchMapping("/{id}/confirm")
    @PreAuthorize("hasAnyAuthority('ADMIN', 'ORGANIZER')")
    @Operation(summary = "Confirm a reservation (ADMIN, ORGANIZER)")
    public ResponseEntity<ReservationDTO> confirmReservation(@PathVariable Long id) {
        return ResponseEntity.ok(reservationService.confirmReservation(id));
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize("hasAnyAuthority('USER', 'ADMIN')")
    @Operation(summary = "Cancel a reservation (USER owner, ADMIN)")
    public ResponseEntity<Void> cancelReservation(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {

        reservationService.cancelReservation(id, jwt.getSubject(), isAdmin(authentication));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/my-reservations")
    @PreAuthorize("hasAnyAuthority('USER', 'ORGANIZER', 'ADMIN')")
    @Operation(summary = "Get user's reservations (USER, ORGANIZER, ADMIN)")
    public ResponseEntity<List<ReservationDTO>> getUserReservations(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(reservationService.getUserReservations(jwt.getSubject()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('USER', 'ORGANIZER', 'ADMIN')")
    @Operation(summary = "Get reservation by ID (USER owner, ADMIN)")
    public ResponseEntity<ReservationDTO> getReservationById(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {

        return ResponseEntity.ok(reservationService.getReservationById(id, jwt.getSubject(), isAdmin(authentication)));
    }

    @GetMapping("/event/{eventId}")
    @PreAuthorize("hasAnyAuthority('ORGANIZER', 'ADMIN')")
    @Operation(summary = "Get reservations for an event (ORGANIZER owner, ADMIN)")
    public ResponseEntity<List<ReservationDTO>> getEventReservations(
            @PathVariable Long eventId,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {

        return ResponseEntity.ok(reservationService.getEventReservations(eventId, jwt.getSubject(), isAdmin(authentication)));
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ADMIN".equals(a.getAuthority()));
    }
}
