package com.net.eventservice;

import com.net.eventservice.dto.*;
import com.net.eventservice.entities.Event;
import com.net.eventservice.enums.EventStatus;
import com.net.eventservice.exceptions.BadRequestException;
import com.net.eventservice.exceptions.ConflictException;
import com.net.eventservice.repository.EventRepository;
import com.net.eventservice.repository.TicketTypeRepository;
import com.net.eventservice.service.TicketTypeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Testcontainers
class TicketTypeIntegrationTest {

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
    private TicketTypeService ticketTypeService;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private TicketTypeRepository ticketTypeRepository;

    private Event testEvent;

    @BeforeEach
    void setUp() {
        ticketTypeRepository.deleteAll();
        eventRepository.deleteAll();

        testEvent = eventRepository.save(Event.builder()
                .title("Test Event")
                .description("Concurrency & Business Rules")
                .eventDate(LocalDateTime.now().plusMonths(2))
                .location("Casablanca")
                .capacity(100)
                .availableTickets(100)
                .organizerKeycloakId("org-1")
                .organizerName("organizer1")
                .price(50.0)
                .status(EventStatus.ACTIVE)
                .build());
    }

    @Test
    void concurrencyTest_50ThreadsReserveQuota10_Exactly10Succeed() throws InterruptedException {
        TicketTypeDTO vip = ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "VIP", "VIP access", new BigDecimal("150.00"),
                        10, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusDays(10), 1, 5
                ),
                "org-1", false
        );

        int threads = 50;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    ticketTypeService.reserveItems(new InternalReserveRequest(
                            testEvent.getId(),
                            List.of(new InternalReserveRequest.ReserveItemRequest(vip.getId(), 1))
                    ));
                    successes.incrementAndGet();
                } catch (ConflictException e) {
                    conflicts.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        start.countDown();
        done.await(30, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(successes.get()).isEqualTo(10);
        assertThat(conflicts.get()).isEqualTo(40);
        assertThat(ticketTypeRepository.findById(vip.getId()).orElseThrow().getSold()).isEqualTo(10);
    }

    @Test
    void reserveOutsideSaleWindow_ThrowsConflict() {
        TicketTypeDTO closed = ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "Early Bird", "Expired", new BigDecimal("30.00"),
                        20, LocalDateTime.now().minusDays(10), LocalDateTime.now().minusDays(1), 1, 5
                ),
                "org-1", false
        );

        assertThatThrownBy(() -> ticketTypeService.reserveItems(new InternalReserveRequest(
                testEvent.getId(),
                List.of(new InternalReserveRequest.ReserveItemRequest(closed.getId(), 1))
        ))).isInstanceOf(ConflictException.class);
    }

    @Test
    void reserveOutsideMinMaxOrder_ThrowsBadRequest() {
        TicketTypeDTO type = ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "Standard", "Std", new BigDecimal("50.00"),
                        50, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusDays(10), 2, 4
                ),
                "org-1", false
        );

        assertThatThrownBy(() -> ticketTypeService.reserveItems(new InternalReserveRequest(
                testEvent.getId(),
                List.of(new InternalReserveRequest.ReserveItemRequest(type.getId(), 1))
        ))).isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> ticketTypeService.reserveItems(new InternalReserveRequest(
                testEvent.getId(),
                List.of(new InternalReserveRequest.ReserveItemRequest(type.getId(), 5))
        ))).isInstanceOf(BadRequestException.class);
    }

    @Test
    void quotaExceedingCapacity_ThrowsBadRequest() {
        ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "Standard", "Std", new BigDecimal("50.00"),
                        60, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusDays(10), 1, 10
                ),
                "org-1", false
        );

        assertThatThrownBy(() -> ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "VIP", "VIP", new BigDecimal("100.00"),
                        50, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusDays(10), 1, 10
                ),
                "org-1", false
        )).isInstanceOf(BadRequestException.class);
    }

    @Test
    void lowerQuotaBelowSold_ThrowsConflict() {
        TicketTypeDTO type = ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "Standard", "Std", new BigDecimal("50.00"),
                        20, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusDays(10), 1, 10
                ),
                "org-1", false
        );

        ticketTypeService.reserveItems(new InternalReserveRequest(
                testEvent.getId(),
                List.of(new InternalReserveRequest.ReserveItemRequest(type.getId(), 5))
        ));

        UpdateTicketTypeRequest update = new UpdateTicketTypeRequest();
        update.setQuota(3);

        assertThatThrownBy(() -> ticketTypeService.updateTicketType(
                testEvent.getId(), type.getId(), update, "org-1", false
        )).isInstanceOf(ConflictException.class);
    }

    @Test
    void multiLineOrderSecondSoldOut_AllOrNothingRollback() {
        TicketTypeDTO std = ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "Standard", "Std", new BigDecimal("50.00"),
                        20, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusDays(10), 1, 10
                ),
                "org-1", false
        );
        TicketTypeDTO vip = ticketTypeService.createTicketType(
                testEvent.getId(),
                new CreateTicketTypeRequest(
                        "VIP", "VIP", new BigDecimal("150.00"),
                        1, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusDays(10), 1, 10
                ),
                "org-1", false
        );

        assertThatThrownBy(() -> ticketTypeService.reserveItems(new InternalReserveRequest(
                testEvent.getId(),
                List.of(
                        new InternalReserveRequest.ReserveItemRequest(std.getId(), 3),
                        new InternalReserveRequest.ReserveItemRequest(vip.getId(), 2)
                )
        ))).isInstanceOf(ConflictException.class);

        assertThat(ticketTypeRepository.findById(std.getId()).orElseThrow().getSold()).isZero();
        assertThat(ticketTypeRepository.findById(vip.getId()).orElseThrow().getSold()).isZero();
    }
}
