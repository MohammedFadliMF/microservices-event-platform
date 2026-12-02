package com.net.eventservice.service;

import com.net.eventservice.dto.*;
import com.net.eventservice.entities.Event;
import com.net.eventservice.entities.TicketType;
import com.net.eventservice.enums.EventStatus;
import com.net.eventservice.exceptions.BadRequestException;
import com.net.eventservice.exceptions.ConflictException;
import com.net.eventservice.exceptions.ForbiddenException;
import com.net.eventservice.exceptions.ResourceNotFoundException;
import com.net.eventservice.repository.EventRepository;
import com.net.eventservice.repository.TicketTypeRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TicketTypeService {

    private final TicketTypeRepository ticketTypeRepository;
    private final EventRepository eventRepository;

    @Transactional
    public TicketTypeDTO createDefaultStandardType(Event event) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime saleEnd = event.getEventDate() != null && event.getEventDate().isAfter(now)
                ? event.getEventDate()
                : now.plusYears(1);

        TicketType standard = TicketType.builder()
                .event(event)
                .name("Standard")
                .description("Default standard ticket")
                .price(BigDecimal.valueOf(event.getPrice() != null ? event.getPrice() : 0.0))
                .quota(event.getCapacity())
                .sold(0)
                .saleStart(now.minusMinutes(1))
                .saleEnd(saleEnd)
                .minPerOrder(1)
                .maxPerOrder(10)
                .active(true)
                .build();

        return toDTO(ticketTypeRepository.save(standard));
    }

    @Transactional
    public TicketTypeDTO createTicketType(Long eventId, CreateTicketTypeRequest request,
                                          String callerKeycloakId, boolean isAdmin) {
        Event event = findEventOrThrow(eventId);
        verifyOwnership(event, callerKeycloakId, isAdmin);

        if (!request.getSaleEnd().isAfter(request.getSaleStart())) {
            throw new BadRequestException("saleEnd must be after saleStart");
        }
        int minPerOrder = request.getMinPerOrder() != null ? request.getMinPerOrder() : 1;
        int maxPerOrder = request.getMaxPerOrder() != null ? request.getMaxPerOrder() : 10;
        if (minPerOrder > maxPerOrder) {
            throw new BadRequestException("minPerOrder cannot exceed maxPerOrder");
        }
        if (ticketTypeRepository.existsByEventIdAndNameIgnoreCase(eventId, request.getName().trim())) {
            throw new ConflictException("Ticket type '" + request.getName() + "' already exists for this event");
        }

        int currentActiveQuota = ticketTypeRepository.sumActiveQuotaByEventId(eventId);
        if (currentActiveQuota + request.getQuota() > event.getCapacity()) {
            throw new BadRequestException(String.format(
                    "Total active ticket quotas (%d + %d = %d) cannot exceed event capacity (%d)",
                    currentActiveQuota, request.getQuota(), currentActiveQuota + request.getQuota(), event.getCapacity()));
        }

        TicketType ticketType = TicketType.builder()
                .event(event)
                .name(request.getName().trim())
                .description(request.getDescription())
                .price(request.getPrice())
                .quota(request.getQuota())
                .sold(0)
                .saleStart(request.getSaleStart())
                .saleEnd(request.getSaleEnd())
                .minPerOrder(minPerOrder)
                .maxPerOrder(maxPerOrder)
                .active(true)
                .build();

        ticketType = ticketTypeRepository.save(ticketType);
        syncEventAvailableTickets(event);
        return toDTO(ticketType);
    }

    public List<TicketTypeDTO> getTicketTypesByEvent(Long eventId) {
        findEventOrThrow(eventId);
        return ticketTypeRepository.findByEventIdOrderByPriceAscIdAsc(eventId).stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public TicketTypeDTO updateTicketType(Long eventId, Long typeId, UpdateTicketTypeRequest request,
                                          String callerKeycloakId, boolean isAdmin) {
        Event event = findEventOrThrow(eventId);
        verifyOwnership(event, callerKeycloakId, isAdmin);

        TicketType ticketType = ticketTypeRepository.findByIdAndEventId(typeId, eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket type not found: " + typeId));

        if (request.getName() != null && !request.getName().trim().equalsIgnoreCase(ticketType.getName())) {
            if (ticketTypeRepository.existsByEventIdAndNameIgnoreCase(eventId, request.getName().trim())) {
                throw new ConflictException("Ticket type '" + request.getName() + "' already exists for this event");
            }
            ticketType.setName(request.getName().trim());
        }
        if (request.getDescription() != null) ticketType.setDescription(request.getDescription());
        if (request.getPrice() != null) ticketType.setPrice(request.getPrice());
        if (request.getSaleStart() != null) ticketType.setSaleStart(request.getSaleStart());
        if (request.getSaleEnd() != null) ticketType.setSaleEnd(request.getSaleEnd());
        if (!ticketType.getSaleEnd().isAfter(ticketType.getSaleStart())) {
            throw new BadRequestException("saleEnd must be after saleStart");
        }

        if (request.getMinPerOrder() != null) ticketType.setMinPerOrder(request.getMinPerOrder());
        if (request.getMaxPerOrder() != null) ticketType.setMaxPerOrder(request.getMaxPerOrder());
        if (ticketType.getMinPerOrder() > ticketType.getMaxPerOrder()) {
            throw new BadRequestException("minPerOrder cannot exceed maxPerOrder");
        }

        boolean newActive = request.getActive() != null ? request.getActive() : ticketType.isActive();
        int newQuota = request.getQuota() != null ? request.getQuota() : ticketType.getQuota();

        if (newQuota < ticketType.getSold()) {
            throw new ConflictException(String.format(
                    "Cannot lower quota (%d) below already sold/reserved count (%d)", newQuota, ticketType.getSold()));
        }

        if (newActive) {
            int currentActiveQuota = ticketTypeRepository.sumActiveQuotaByEventId(eventId);
            int ownPreviousActiveQuota = ticketType.isActive() ? ticketType.getQuota() : 0;
            int projectedTotal = currentActiveQuota - ownPreviousActiveQuota + newQuota;
            if (projectedTotal > event.getCapacity()) {
                throw new BadRequestException(String.format(
                        "Total active ticket quotas (%d) cannot exceed event capacity (%d)",
                        projectedTotal, event.getCapacity()));
            }
        }

        ticketType.setQuota(newQuota);
        ticketType.setActive(newActive);

        ticketType = ticketTypeRepository.save(ticketType);
        syncEventAvailableTickets(event);
        return toDTO(ticketType);
    }

    @Transactional
    public TicketTypeDTO deactivateTicketType(Long eventId, Long typeId,
                                              String callerKeycloakId, boolean isAdmin) {
        Event event = findEventOrThrow(eventId);
        verifyOwnership(event, callerKeycloakId, isAdmin);

        TicketType ticketType = ticketTypeRepository.findByIdAndEventId(typeId, eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket type not found: " + typeId));

        ticketType.setActive(false);
        ticketType = ticketTypeRepository.save(ticketType);
        syncEventAvailableTickets(event);
        return toDTO(ticketType);
    }

    @Transactional
    public InternalReserveResponse reserveItems(InternalReserveRequest request) {
        Event event = findEventOrThrow(request.getEventId());
        if (event.getStatus() != EventStatus.ACTIVE) {
            throw new ConflictException("Event is not active");
        }

        LocalDateTime now = LocalDateTime.now();
        List<InternalReserveResponse.ReservedItemResult> results = new ArrayList<>();

        for (InternalReserveRequest.ReserveItemRequest item : request.getItems()) {
            TicketType ticketType = ticketTypeRepository.findByIdAndEventId(item.getTicketTypeId(), event.getId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Ticket type " + item.getTicketTypeId() + " not found for event " + event.getId()));

            int qty = item.getQuantity();
            if (qty < ticketType.getMinPerOrder() || qty > ticketType.getMaxPerOrder()) {
                throw new BadRequestException(String.format(
                        "Quantity for '%s' must be between %d and %d",
                        ticketType.getName(), ticketType.getMinPerOrder(), ticketType.getMaxPerOrder()));
            }

            int updated = ticketTypeRepository.reserve(ticketType.getId(), qty, now);
            if (updated == 0) {
                throw new ConflictException(
                        "No tickets available or sale window closed for ticket type: " + ticketType.getName());
            }

            results.add(InternalReserveResponse.ReservedItemResult.builder()
                    .ticketTypeId(ticketType.getId())
                    .name(ticketType.getName())
                    .quantity(qty)
                    .unitPrice(ticketType.getPrice())
                    .build());
        }

        syncEventAvailableTickets(event);
        return InternalReserveResponse.builder()
                .eventId(event.getId())
                .items(results)
                .build();
    }

    @Transactional
    public void releaseItems(InternalReleaseRequest request) {
        LocalDateTime now = LocalDateTime.now();
        for (InternalReleaseRequest.ReleaseItemRequest item : request.getItems()) {
            ticketTypeRepository.release(item.getTicketTypeId(), item.getQuantity(), now);
        }
        if (request.getEventId() != null) {
            eventRepository.findById(request.getEventId())
                    .ifPresent(this::syncEventAvailableTickets);
        }
    }

    private void syncEventAvailableTickets(Event event) {
        int available = ticketTypeRepository.sumActiveAvailableByEventId(event.getId());
        event.setAvailableTickets(available);
        eventRepository.save(event);
    }

    private Event findEventOrThrow(Long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
    }

    private void verifyOwnership(Event event, String callerKeycloakId, boolean isAdmin) {
        if (!isAdmin && !event.getOrganizerKeycloakId().equals(callerKeycloakId)) {
            throw new ForbiddenException("You can only manage ticket types for your own events");
        }
    }

    private TicketTypeDTO toDTO(TicketType t) {
        return TicketTypeDTO.builder()
                .id(t.getId())
                .eventId(t.getEvent().getId())
                .name(t.getName())
                .description(t.getDescription())
                .price(t.getPrice())
                .quota(t.getQuota())
                .sold(t.getSold())
                .available(Math.max(0, t.getQuota() - t.getSold()))
                .saleStart(t.getSaleStart())
                .saleEnd(t.getSaleEnd())
                .minPerOrder(t.getMinPerOrder())
                .maxPerOrder(t.getMaxPerOrder())
                .active(t.isActive())
                .createdAt(t.getCreatedAt())
                .updatedAt(t.getUpdatedAt())
                .build();
    }
}
