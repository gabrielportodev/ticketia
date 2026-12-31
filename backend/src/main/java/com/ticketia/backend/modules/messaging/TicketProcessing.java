package com.ticketia.backend.modules.messaging;

import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ticketia.backend.modules.ticket.ClassificationService;
import com.ticketia.backend.modules.ticket.TicketRepository;
import com.ticketia.backend.modules.ticket.TicketStatus;

/**
 * Grava, em transações curtas, o resultado de cada tentativa de triagem.
 */
@Service
@Profile("worker")
class TicketProcessing {

    private static final int MAX_ATTEMPTS = 4;

    private final TicketOutboxRepository outbox;
    private final TicketRepository tickets;
    private final ClassificationService classifications;
    private final String modelId;
    private final long initialDelayMillis;

    /**
     * Recebe as dependências, o modelo configurado e o atraso inicial entre as tentativas.
     */
    TicketProcessing(TicketOutboxRepository outbox, TicketRepository tickets, ClassificationService classifications,
            @Value("${ticketia.ai.model}") String modelId,
            @Value("${ticketia.retry.initial-delay-ms:1000}") long initialDelayMillis) {
        this.outbox = outbox;
        this.tickets = tickets;
        this.classifications = classifications;
        this.modelId = modelId;
        this.initialDelayMillis = initialDelayMillis;
    }

    /**
     * Aplica a classificação ao chamado e conclui o evento, desde que a versão da entrega ainda seja a atual.
     */
    @Transactional
    public void complete(UUID eventId, long version, String result) {
        var event = outbox.findByEventId(eventId).orElseThrow();
        if (event.accepts(version)) {
            classifications.apply(event.getProtocol(), result, modelId, "v1");
            event.markProcessed();
        }
    }

    /**
     * Agenda uma nova tentativa, dobrando o atraso a cada falha, ou encerra o evento após a quarta.
     * Se o chamado já saiu da triagem, por exemplo por decisão manual, apenas conclui o evento.
     */
    @Transactional
    public void fail(UUID eventId, long version) {
        var event = outbox.findByEventId(eventId).orElseThrow();
        if (!event.accepts(version)) {
            return;
        }

        var ticket = tickets.findByProtocol(event.getProtocol()).orElseThrow();
        if (ticket.getStatus() != TicketStatus.PENDING_TRIAGE) {
            event.markProcessed();
            return;
        }

        boolean exhausted = event.getFailureCount() + 1 >= MAX_ATTEMPTS;
        long delayMillis = exhausted ? 0 : initialDelayMillis * (1L << event.getFailureCount());
        event.scheduleAfterFailure(Instant.now(), delayMillis, exhausted);
    }
}
