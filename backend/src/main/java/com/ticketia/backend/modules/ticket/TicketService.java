package com.ticketia.backend.modules.ticket;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ticketia.backend.modules.messaging.TicketOutboxEvent;
import com.ticketia.backend.modules.messaging.TicketOutboxRepository;
import com.ticketia.backend.modules.ticket.dtos.CreateTicketRequest;
import com.ticketia.backend.modules.ticket.dtos.CreateTicketResponse;
import com.ticketia.backend.modules.ticket.dtos.TicketLookup;

import lombok.RequiredArgsConstructor;

/**
 * Reúne as regras de abertura e consulta de chamados pelos clientes.
 */
@Service
@RequiredArgsConstructor
public class TicketService {

    private final TicketRepository ticketRepository;
    private final TicketOutboxRepository outbox;
    private final TicketMapper ticketMapper;
    private final TicketReplyRepository replies;

    /**
     * Grava o chamado e o evento de outbox na mesma transação e retorna a chave de consulta.
     * Assim, nenhum chamado é salvo sem que sua triagem também fique agendada.
     */
    @Transactional
    public CreateTicketResponse create(CreateTicketRequest request) {
        var accessKey = TicketAccessKey.generate();
        var ticket = ticketMapper.toEntity(request);
        ticket.setAccessKeyHash(TicketAccessKey.hash(accessKey));
        ticketRepository.saveAndFlush(ticket);
        outbox.save(new TicketOutboxEvent(ticket.getProtocol(), ticket.getCreatedAt()));
        return ticketMapper.toResponse(ticket, accessKey);
    }

    /**
     * Retorna a resposta do chamado, se houver, e se ele foi encerrado, após conferir o protocolo e a chave.
     * O mesmo erro 404 cobre protocolo e chave incorretos, sem revelar qual deles falhou.
     */
    @Transactional(readOnly = true)
    public TicketLookup.Result lookup(TicketLookup.Request request) {
        var accessKeyHash = TicketAccessKey.hash(request.accessKey());
        var ticket = ticketRepository.findByProtocolAndAccessKeyHash(request.protocol(), accessKeyHash)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Confira o protocolo e a chave de consulta."));

        var reply = replies.findById(request.protocol())
                .map(sent -> new TicketLookup.Reply(sent.getMessage(), sent.getSentAt()))
                .orElse(null);
        return new TicketLookup.Result(ticket.getStatus() == TicketStatus.CLOSED, reply);
    }
}
