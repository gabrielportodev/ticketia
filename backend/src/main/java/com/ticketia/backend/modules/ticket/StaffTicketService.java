package com.ticketia.backend.modules.ticket;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ticketia.backend.config.security.StaffAccess;
import com.ticketia.backend.modules.department.Department;
import com.ticketia.backend.modules.messaging.TicketOutboxEvent;
import com.ticketia.backend.modules.messaging.TicketOutboxRepository;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Classification;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Closure;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.DepartmentTotal;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Detail;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Overview;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Reply;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.RoutingChange;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Summary;

import lombok.RequiredArgsConstructor;

/**
 * Reúne as regras de consulta e atendimento de chamados pelos atendentes.
 */
@Service
@RequiredArgsConstructor
class StaffTicketService {

    private static final int PAGE_SIZE = 20;
    private static final ZoneId DASHBOARD_ZONE = ZoneId.of("America/Sao_Paulo");

    private final TicketRepository tickets;
    private final ClassificationRepository classifications;
    private final TicketRoutingHistoryRepository history;
    private final TicketOutboxRepository outbox;
    private final TicketReplyRepository replies;

    /**
     * Busca uma página da fila respeitando o setor do atendente e os filtros informados.
     * A numeração começa em 1, e uma página inválida resulta em erro 400.
     */
    @Transactional(readOnly = true)
    public Page<Summary> list(StaffAccess access, Department department, TicketStatus status,
            Boolean triageFailed, int page) {
        if (page < 1 || page > Integer.MAX_VALUE / PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe uma página válida.");
        }

        return tickets.findStaffQueue(access.reviewer(), code(access.department()), code(department), status,
                triageFailed, PageRequest.of(page - 1, PAGE_SIZE));
    }

    /**
     * Soma os indicadores dos setores visíveis ao atendente.
     * O dia atual é calculado no fuso de São Paulo.
     */
    @Transactional(readOnly = true)
    public Overview overview(StaffAccess access, Department department) {
        var today = LocalDate.now(DASHBOARD_ZONE);
        var dayStart = today.atStartOfDay(DASHBOARD_ZONE).toInstant();
        var dayEnd = today.plusDays(1).atStartOfDay(DASHBOARD_ZONE).toInstant();
        var counts = tickets.countStaffTicketsByDepartment(access.reviewer(), code(access.department()),
                code(department), dayStart, dayEnd);

        long receivedToday = 0;
        long automaticallyClassified = 0;
        long pendingReview = 0;
        var distribution = new ArrayList<DepartmentTotal>(counts.size());
        for (var count : counts) {
            receivedToday += count.receivedToday();
            automaticallyClassified += count.automaticallyClassified();
            pendingReview += count.pendingReview();
            distribution.add(new DepartmentTotal(count.department(), count.total()));
        }

        return new Overview(receivedToday, automaticallyClassified, pendingReview, distribution);
    }

    /**
     * Reúne chamado, classificação, histórico, resposta e ações disponíveis para o atendente.
     * Um chamado fora do alcance do atendente resulta em 404, como se não existisse.
     */
    @Transactional(readOnly = true)
    public Detail detail(StaffAccess access, UUID protocol) {
        var ticket = tickets.findById(protocol).filter(candidate -> access.canAccess(candidate.getDepartment()))
                .orElseThrow(this::notFound);
        var classification = classifications.findById(protocol).orElse(null);
        Optional<TicketOutboxEvent> event = ticket.getStatus() == TicketStatus.PENDING_TRIAGE
                ? outbox.findByProtocol(protocol) : Optional.empty();
        boolean triageFailed = event.filter(TicketOutboxEvent::hasFailed).isPresent();
        boolean canReprocess = access.reviewer() && event.filter(TicketOutboxEvent::isReadyForReprocessing).isPresent();
        var changes = history.findAllByProtocolOrderByIdDesc(protocol).stream()
                .map(change -> new RoutingChange(change.getChangedBy(), change.getChangedAt(),
                        change.getPreviousDepartment(), change.getNewDepartment()))
                .toList();

        var reply = replies.findById(protocol)
                .map(sent -> new Reply(sent.getMessage(), sent.getSentBy(), sent.getSentAt()))
                .orElse(null);

        return new Detail(summary(ticket, classification, triageFailed), ticket.getOriginalMessage(),
                classification == null ? null : new Classification(classification.getCategory(),
                        classification.getPriority(), classification.getSubject(), classification.getReviewReason()),
                changes, canReprocess,
                ticket.getAccessKeyHash() != null && ticket.getStatus() != TicketStatus.CLOSED, reply,
                ticket.getClosedAt() == null ? null : new Closure(ticket.getClosedBy(), ticket.getClosedAt()));
    }

