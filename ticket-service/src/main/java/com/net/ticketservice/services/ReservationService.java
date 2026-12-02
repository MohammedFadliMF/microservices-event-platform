package com.net.ticketservice.services;

import com.net.ticketservice.clients.EventServiceClient;
import com.net.ticketservice.dto.*;
import com.net.ticketservice.entities.Reservation;
import com.net.ticketservice.entities.Ticket;
import com.net.ticketservice.enums.ReservationStatus;
import com.net.ticketservice.enums.TicketStatus;
import com.net.ticketservice.exceptions.ConflictException;
import com.net.ticketservice.exceptions.ForbiddenException;
import com.net.ticketservice.exceptions.ResourceNotFoundException;
import com.net.ticketservice.repository.ReservationRepository;
import com.net.ticketservice.repository.TicketRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReservationService {

    private final ReservationRepository reservationRepository;
    private final TicketRepository ticketRepository;
    private final EventServiceClient eventServiceClient;
    private final QRCodeService qrCodeService;

    @Transactional
    public ReservationDTO createReservation(CreateReservationRequest request, String userKeycloakId) {
        InternalReserveRequest reserveRequest = new InternalReserveRequest(
                request.getEventId(),
                request.getItems().stream()
                        .map(i -> new InternalReserveRequest.ReserveItemRequest(i.getTicketTypeId(), i.getQuantity()))
                        .collect(Collectors.toList())
        );

        InternalReserveResponse reserveResponse = eventServiceClient.reserveTicketTypes(reserveRequest);

        try {
            int totalQuantity = reserveResponse.getItems().stream()
                    .mapToInt(InternalReserveResponse.ReservedItemResult::getQuantity)
                    .sum();

            BigDecimal totalAmount = reserveResponse.getItems().stream()
                    .map(item -> item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            Reservation reservation = new Reservation();
            reservation.setUserKeycloakId(userKeycloakId);
            reservation.setEventId(request.getEventId());
            reservation.setReservationDate(LocalDateTime.now());
            reservation.setStatus(ReservationStatus.PENDING);
            reservation.setQuantity(totalQuantity);
            reservation.setTotalAmount(totalAmount);
            reservation.setExpiryDate(LocalDateTime.now().plusMinutes(15));

            reservation = reservationRepository.save(reservation);

            List<Ticket> tickets = new ArrayList<>();
            for (InternalReserveResponse.ReservedItemResult item : reserveResponse.getItems()) {
                for (int i = 0; i < item.getQuantity(); i++) {
                    Ticket ticket = new Ticket();
                    ticket.setEventId(request.getEventId());
                    ticket.setTicketTypeId(item.getTicketTypeId());
                    ticket.setTicketTypeName(item.getName());
                    ticket.setPricePaid(item.getUnitPrice());
                    ticket.setPrice(item.getUnitPrice().doubleValue());
                    ticket.setStatus(TicketStatus.RESERVED);
                    ticket.setReservation(reservation);
                    tickets.add(ticketRepository.save(ticket));
                }
            }

            reservation.setTickets(tickets);

            if (totalAmount.compareTo(BigDecimal.ZERO) == 0) {
                confirmReservationInternal(reservation);
            }

            return convertToDTO(reservation);
        } catch (Exception ex) {
            compensateReserve(reserveResponse);
            throw ex;
        }
    }

    @Transactional
    public ReservationDTO confirmReservation(Long reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found: " + reservationId));

        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new ConflictException("Reservation is not in PENDING status (current: " + reservation.getStatus() + ")");
        }

        if (reservation.getExpiryDate() != null && reservation.getExpiryDate().isBefore(LocalDateTime.now())) {
            expireReservationInternal(reservation);
            throw new ConflictException("Reservation has expired");
        }

        confirmReservationInternal(reservation);
        return convertToDTO(reservation);
    }

    private void confirmReservationInternal(Reservation reservation) {
        reservation.setStatus(ReservationStatus.CONFIRMED);
        for (Ticket ticket : reservation.getTickets()) {
            ticket.setStatus(TicketStatus.SOLD);
            ticketRepository.save(ticket);
            ticket.setTicketQR(qrCodeService.generateQRCodeForTicket(ticket));
        }
        reservationRepository.save(reservation);
    }

    @Transactional
    public void cancelReservation(Long reservationId, String callerKeycloakId, boolean isAdmin) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found: " + reservationId));

        if (!isAdmin && !reservation.getUserKeycloakId().equals(callerKeycloakId)) {
            throw new ForbiddenException("You can only cancel your own reservations");
        }

        if (reservation.getStatus() == ReservationStatus.CANCELLED
                || reservation.getStatus() == ReservationStatus.EXPIRED) {
            throw new ConflictException("Reservation is already " + reservation.getStatus());
        }

        reservation.setStatus(ReservationStatus.CANCELLED);
        for (Ticket ticket : reservation.getTickets()) {
            ticket.setStatus(TicketStatus.CANCELLED);
            ticketRepository.save(ticket);
        }
        reservationRepository.save(reservation);

        releaseReservationStock(reservation);
    }

    public List<ReservationDTO> getUserReservations(String userKeycloakId) {
        return reservationRepository.findByUserKeycloakId(userKeycloakId).stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    public ReservationDTO getReservationById(Long id, String callerKeycloakId, boolean isAdmin) {
        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found: " + id));
        if (!isAdmin && !reservation.getUserKeycloakId().equals(callerKeycloakId)) {
            throw new ForbiddenException("You can only view your own reservations");
        }
        return convertToDTO(reservation);
    }

    public List<ReservationDTO> getEventReservations(Long eventId, String callerKeycloakId, boolean isAdmin) {
        if (!isAdmin) {
            EventDTO event = eventServiceClient.getEventById(eventId);
            if (event == null || !callerKeycloakId.equals(event.getOrganizerKeycloakId())) {
                throw new ForbiddenException("You can only view reservations for your own events");
            }
        }
        return reservationRepository.findByEventId(eventId).stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public void processExpiredReservations() {
        List<Reservation> expiredReservations = reservationRepository
                .findExpiredReservations(ReservationStatus.PENDING, LocalDateTime.now());

        for (Reservation reservation : expiredReservations) {
            try {
                expireReservationInternal(reservation);
            } catch (Exception e) {
                log.error("Failed to expire reservation {}: {}", reservation.getId(), e.getMessage());
            }
        }
    }

    private void expireReservationInternal(Reservation reservation) {
        if (reservation.getStatus() != ReservationStatus.PENDING) {
            return;
        }
        reservation.setStatus(ReservationStatus.EXPIRED);
        for (Ticket ticket : reservation.getTickets()) {
            ticket.setStatus(TicketStatus.EXPIRED);
            ticketRepository.save(ticket);
        }
        reservationRepository.save(reservation);
        releaseReservationStock(reservation);
    }

    private void releaseReservationStock(Reservation reservation) {
        Map<Long, Integer> countsByType = reservation.getTickets().stream()
                .filter(t -> t.getTicketTypeId() != null)
                .collect(Collectors.groupingBy(Ticket::getTicketTypeId, Collectors.summingInt(t -> 1)));

        if (countsByType.isEmpty()) {
            return;
        }

        List<InternalReleaseRequest.ReleaseItemRequest> releaseItems = countsByType.entrySet().stream()
                .map(e -> new InternalReleaseRequest.ReleaseItemRequest(e.getKey(), e.getValue()))
                .collect(Collectors.toList());

        eventServiceClient.releaseTicketTypes(new InternalReleaseRequest(reservation.getEventId(), releaseItems));
    }

    private void compensateReserve(InternalReserveResponse reserveResponse) {
        try {
            List<InternalReleaseRequest.ReleaseItemRequest> items = reserveResponse.getItems().stream()
                    .map(i -> new InternalReleaseRequest.ReleaseItemRequest(i.getTicketTypeId(), i.getQuantity()))
                    .collect(Collectors.toList());
            eventServiceClient.releaseTicketTypes(new InternalReleaseRequest(reserveResponse.getEventId(), items));
        } catch (Exception compensationEx) {
            log.error("CRITICAL: Failed to compensate reservation stock for event {}: {}",
                    reserveResponse.getEventId(), compensationEx.getMessage());
        }
    }

    private ReservationDTO convertToDTO(Reservation reservation) {
        ReservationDTO dto = new ReservationDTO();
        dto.setId(reservation.getId());
        dto.setUserKeycloakId(reservation.getUserKeycloakId());
        dto.setEventId(reservation.getEventId());
        dto.setReservationDate(reservation.getReservationDate());
        dto.setStatus(reservation.getStatus());
        dto.setQuantity(reservation.getQuantity());
        dto.setTotalAmount(reservation.getTotalAmount());
        dto.setExpiryDate(reservation.getExpiryDate());
        dto.setCreatedAt(reservation.getCreatedAt());

        List<TicketDTO> ticketDTOs = reservation.getTickets().stream()
                .map(this::convertTicketToDTO)
                .collect(Collectors.toList());
        dto.setTickets(ticketDTOs);

        return dto;
    }

    private TicketDTO convertTicketToDTO(Ticket ticket) {
        TicketDTO dto = new TicketDTO();
        dto.setId(ticket.getId());
        dto.setEventId(ticket.getEventId());
        dto.setTicketTypeId(ticket.getTicketTypeId());
        dto.setTicketTypeName(ticket.getTicketTypeName());
        dto.setPricePaid(ticket.getPricePaid());
        dto.setStatus(ticket.getStatus());
        if (ticket.getTicketQR() != null) {
            dto.setTicketCode(ticket.getTicketQR().getTicketCode());
            dto.setQrCode(ticket.getTicketQR().getQrCode());
        }
        return dto;
    }
}
