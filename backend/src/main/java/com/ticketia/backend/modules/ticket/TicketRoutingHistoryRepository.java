package com.ticketia.backend.modules.ticket;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Acessa o histórico de encaminhamentos manuais.
 */
interface TicketRoutingHistoryRepository extends JpaRepository<TicketRoutingChange, Long> {

    /**
     * Lista os encaminhamentos de um chamado, do mais recente ao mais antigo.
     */
    List<TicketRoutingChange> findAllByProtocolOrderByIdDesc(UUID protocol);
}
