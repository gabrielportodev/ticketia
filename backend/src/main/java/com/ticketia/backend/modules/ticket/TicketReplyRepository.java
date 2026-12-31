package com.ticketia.backend.modules.ticket;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Acessa as respostas enviadas, identificadas pelo protocolo do chamado.
 */
interface TicketReplyRepository extends JpaRepository<TicketReply, UUID> {
}
