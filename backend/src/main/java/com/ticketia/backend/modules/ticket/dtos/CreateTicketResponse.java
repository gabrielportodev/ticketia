package com.ticketia.backend.modules.ticket.dtos;

import java.time.Instant;
import java.util.UUID;

import com.ticketia.backend.modules.ticket.TicketStatus;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Comprovante de abertura, com o protocolo e a chave que permite consultar o chamado.
 */
public record CreateTicketResponse(
        @JsonProperty("protocol")
        UUID protocol,
        TicketStatus status,
        @JsonProperty("created_at")
        Instant createdAt,
        @JsonProperty("access_key") String accessKey
        ) {

}
