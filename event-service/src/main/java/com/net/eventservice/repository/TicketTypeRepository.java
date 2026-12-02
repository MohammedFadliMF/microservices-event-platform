package com.net.eventservice.repository;

import com.net.eventservice.entities.TicketType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TicketTypeRepository extends JpaRepository<TicketType, Long> {

    List<TicketType> findByEventIdOrderByPriceAscIdAsc(Long eventId);

    Optional<TicketType> findByIdAndEventId(Long id, Long eventId);

    boolean existsByEventIdAndNameIgnoreCase(Long eventId, String name);

    @Query("SELECT COALESCE(SUM(t.quota), 0) FROM TicketType t WHERE t.event.id = :eventId AND t.active = true")
    int sumActiveQuotaByEventId(@Param("eventId") Long eventId);

    @Query("SELECT COALESCE(SUM(t.quota - t.sold), 0) FROM TicketType t WHERE t.event.id = :eventId AND t.active = true")
    int sumActiveAvailableByEventId(@Param("eventId") Long eventId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE TicketType t SET t.sold = t.sold + :qty, t.updatedAt = :now
        WHERE t.id = :id
          AND t.active = true
          AND t.event.id IN (SELECT e.id FROM Event e WHERE e.status = com.net.eventservice.enums.EventStatus.ACTIVE)
          AND t.sold + :qty <= t.quota
          AND :now BETWEEN t.saleStart AND t.saleEnd
    """)
    int reserve(@Param("id") Long id, @Param("qty") int qty, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE TicketType t SET t.sold = t.sold - :qty, t.updatedAt = :now
        WHERE t.id = :id
          AND t.sold >= :qty
    """)
    int release(@Param("id") Long id, @Param("qty") int qty, @Param("now") LocalDateTime now);
}
