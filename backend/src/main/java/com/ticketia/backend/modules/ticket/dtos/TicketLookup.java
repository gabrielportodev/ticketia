package com.ticketia.backend.modules.ticket.dtos;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public final class TicketLookup {

    private TicketLookup() {
    }

    public record Request(@NotNull UUID protocol,
            @JsonProperty("access_key") @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String accessKey) {
    }

    public record Result(Reply reply) {
    }

    public record Reply(String message, @JsonProperty("sent_at") Instant sentAt) {
    }
}
