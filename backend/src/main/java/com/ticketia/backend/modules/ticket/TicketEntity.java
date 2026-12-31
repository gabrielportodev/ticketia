package com.ticketia.backend.modules.ticket;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.Generated;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.Setter;

/**
 * Chamado aberto por um cliente, com a mensagem original, a situação e o setor responsável.
 */
@Entity
@Table(name = "tickets")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@RequiredArgsConstructor
public class TicketEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID protocol;

    @NonNull
    @Column(name = "original_message", nullable = false)
    private String originalMessage;

    @Setter
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketStatus status = TicketStatus.PENDING_TRIAGE;

    @Generated
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Setter
    private String department;

    @Setter(AccessLevel.PACKAGE)
    @Column(name = "access_key_hash", length = 64)
    private String accessKeyHash;

    @Column(name = "closed_by")
    private String closedBy;

    @Column(name = "closed_at")
    private Instant closedAt;

    /**
     * Encerra o chamado e registra o atendente responsável e o horário.
     */
    void close(String username, Instant now) {
        status = TicketStatus.CLOSED;
        closedBy = username;
        closedAt = now;
    }
}
