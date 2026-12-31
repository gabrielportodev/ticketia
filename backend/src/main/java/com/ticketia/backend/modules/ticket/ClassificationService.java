package com.ticketia.backend.modules.ticket;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/**
 * Aplica o resultado da triagem por IA aos chamados.
 */
@Service
@RequiredArgsConstructor
public class ClassificationService {

    private final TicketRepository tickets;
    private final ClassificationRepository classifications;
    private final ClassificationValidator validator;

    /**
     * Grava a classificação e encaminha o chamado ao setor sugerido pela IA.
     * Respostas inválidas ou com pedido de revisão deixam o chamado sem setor, em revisão.
     * Não faz nada se o chamado já saiu da triagem, preservando decisões anteriores.
     */
    @Transactional
    public void apply(UUID protocol, String response, String modelId, String promptVersion) {
        var ticket = tickets.findByProtocol(protocol).orElseThrow();
        if (ticket.getStatus() != TicketStatus.PENDING_TRIAGE) {
            return;
        }

        var result = validator.validate(response).orElse(null);
        String reviewReason = null;
        if (result == null) {
            reviewReason = "INVALID_RESPONSE";
        } else if (result.get("requires_review").asBoolean()) {
            reviewReason = "MODEL_REQUESTED_REVIEW";
        }

        classifications.save(new TicketClassification(ticket, modelId, promptVersion, result, reviewReason));
        if (reviewReason == null) {
            ticket.setDepartment(result.get("category").asString());
            ticket.setStatus(TicketStatus.ROUTED);
        } else {
            ticket.setDepartment(null);
            ticket.setStatus(TicketStatus.NEEDS_REVIEW);
        }
    }
}
