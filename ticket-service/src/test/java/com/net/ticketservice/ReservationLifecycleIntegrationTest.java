package com.net.ticketservice;

import com.net.ticketservice.clients.EventServiceClient;
import com.net.ticketservice.dto.*;
import com.net.ticketservice.enums.QRScanStatus;
import com.net.ticketservice.enums.ReservationStatus;
import com.net.ticketservice.enums.TicketStatus;
import com.net.ticketservice.exceptions.ConflictException;
import com.net.ticketservice.exceptions.ForbiddenException;
import com.net.ticketservice.repository.ReservationRepository;
import com.net.ticketservice.services.QRCodeService;
import com.net.ticketservice.services.ReservationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@Testcontainers
class ReservationLifecycleIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("eureka.client.enabled", () -> "false");
        registry.add("spring.cloud.config.enabled", () -> "false");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://localhost:8080/realms/test/protocol/openid-connect/certs");
    }

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private QRCodeService qrCodeService;

    @Autowired
    private ReservationRepository reservationRepository;

    @MockitoBean
    private EventServiceClient eventServiceClient;

    @BeforeEach
    void setUp() {
        reservationRepository.deleteAll();
    }

    @Test
    void cancelThenExpireSameReservation_ReleasesStockOnce() {
        when(eventServiceClient.reserveTicketTypes(any())).thenReturn(
                InternalReserveResponse.builder()
                        .eventId(1L)
                        .items(List.of(InternalReserveResponse.ReservedItemResult.builder()
                                .ticketTypeId(10L)
                                .name("Standard")
                                .quantity(2)
                                .unitPrice(new BigDecimal("50.00"))
                                .build()))
                        .build()
        );

        ReservationDTO res = reservationService.createReservation(
                new CreateReservationRequest(1L, List.of(
                        new CreateReservationRequest.ReservationItemRequest(10L, 2))),
                "user-1"
        );

        reservationService.cancelReservation(res.getId(), "user-1", false);
        verify(eventServiceClient, times(1)).releaseTicketTypes(any());

        assertThatThrownBy(() -> reservationService.cancelReservation(res.getId(), "user-1", false))
                .isInstanceOf(ConflictException.class);

        reservationService.processExpiredReservations();
        verify(eventServiceClient, times(1)).releaseTicketTypes(any());
    }

    @Test
    void freeTicket_ConfirmedDirectlyWithoutPayment() {
        when(eventServiceClient.reserveTicketTypes(any())).thenReturn(
                InternalReserveResponse.builder()
                        .eventId(1L)
                        .items(List.of(InternalReserveResponse.ReservedItemResult.builder()
                                .ticketTypeId(20L)
                                .name("Gratuit")
                                .quantity(1)
                                .unitPrice(BigDecimal.ZERO)
                                .build()))
                        .build()
        );

        ReservationDTO res = reservationService.createReservation(
                new CreateReservationRequest(1L, List.of(
                        new CreateReservationRequest.ReservationItemRequest(20L, 1))),
                "user-1"
        );

        assertThat(res.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(res.getTotalAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(res.getTickets()).hasSize(1);
        assertThat(res.getTickets().get(0).getStatus()).isEqualTo(TicketStatus.SOLD);
        assertThat(res.getTickets().get(0).getTicketCode()).isNotBlank();
    }

    @Test
    void otherUserCannotReadOrCancelReservation() {
        when(eventServiceClient.reserveTicketTypes(any())).thenReturn(
                InternalReserveResponse.builder()
                        .eventId(1L)
                        .items(List.of(InternalReserveResponse.ReservedItemResult.builder()
                                .ticketTypeId(10L)
                                .name("Standard")
                                .quantity(1)
                                .unitPrice(new BigDecimal("50.00"))
                                .build()))
                        .build()
        );

        ReservationDTO res = reservationService.createReservation(
                new CreateReservationRequest(1L, List.of(
                        new CreateReservationRequest.ReservationItemRequest(10L, 1))),
                "user-1"
        );

        assertThatThrownBy(() -> reservationService.getReservationById(res.getId(), "user-2", false))
                .isInstanceOf(ForbiddenException.class);

        assertThatThrownBy(() -> reservationService.cancelReservation(res.getId(), "user-2", false))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void scanTicket_WrongOrganizerForbidden_SecondScanAlreadyUsed() {
        when(eventServiceClient.reserveTicketTypes(any())).thenReturn(
                InternalReserveResponse.builder()
                        .eventId(1L)
                        .items(List.of(InternalReserveResponse.ReservedItemResult.builder()
                                .ticketTypeId(20L)
                                .name("Gratuit")
                                .quantity(1)
                                .unitPrice(BigDecimal.ZERO)
                                .build()))
                        .build()
        );

        ReservationDTO res = reservationService.createReservation(
                new CreateReservationRequest(1L, List.of(
                        new CreateReservationRequest.ReservationItemRequest(20L, 1))),
                "user-1"
        );

        String ticketCode = res.getTickets().get(0).getTicketCode();

        EventDTO event = new EventDTO();
        event.setId(1L);
        event.setOrganizerKeycloakId("org-owner");
        when(eventServiceClient.getEventById(1L)).thenReturn(event);

        assertThatThrownBy(() -> qrCodeService.scanQRCode(ticketCode, "other-org", false))
                .isInstanceOf(ForbiddenException.class);

        QRScanResponse firstScan = qrCodeService.scanQRCode(ticketCode, "org-owner", false);
        assertThat(firstScan.getStatus()).isEqualTo(QRScanStatus.VALID);

        QRScanResponse secondScan = qrCodeService.scanQRCode(ticketCode, "org-owner", false);
        assertThat(secondScan.getStatus()).isEqualTo(QRScanStatus.ALREADY_USED);
    }
}
