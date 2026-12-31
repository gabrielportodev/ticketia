package com.ticketia.backend.modules.ticket;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Summary;

/**
 * Acessa os chamados e as consultas usadas na fila e no painel dos atendentes.
 */
public interface TicketRepository extends JpaRepository<TicketEntity, UUID> {

    /**
     * Filtro JPQL comum que limita os chamados ao setor do atendente, exceto para revisores.
     */
    String STAFF_SCOPE = """
            WHERE (:reviewer = true OR ticket.department = :ownDepartment)
                AND (:department IS NULL OR ticket.department = :department)
            """;

    /**
     * Busca os resumos da fila, do chamado mais recente ao mais antigo, com filtros opcionais.
     * Considera como falha de triagem o chamado ainda pendente cujo evento esgotou as tentativas.
     */
    @Query("""
            SELECT new com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses$Summary(
                ticket.protocol, ticket.status, ticket.department, ticket.createdAt,
                classification.subject, classification.priority,
                CASE WHEN failedEvent.eventId IS NOT NULL THEN true ELSE false END)
            FROM TicketEntity ticket
            LEFT JOIN TicketClassification classification ON classification.protocol = ticket.protocol
            LEFT JOIN TicketOutboxEvent failedEvent ON failedEvent.protocol = ticket.protocol
                AND failedEvent.failedAt IS NOT NULL AND ticket.status = PENDING_TRIAGE
            """ + STAFF_SCOPE + """
                AND (:status IS NULL OR ticket.status = :status)
                AND (:triageFailed IS NULL
                    OR (:triageFailed = true AND failedEvent.eventId IS NOT NULL)
                    OR (:triageFailed = false AND failedEvent.eventId IS NULL))
            ORDER BY ticket.createdAt DESC, ticket.protocol DESC
            """)
    Page<Summary> findStaffQueue(@Param("reviewer") boolean reviewer,
            @Param("ownDepartment") String ownDepartment, @Param("department") String department,
            @Param("status") TicketStatus status, @Param("triageFailed") Boolean triageFailed, Pageable pageable);

    /**
     * Conta os chamados por setor: total, recebidos no dia, classificados pela IA e pendentes de revisão.
     */
    @Query("""
            SELECT new com.ticketia.backend.modules.ticket.TicketRepository$DepartmentCounts(
                ticket.department, COUNT(ticket),
                COUNT(CASE WHEN ticket.createdAt >= :dayStart AND ticket.createdAt < :dayEnd THEN 1 END),
                COUNT(CASE WHEN classification.category IS NOT NULL AND classification.reviewReason IS NULL THEN 1 END),
                COUNT(CASE WHEN ticket.status = NEEDS_REVIEW THEN 1 END))
            FROM TicketEntity ticket
            LEFT JOIN TicketClassification classification ON classification.protocol = ticket.protocol
            """ + STAFF_SCOPE + """
            GROUP BY ticket.department
            ORDER BY COUNT(ticket) DESC, ticket.department
            """)
    List<DepartmentCounts> countStaffTicketsByDepartment(@Param("reviewer") boolean reviewer,
            @Param("ownDepartment") String ownDepartment, @Param("department") String department,
            @Param("dayStart") Instant dayStart, @Param("dayEnd") Instant dayEnd);

    /**
     * Busca, sem bloquear o registro, o chamado do protocolo que corresponde ao hash da chave de consulta.
     */
    Optional<TicketEntity> findByProtocolAndAccessKeyHash(UUID protocol, String accessKeyHash);

    /**
     * Busca um chamado bloqueando o registro até o fim da transação; para somente leitura, use findById.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TicketEntity> findByProtocol(UUID protocol);

    /**
     * Totais de um setor retornados pela consulta de indicadores.
     */
    record DepartmentCounts(String department, long total, long receivedToday, long automaticallyClassified,
            long pendingReview) {
    }
}
