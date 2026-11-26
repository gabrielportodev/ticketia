package com.ticketia.backend.modules.messaging;

import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@Profile({"publisher", "worker"})
@EnableScheduling
class MessagingConfiguration {

    @Bean
    Queue ticketReceivedQueue(@Value("${ticketia.messaging.queue:" + TicketReceived.ROUTING_KEY + "}") String name) {
        return new Queue(name, true);
    }

    @Bean
    Queue ticketDeadLetterQueue(Queue ticketReceivedQueue) {
        return new Queue(ticketReceivedQueue.getName() + TicketReceived.DEAD_LETTER_SUFFIX, true);
    }
}
