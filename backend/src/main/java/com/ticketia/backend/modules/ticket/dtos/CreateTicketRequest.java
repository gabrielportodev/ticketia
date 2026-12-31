package com.ticketia.backend.modules.ticket.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corpo da requisição de abertura de chamado, com a mensagem obrigatória do cliente de até 4.000 caracteres.
 */
public record CreateTicketRequest(@NotBlank @Size(max = 4000) String message) {
}
