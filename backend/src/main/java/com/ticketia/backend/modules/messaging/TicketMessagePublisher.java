package com.ticketia.backend.modules.messaging;

import java.util.concurrent.TimeUnit;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

@Component
@Profile({"publisher", "worker"})
@RequiredArgsConstructor
class TicketMessagePublisher {

    private final RabbitTemplate rabbit;
    private final Queue ticketReceivedQueue;
    private final Queue ticketDeadLetterQueue;

    void send(Message message, boolean deadLetter) throws Exception {
        String queue = (deadLetter ? ticketDeadLetterQueue : ticketReceivedQueue).getName();
        var correlation = new CorrelationData();
        rabbit.send("", queue, message, correlation);
        var confirmation = correlation.getFuture().get(5, TimeUnit.SECONDS);
        if (!confirmation.ack() || correlation.getReturned() != null) {
            throw new IllegalStateException("Broker did not confirm routing the ticket event to " + queue);
        }
    }
}
