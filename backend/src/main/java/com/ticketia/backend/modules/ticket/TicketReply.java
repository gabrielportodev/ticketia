package com.ticketia.backend.modules.ticket;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Resposta enviada por um atendente; cada chamado tem no máximo uma.
 */
@Entity
@Table(name = "ticket_replies")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
class TicketReply {

    @Id
    private UUID protocol;

    private String message;
    private String sentBy;
    private Instant sentAt;
}
