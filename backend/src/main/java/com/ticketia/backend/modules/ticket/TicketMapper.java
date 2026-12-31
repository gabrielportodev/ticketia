package com.ticketia.backend.modules.ticket;

import org.springframework.stereotype.Component;

import com.ticketia.backend.modules.ticket.dtos.CreateTicketRequest;
import com.ticketia.backend.modules.ticket.dtos.CreateTicketResponse;

/**
 * Converte chamados entre a entidade e os DTOs da API pública.
 */
@Component
public class TicketMapper {

    /**
     * Cria a entidade do chamado a partir da mensagem enviada pelo cliente.
     */
    public TicketEntity toEntity(CreateTicketRequest request) {
        return new TicketEntity(request.message());
    }

    /**
     * Monta a resposta de abertura, única ocasião em que a chave de consulta é exposta.
     */
    public CreateTicketResponse toResponse(TicketEntity ticket, String accessKey) {
        return new CreateTicketResponse(ticket.getProtocol(), ticket.getStatus(), ticket.getCreatedAt(), accessKey);
    }
}
