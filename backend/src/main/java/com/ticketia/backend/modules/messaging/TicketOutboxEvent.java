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

/**
 * Evento de chamado recebido, com o estado da publicação, do processamento e das retentativas.
 */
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

    /**
     * Cria um evento disponível para publicação a partir do momento em que o chamado foi aberto.
     */
    public TicketOutboxEvent(UUID protocol, Instant occurredAt) {
        this.protocol = protocol;
        this.occurredAt = occurredAt;
        this.availableAt = occurredAt;
    }

    /**
     * Registra o momento em que o broker confirmou a mensagem.
     */
    void markPublished() {
        publishedAt = Instant.now();
    }

    /**
     * Registra o momento em que o processamento do evento foi concluído.
     */
    void markProcessed() {
        processedAt = Instant.now();
    }

    /**
     * Indica se a entrega é a versão atual de um evento que ainda não foi concluído nem falhou.
     * É o que faz o worker ignorar mensagens duplicadas ou antigas.
     */
    boolean accepts(long version) {
        return deliveryVersion == version && processedAt == null && !hasFailed();
    }

    /**
     * Contabiliza a falha e agenda uma nova publicação após o atraso informado.
     * Quando as tentativas se esgotam, marca o evento como falho para que ele siga para a DLQ.
     */
    void scheduleAfterFailure(Instant now, long delayMillis, boolean exhausted) {
        failureCount++;
        failedAt = exhausted ? now : null;
        scheduleDelivery(now.plusMillis(delayMillis));
    }

    /**
     * Indica se o evento esgotou as tentativas automáticas.
     */
    public boolean hasFailed() {
        return failedAt != null;
    }

    /**
     * Indica se o evento falhou e já foi publicado na DLQ, podendo ser reprocessado manualmente.
     */
    public boolean isReadyForReprocessing() {
        return hasFailed() && publishedAt != null;
    }

    /**
     * Zera as falhas e agenda uma nova publicação imediata do evento.
     */
    public void reprocess() {
        failureCount = 0;
        failedAt = null;
        scheduleDelivery(Instant.now());
    }

    /**
     * Volta o evento para pendente em uma nova versão, invalidando as entregas anteriores.
     */
    private void scheduleDelivery(Instant availableAt) {
        deliveryVersion++;
        publishedAt = null;
        this.availableAt = availableAt;
    }
}
