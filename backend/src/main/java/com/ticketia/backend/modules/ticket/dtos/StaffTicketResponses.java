package com.ticketia.backend.modules.ticket.dtos;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.ticketia.backend.modules.ticket.TicketStatus;

/**
 * Agrupa os DTOs de resposta da área de atendentes.
 */
public final class StaffTicketResponses {

    /**
     * Impede a criação de instâncias, pois a classe apenas agrupa os DTOs.
     */
    private StaffTicketResponses() {
    }

    /**
     * Resumo de um chamado exibido na fila.
     */
    public record Summary(UUID protocol, TicketStatus status, String department,
            @JsonProperty("created_at") Instant createdAt, String subject, String priority,
            @JsonProperty("triage_failed") boolean triageFailed) {
    }

    /**
     * Indicadores do painel e distribuição dos chamados por setor.
     */
    public record Overview(@JsonProperty("received_today") long receivedToday,
            @JsonProperty("automatically_classified") long automaticallyClassified,
            @JsonProperty("pending_review") long pendingReview,
            @JsonProperty("by_department") List<DepartmentTotal> byDepartment) {
    }

    /**
     * Quantidade de chamados de um setor; o setor é nulo para chamados ainda não encaminhados.
     */
    public record DepartmentTotal(String department, long total) {
    }

    /**
     * Dados completos de um chamado e as ações disponíveis para o atendente.
     */
    public record Detail(Summary ticket, @JsonProperty("original_message") String originalMessage,
            Classification classification, List<RoutingChange> history,
            @JsonProperty("can_reprocess") boolean canReprocess, @JsonProperty("can_reply") boolean canReply, Reply reply,
            Closure closure) {
    }

    /**
     * Encerramento do chamado, com o autor e o horário.
     */
    public record Closure(@JsonProperty("closed_by") String closedBy,
            @JsonProperty("closed_at") Instant closedAt) {
    }

    /**
     * Resposta enviada ao cliente, com o autor e o horário.
     */
    public record Reply(String message, @JsonProperty("sent_by") String sentBy,
            @JsonProperty("sent_at") Instant sentAt) {
    }

    /**
     * Classificação sugerida pela IA e o motivo da revisão, quando houver.
     */
    public record Classification(String category, String priority, String subject,
            @JsonProperty("review_reason") String reviewReason) {
    }

    /**
     * Item do histórico de encaminhamentos manuais.
     */
    public record RoutingChange(@JsonProperty("changed_by") String changedBy,
            @JsonProperty("changed_at") Instant changedAt,
            @JsonProperty("previous_department") String previousDepartment,
            @JsonProperty("new_department") String newDepartment) {
    }
}
