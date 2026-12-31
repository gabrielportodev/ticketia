package com.ticketia.backend.modules.messaging;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

/**
 * Acessa os eventos de chamados gravados na tabela de outbox.
 */
public interface TicketOutboxRepository extends JpaRepository<TicketOutboxEvent, UUID> {

    /**
     * Busca e bloqueia o próximo evento pronto para publicação.
     * O SKIP LOCKED permite vários publicadores em paralelo sem que peguem o mesmo evento.
     */
    @Query(value = """
            SELECT * FROM ticket_outbox WHERE published_at IS NULL AND available_at <= CURRENT_TIMESTAMP
            ORDER BY available_at, occurred_at, event_id LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<TicketOutboxEvent> lockNextPending();

    /**
     * Busca um evento pelo identificador, bloqueando o registro até o fim da transação.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TicketOutboxEvent> findByEventId(UUID eventId);

    /**
     * Busca o evento de um chamado pelo protocolo, sem bloquear o registro.
     */
    Optional<TicketOutboxEvent> findByProtocol(UUID protocol);

    /**
     * Busca o evento de um chamado pelo protocolo, bloqueando o registro até o fim da transação.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT event FROM TicketOutboxEvent event WHERE event.protocol = :protocol")
    Optional<TicketOutboxEvent> lockByProtocol(UUID protocol);
}
