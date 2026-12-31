package com.ticketia.backend.modules.ticket;

import com.fasterxml.jackson.annotation.JsonValue;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Situações de um chamado: aguardando triagem, em revisão, encaminhado ou encerrado.
 * O valor em português é o que aparece no JSON da API.
 */
@RequiredArgsConstructor
public enum TicketStatus {
    PENDING_TRIAGE("PENDENTE_TRIAGEM"),
    NEEDS_REVIEW("EM_REVISAO"),
    ROUTED("ENCAMINHADO"),
    CLOSED("ENCERRADO");

    @Getter
    @JsonValue
    private final String responseValue;
}
