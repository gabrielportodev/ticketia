package com.ticketia.backend.modules.ticket;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Acessa as classificações da IA, identificadas pelo protocolo do chamado.
 */
public interface ClassificationRepository extends JpaRepository<TicketClassification, UUID> {
}
