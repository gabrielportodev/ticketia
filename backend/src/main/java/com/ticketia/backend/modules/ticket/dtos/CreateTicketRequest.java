package com.ticketia.backend.modules.ticket.dtos;

import jakarta.validation.constraints.NotBlank;

/**
 * Corpo da requisição de abertura de chamado, com a mensagem obrigatória do cliente.
 */
public record CreateTicketRequest(@NotBlank String message) {
}
