package com.ticketia.backend.modules.messaging;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "ticket_outbox")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TicketOutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID eventId;

    private UUID protocol;
    private Instant occurredAt;
    private Instant publishedAt;
    private Instant processedAt;
    private long deliveryVersion;
    private int failureCount;
    private Instant availableAt;
    private Instant failedAt;

    public TicketOutboxEvent(UUID protocol, Instant occurredAt) {
        this.protocol = protocol;
        this.occurredAt = occurredAt;
        this.availableAt = occurredAt;
    }

    void markPublished() {
        publishedAt = Instant.now();
    }

    void markProcessed() {
        processedAt = Instant.now();
    }

    boolean accepts(long version) {
        return deliveryVersion == version && processedAt == null && !hasFailed();
    }

    void scheduleAfterFailure(Instant now, long delayMillis, boolean exhausted) {
        failureCount++;
        failedAt = exhausted ? now : null;
        scheduleDelivery(now.plusMillis(delayMillis));
    }

    public boolean hasFailed() {
        return failedAt != null;
    }

    public boolean isReadyForReprocessing() {
        return hasFailed() && publishedAt != null;
    }

    public void reprocess() {
        failureCount = 0;
        failedAt = null;
        scheduleDelivery(Instant.now());
    }

    private void scheduleDelivery(Instant availableAt) {
        deliveryVersion++;
        publishedAt = null;
        this.availableAt = availableAt;
    }
}
