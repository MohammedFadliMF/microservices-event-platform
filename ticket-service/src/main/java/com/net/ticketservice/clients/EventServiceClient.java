package com.net.ticketservice.clients;

import com.net.ticketservice.dto.EventDTO;
import com.net.ticketservice.dto.InternalReleaseRequest;
import com.net.ticketservice.dto.InternalReserveRequest;
import com.net.ticketservice.dto.InternalReserveResponse;
import com.net.ticketservice.exceptions.ServiceUnavailableException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "EVENT-SERVICE")
public interface EventServiceClient {

    @GetMapping("/api/events/{id}")
    @CircuitBreaker(name = "EventService", fallbackMethod = "getEventFallback")
    EventDTO getEventById(@PathVariable("id") Long id);

    default EventDTO getEventFallback(Long id, Throwable throwable) {
        if (throwable instanceof FeignException feignEx) {
            throw feignEx;
        }
        throw new ServiceUnavailableException("Event service is currently unavailable", throwable);
    }

    @PostMapping("/api/internal/ticket-types/reserve")
    @CircuitBreaker(name = "EventService", fallbackMethod = "reserveFallback")
    InternalReserveResponse reserveTicketTypes(@RequestBody InternalReserveRequest request);

    default InternalReserveResponse reserveFallback(InternalReserveRequest request, Throwable throwable) {
        if (throwable instanceof FeignException feignEx) {
            throw feignEx;
        }
        throw new ServiceUnavailableException("Event service unavailable — cannot reserve tickets", throwable);
    }

    @PostMapping("/api/internal/ticket-types/release")
    @CircuitBreaker(name = "EventService", fallbackMethod = "releaseFallback")
    void releaseTicketTypes(@RequestBody InternalReleaseRequest request);

    default void releaseFallback(InternalReleaseRequest request, Throwable throwable) {
        if (throwable instanceof FeignException feignEx) {
            throw feignEx;
        }
        throw new ServiceUnavailableException("Event service unavailable — cannot release tickets", throwable);
    }
}
