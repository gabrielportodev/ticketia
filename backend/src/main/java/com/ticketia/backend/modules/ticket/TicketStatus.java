package com.ticketia.backend.modules.ticket;

import com.fasterxml.jackson.annotation.JsonValue;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Situações de um chamado: aguardando triagem, em revisão ou encaminhado.
 * O valor em português é o que aparece no JSON da API.
 */
@RequiredArgsConstructor
public enum TicketStatus {
    PENDING_TRIAGE("PENDENTE_TRIAGEM"),
    NEEDS_REVIEW("EM_REVISAO"),
    ROUTED("ENCAMINHADO");

    @Getter
    @JsonValue
    private final String responseValue;
}