    /**
     * Encaminha o chamado a um setor e registra a mudança no histórico.
     * Não faz nada se o chamado já estiver nesse setor e resulta em 409 se ele estiver encerrado.
     */
    @Transactional
    public void route(StaffAccess access, UUID protocol, Department department) {
        var ticket = tickets.findByProtocol(protocol).filter(candidate -> access.canAccess(candidate.getDepartment()))
                .orElseThrow(this::notFound);
        requireOpen(ticket);
        String destination = department.name();
        if (destination.equals(ticket.getDepartment()) && ticket.getStatus() == TicketStatus.ROUTED) {
            return;
        }

        history.save(new TicketRoutingChange(protocol, access.username(), ticket.getDepartment(), destination));
        ticket.setDepartment(destination);
        ticket.setStatus(TicketStatus.ROUTED);
    }

    /**
     * Grava a única resposta permitida por chamado e o encerra, recusando com 409 se ele já estiver encerrado.
     * O bloqueio do chamado impede que a resposta concorra com um encaminhamento ou outra resposta.
     */
    @Transactional
    public void reply(StaffAccess access, UUID protocol, String message) {
        var ticket = tickets.findByProtocol(protocol).filter(candidate -> access.canAccess(candidate.getDepartment()))
                .orElseThrow(this::notFound);
        if (ticket.getAccessKeyHash() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este atendimento não tem uma chave de consulta.");
        }
        if (replies.existsById(protocol)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este atendimento já tem uma resposta enviada.");
        }
        requireOpen(ticket);

        var now = Instant.now();
        replies.save(new TicketReply(protocol, message.strip(), access.username(), now));
        ticket.close(access.username(), now);
    }

    /**
     * Encerra um chamado sem resposta, em qualquer situação, recusando com 409 se ele já estiver encerrado.
     * Uma triagem ainda em andamento é descartada, pois só se aplica a chamados pendentes.
     */
    @Transactional
    public void close(StaffAccess access, UUID protocol) {
        var ticket = tickets.findByProtocol(protocol).filter(candidate -> access.canAccess(candidate.getDepartment()))
                .orElseThrow(this::notFound);
        requireOpen(ticket);
        ticket.close(access.username(), Instant.now());
    }

    /**
     * Reagenda a triagem de um chamado que esgotou as tentativas; apenas revisores podem usar.
     * Resulta em 409 se o chamado já saiu da triagem ou se a falha ainda não chegou à DLQ.
     */
    @Transactional
    public void reprocess(StaffAccess access, UUID protocol) {
        if (!access.reviewer()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Apenas a equipe de revisão pode reprocessar chamados.");
        }

        var event = outbox.lockByProtocol(protocol);
        var ticket = tickets.findByProtocol(protocol).orElseThrow(this::notFound);
        var pendingEvent = event
                .filter(candidate -> ticket.getStatus() == TicketStatus.PENDING_TRIAGE
                        && candidate.isReadyForReprocessing())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "O atendimento não está disponível para reprocessamento."));
        pendingEvent.reprocess();
    }

    /**
     * Monta o resumo do chamado, deixando assunto e prioridade nulos quando não há classificação.
     */
    private Summary summary(TicketEntity ticket, TicketClassification classification, boolean triageFailed) {
        return new Summary(ticket.getProtocol(), ticket.getStatus(), ticket.getDepartment(), ticket.getCreatedAt(),
                classification == null ? null : classification.getSubject(),
                classification == null ? null : classification.getPriority(), triageFailed);
    }

    /**
     * Resulta em 409 se o chamado já estiver encerrado.
     */
    private void requireOpen(TicketEntity ticket) {
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este atendimento já foi encerrado.");
        }
    }

    /**
     * Converte o setor para o texto gravado no banco, mantendo nulo quando não informado.
     */
    private String code(Department department) {
        return department == null ? null : department.name();
    }

    /**
     * Cria o erro 404 padrão para chamados inexistentes ou inacessíveis.
     */
    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Atendimento não encontrado.");
    }
}
