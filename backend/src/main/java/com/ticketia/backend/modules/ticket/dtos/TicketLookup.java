package com.ticketia.backend.modules.ticket.dtos;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Agrupa os DTOs da consulta pública de chamados.
 */
public final class TicketLookup {

    /**
     * Impede a criação de instâncias, pois a classe apenas agrupa os DTOs.
     */
    private TicketLookup() {
    }

    /**
     * Corpo da consulta, com o protocolo e a chave de 43 caracteres recebida na abertura.
     */
    public record Request(@NotNull UUID protocol,
            @JsonProperty("access_key") @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String accessKey) {
    }

    /**
     * Resultado da consulta; a resposta é nula se o chamado não foi respondido, mesmo que esteja encerrado.
     */
    public record Result(boolean closed, Reply reply) {
    }

    /**
     * Resposta visível ao cliente, sem identificar o atendente.
     */
    public record Reply(String message, @JsonProperty("sent_at") Instant sentAt) {
    }
}
