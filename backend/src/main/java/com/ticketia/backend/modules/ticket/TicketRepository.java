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

public interface TicketRepository extends JpaRepository<TicketEntity, UUID> {

    String STAFF_SCOPE = """
            WHERE (:reviewer = true OR ticket.department = :ownDepartment)
                AND (:department IS NULL OR ticket.department = :department)
            """;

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

    boolean existsByProtocolAndAccessKeyHash(UUID protocol, String accessKeyHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TicketEntity> findByProtocol(UUID protocol);

    record DepartmentCounts(String department, long total, long receivedToday, long automaticallyClassified,
            long pendingReview) {
    }
}
