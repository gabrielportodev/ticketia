package com.ticketia.backend.modules.messaging;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import com.ticketia.backend.modules.classification.AiClassifier;
import com.ticketia.backend.modules.ticket.TicketRepository;
import com.ticketia.backend.modules.ticket.TicketStatus;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Consome a fila de chamados recebidos e executa a triagem por IA.
 */
@Service
@Profile("worker")
@RequiredArgsConstructor
@Slf4j
class TicketWorker {

    private final TicketOutboxRepository outbox;
    private final TicketRepository tickets;
    private final ObjectMapper json;
    private final AiClassifier classifier;
    private final TicketProcessing processing;
    private final TicketMessagePublisher publisher;

    /**
     * Valida a mensagem, chama a IA e grava o resultado, ignorando entregas duplicadas ou antigas.
     * Mensagens inválidas vão para a DLQ e falhas da IA geram uma nova tentativa.
     * A chamada à IA acontece fora de transação para não prender o banco durante a espera.
     */
    @RabbitListener(queues = "#{ticketReceivedQueue.name}")
    void receive(Message message) throws Exception {
        TicketOutboxEvent event;
        long version;
        try {
            event = readEvent(message);
            version = readVersion(message);
        } catch (AmqpRejectAndDontRequeueException invalid) {
            var deadLetter = MessageBuilder.fromMessage(message)
                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                    .setHeader("ticketia-dead-letter-reason", invalid.getMessage())
                    .build();
            publisher.send(deadLetter, true);
            return;
        }
        if (!event.accepts(version)) {
            return;
        }

        var ticket = tickets.findById(event.getProtocol()).orElseThrow();
        String result = null;
        if (ticket.getStatus() == TicketStatus.PENDING_TRIAGE) {
            try {
                result = classifier.classify(ticket.getOriginalMessage());
            } catch (RuntimeException failure) {
                log.warn("Classification attempt failed for event {} at version {} ({})",
                        event.getEventId(), version, failure.getClass().getSimpleName());
                processing.fail(event.getEventId(), version);
                return;
            }
        }
        processing.complete(event.getEventId(), version, result);
    }

    /**
     * Lê a mensagem e confere se ela corresponde ao evento gravado no outbox, rejeitando-a caso contrário.
     */
    private TicketOutboxEvent readEvent(Message message) {
        TicketReceived received;
        try {
            received = json.readValue(message.getBody(), TicketReceived.class);
        } catch (JacksonException invalid) {
            throw new AmqpRejectAndDontRequeueException("Malformed ticket event", invalid);
        }
        if (received == null || received.eventId() == null) {
            throw new AmqpRejectAndDontRequeueException("Missing ticket event identifier");
        }
        var event = outbox.findById(received.eventId()).orElseThrow(
                () -> new AmqpRejectAndDontRequeueException("Unknown ticket event"));
        if (!TicketReceived.from(event).equals(received)) {
            throw new AmqpRejectAndDontRequeueException("Ticket event does not match the outbox");
        }
        return event;
    }

    /**
     * Lê a versão da entrega no cabeçalho, usando zero quando ele não existe e rejeitando valores inválidos.
     */
    private long readVersion(Message message) {
        Object version = message.getMessageProperties().getHeaders().get(TicketReceived.DELIVERY_VERSION_HEADER);
        if (version == null) {
            return 0;
        }
        if (version instanceof Long value && value >= 0) {
            return value;
        }
        throw new AmqpRejectAndDontRequeueException("Invalid ticket delivery version");
    }
}
