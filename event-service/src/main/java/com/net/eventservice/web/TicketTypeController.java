package com.net.eventservice.web;

import com.net.eventservice.dto.CreateTicketTypeRequest;
import com.net.eventservice.dto.TicketTypeDTO;
import com.net.eventservice.dto.UpdateTicketTypeRequest;
import com.net.eventservice.service.TicketTypeService;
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
@RequestMapping("/api/events/{eventId}/ticket-types")
@RequiredArgsConstructor
@Tag(name = "Ticket Types", description = "Ticket type management per event")
@SecurityRequirement(name = "bearerAuth")
public class TicketTypeController {

    private final TicketTypeService ticketTypeService;

    @PostMapping
    @PreAuthorize("hasAnyAuthority('ORGANIZER', 'ADMIN')")
    @Operation(summary = "Create a ticket type for an event (ORGANIZER owner, ADMIN)")
    public ResponseEntity<TicketTypeDTO> createTicketType(
            @PathVariable Long eventId,
            @Valid @RequestBody CreateTicketTypeRequest request,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {

        boolean isAdmin = hasAdminAuthority(authentication);
        TicketTypeDTO created = ticketTypeService.createTicketType(eventId, request, jwt.getSubject(), isAdmin);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List ticket types for an event (Public)")
    public ResponseEntity<List<TicketTypeDTO>> getTicketTypes(@PathVariable Long eventId) {
        return ResponseEntity.ok(ticketTypeService.getTicketTypesByEvent(eventId));
    }

    @PutMapping("/{typeId}")
    @PreAuthorize("hasAnyAuthority('ORGANIZER', 'ADMIN')")
    @Operation(summary = "Update a ticket type (ORGANIZER owner, ADMIN)")
    public ResponseEntity<TicketTypeDTO> updateTicketType(
            @PathVariable Long eventId,
            @PathVariable Long typeId,
            @Valid @RequestBody UpdateTicketTypeRequest request,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {

        boolean isAdmin = hasAdminAuthority(authentication);
        return ResponseEntity.ok(ticketTypeService.updateTicketType(eventId, typeId, request, jwt.getSubject(), isAdmin));
    }

    @PatchMapping("/{typeId}/deactivate")
    @PreAuthorize("hasAnyAuthority('ORGANIZER', 'ADMIN')")
    @Operation(summary = "Deactivate a ticket type (ORGANIZER owner, ADMIN)")
    public ResponseEntity<TicketTypeDTO> deactivateTicketType(
            @PathVariable Long eventId,
            @PathVariable Long typeId,
            @AuthenticationPrincipal Jwt jwt,
            Authentication authentication) {

        boolean isAdmin = hasAdminAuthority(authentication);
        return ResponseEntity.ok(ticketTypeService.deactivateTicketType(eventId, typeId, jwt.getSubject(), isAdmin));
    }

    private boolean hasAdminAuthority(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ADMIN".equals(a.getAuthority()));
    }
}
