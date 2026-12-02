package com.net.eventservice.entities;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "ticket_types",
    uniqueConstraints = @UniqueConstraint(name = "uk_ticket_types_event_name", columnNames = {"event_id", "name"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TicketType {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Column(nullable = false)
    private Integer quota;

    @Column(nullable = false)
    @Builder.Default
    private Integer sold = 0;

    @Column(nullable = false)
    private LocalDateTime saleStart;

    @Column(nullable = false)
    private LocalDateTime saleEnd;

    @Column(nullable = false)
    @Builder.Default
    private Integer minPerOrder = 1;

    @Column(nullable = false)
    @Builder.Default
    private Integer maxPerOrder = 10;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @Version
    private Long version;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
        if (sold == null) sold = 0;
        if (minPerOrder == null) minPerOrder = 1;
        if (maxPerOrder == null) maxPerOrder = 10;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
