package com.ticketia.backend.modules.messaging;

import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

/**
 * Publica no RabbitMQ os eventos pendentes gravados na tabela de outbox.
 */
@Service
@Profile("publisher")
@RequiredArgsConstructor
public class OutboxPublisher {

    private final TicketOutboxRepository outbox;
    private final TicketMessagePublisher publisher;
    private final ObjectMapper json;

    /**
     * Publica o próximo evento disponível e o marca como publicado após a confirmação do broker.
     * Eventos com tentativas esgotadas vão para a DLQ; se o envio falhar, o evento continua pendente.
     */
    @Scheduled(fixedDelayString = "${ticketia.outbox.interval-ms:250}")
    @Transactional(rollbackFor = Exception.class)
    public void publishNext() throws Exception {
        var pending = outbox.lockNextPending();
        if (pending.isEmpty()) {
            return;
        }

        var event = pending.get();
        var message = MessageBuilder.withBody(json.writeValueAsBytes(TicketReceived.from(event)))
                .setContentType("application/json")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(event.getEventId().toString())
                .setHeader(TicketReceived.DELIVERY_VERSION_HEADER, event.getDeliveryVersion())
                .build();
        publisher.send(message, event.hasFailed());
        event.markPublished();
    }
}
