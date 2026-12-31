package com.ticketia.backend.modules.messaging;

import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Declara as filas do RabbitMQ e habilita o agendamento usado pelo outbox.
 */
@Configuration(proxyBeanMethods = false)
@Profile({"publisher", "worker"})
@EnableScheduling
class MessagingConfiguration {

    /**
     * Cria a fila durável que recebe os chamados aguardando triagem.
     */
    @Bean
    Queue ticketReceivedQueue(@Value("${ticketia.messaging.queue:" + TicketReceived.ROUTING_KEY + "}") String name) {
        return new Queue(name, true);
    }

    /**
     * Cria a fila durável (DLQ) que guarda as mensagens inválidas ou com tentativas esgotadas.
     */
    @Bean
    Queue ticketDeadLetterQueue(Queue ticketReceivedQueue) {
        return new Queue(ticketReceivedQueue.getName() + TicketReceived.DEAD_LETTER_SUFFIX, true);
    }
}
