package com.ticketia.backend.modules.ticket;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface TicketReplyRepository extends JpaRepository<TicketReply, UUID> {
}
