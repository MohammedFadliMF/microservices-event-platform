package com.net.eventservice.web;

import com.net.eventservice.dto.InternalReleaseRequest;
import com.net.eventservice.dto.InternalReserveRequest;
import com.net.eventservice.dto.InternalReserveResponse;
import com.net.eventservice.service.TicketTypeService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/internal/ticket-types")
@RequiredArgsConstructor
@Hidden
public class InternalTicketTypeController {

    private final TicketTypeService ticketTypeService;

    @PostMapping("/reserve")
    public ResponseEntity<InternalReserveResponse> reserve(@Valid @RequestBody InternalReserveRequest request) {
        return ResponseEntity.ok(ticketTypeService.reserveItems(request));
    }

    @PostMapping("/release")
    public ResponseEntity<Void> release(@Valid @RequestBody InternalReleaseRequest request) {
        ticketTypeService.releaseItems(request);
        return ResponseEntity.noContent().build();
    }
}
