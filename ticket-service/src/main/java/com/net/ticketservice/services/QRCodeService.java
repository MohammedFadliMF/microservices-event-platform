package com.net.ticketservice.services;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.net.ticketservice.clients.EventServiceClient;
import com.net.ticketservice.dto.EventDTO;
import com.net.ticketservice.dto.QRScanResponse;
import com.net.ticketservice.entities.Ticket;
import com.net.ticketservice.entities.TicketQR;
import com.net.ticketservice.enums.QRScanStatus;
import com.net.ticketservice.enums.TicketStatus;
import com.net.ticketservice.exceptions.ConflictException;
import com.net.ticketservice.exceptions.ForbiddenException;
import com.net.ticketservice.repository.TicketQRRepository;
import com.net.ticketservice.repository.TicketRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class QRCodeService {

    private final TicketQRRepository ticketQRRepository;
    private final TicketRepository ticketRepository;
    private final EventServiceClient eventServiceClient;

    public TicketQR generateQRCodeForTicket(Ticket ticket) {
        try {
            String ticketCode = generateTicketCode(ticket);
            String qrCodeImage = generateQRCodeImage(ticketCode);

            TicketQR ticketQR = new TicketQR();
            ticketQR.setTicket(ticket);
            ticketQR.setTicketCode(ticketCode);
            ticketQR.setQrCode(qrCodeImage);
            ticketQR.setGeneratedAt(LocalDateTime.now());

            return ticketQRRepository.save(ticketQR);
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate QR code", e);
        }
    }

    private String generateTicketCode(Ticket ticket) {
        return String.format("TKT-%d-%d-%s",
                ticket.getEventId(),
                ticket.getId(),
                UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
    }

    private String generateQRCodeImage(String content) throws Exception {
        QRCodeWriter qrCodeWriter = new QRCodeWriter();
        BitMatrix bitMatrix = qrCodeWriter.encode(content, BarcodeFormat.QR_CODE, 300, 300);

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(bitMatrix, "PNG", outputStream);
        return Base64.getEncoder().encodeToString(outputStream.toByteArray());
    }

    public QRScanResponse validateQRCode(String code) {
        Optional<TicketQR> opt = findByCodeOrLegacyQr(code);
        if (opt.isEmpty()) {
            return QRScanResponse.builder()
                    .status(QRScanStatus.INVALID)
                    .message("Ticket code not found")
                    .build();
        }

        TicketQR ticketQR = opt.get();
        Ticket ticket = ticketQR.getTicket();

        if (ticketQR.isScanned() || ticket.getStatus() == TicketStatus.USED) {
            return QRScanResponse.builder()
                    .status(QRScanStatus.ALREADY_USED)
                    .ticketId(ticket.getId())
                    .eventId(ticket.getEventId())
                    .ticketTypeName(ticket.getTicketTypeName())
                    .scannedAt(ticketQR.getScannedAt())
                    .message("Ticket has already been scanned")
                    .build();
        }

        if (ticket.getStatus() != TicketStatus.SOLD) {
            return QRScanResponse.builder()
                    .status(QRScanStatus.INVALID)
                    .ticketId(ticket.getId())
                    .eventId(ticket.getEventId())
                    .ticketTypeName(ticket.getTicketTypeName())
                    .message("Ticket is not in SOLD status (current: " + ticket.getStatus() + ")")
                    .build();
        }

        return QRScanResponse.builder()
                .status(QRScanStatus.VALID)
                .ticketId(ticket.getId())
                .eventId(ticket.getEventId())
                .ticketTypeName(ticket.getTicketTypeName())
                .message("Ticket is valid")
                .build();
    }

    @Transactional
    public QRScanResponse scanQRCode(String code, String organizerKeycloakId, boolean isAdmin) {
        Optional<TicketQR> opt = findByCodeOrLegacyQr(code);
        if (opt.isEmpty()) {
            return QRScanResponse.builder()
                    .status(QRScanStatus.INVALID)
                    .message("Ticket code not found")
                    .build();
        }

        TicketQR ticketQR = opt.get();
        Ticket ticket = ticketQR.getTicket();

        if (!isAdmin) {
            EventDTO event = eventServiceClient.getEventById(ticket.getEventId());
            if (event == null || !organizerKeycloakId.equals(event.getOrganizerKeycloakId())) {
                throw new ForbiddenException("You can only scan tickets for your own events");
            }
        }

        if (ticketQR.isScanned() || ticket.getStatus() == TicketStatus.USED) {
            return QRScanResponse.builder()
                    .status(QRScanStatus.ALREADY_USED)
                    .ticketId(ticket.getId())
                    .eventId(ticket.getEventId())
                    .ticketTypeName(ticket.getTicketTypeName())
                    .scannedAt(ticketQR.getScannedAt())
                    .message("Ticket has already been scanned")
                    .build();
        }

        if (ticket.getStatus() != TicketStatus.SOLD) {
            throw new ConflictException("Ticket cannot be scanned in status: " + ticket.getStatus());
        }

        LocalDateTime now = LocalDateTime.now();
        ticket.setStatus(TicketStatus.USED);
        ticketRepository.save(ticket);

        ticketQR.setScanned(true);
        ticketQR.setScannedAt(now);
        ticketQRRepository.save(ticketQR);

        return QRScanResponse.builder()
                .status(QRScanStatus.VALID)
                .ticketId(ticket.getId())
                .eventId(ticket.getEventId())
                .ticketTypeName(ticket.getTicketTypeName())
                .scannedAt(now)
                .message("Ticket validated and marked as USED")
                .build();
    }

    private Optional<TicketQR> findByCodeOrLegacyQr(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return ticketQRRepository.findByTicketCode(code)
                .or(() -> ticketQRRepository.findByQrCode(code));
    }
}
