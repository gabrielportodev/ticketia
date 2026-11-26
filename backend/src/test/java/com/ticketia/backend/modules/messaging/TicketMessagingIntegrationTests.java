package com.ticketia.backend.modules.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.ticketia.backend.modules.classification.AiClassifier;
import com.ticketia.backend.modules.ticket.ClassificationRepository;
import com.ticketia.backend.modules.ticket.TicketRepository;
import com.ticketia.backend.modules.ticket.TicketStatus;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "ticketia.ai.model=test-model",
        "ticketia.ai.api-key=test-key",
        "ticketia.ai.base-url=http://127.0.0.1",
        "ticketia.outbox.interval-ms=100"
})
@AutoConfigureMockMvc
@ActiveProfiles({"publisher", "worker"})
@DirtiesContext
@EnabledIfSystemProperty(named = "ticketia.test.messaging", matches = "true")
class TicketMessagingIntegrationTests {

    private static final String SCHEMA = "messaging_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String QUEUE = TicketReceived.ROUTING_KEY + "." + SCHEMA;
    private static final String DLQ = QUEUE + TicketReceived.DEAD_LETTER_SUFFIX;
    private static final Duration WAIT = Duration.ofSeconds(20);
    private static final String FINANCE_RESULT = """
            {"category":"FINANCE","priority":"HIGH","subject":"Cobrança duplicada","requires_review":false}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private TicketOutboxRepository outbox;

    @Autowired
    private TicketRepository tickets;

    @Autowired
    private ClassificationRepository classifications;

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private TicketWorker worker;

    @MockitoBean
    private AiClassifier classifier;

    @DynamicPropertySource
    static void isolateDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> SCHEMA);
        registry.add("ticketia.messaging.queue", () -> QUEUE);
    }

    @Test
    void routesCommittedTicketThroughRabbitAndRecordsCompletion() throws Exception {
        String message = "Fui cobrado duas vezes";
        when(classifier.classify(message)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return FINANCE_RESULT;
        });
        UUID protocol = createTicket(message);

        await().atMost(WAIT).untilAsserted(() -> assertThat(eventFor(protocol).getProcessedAt()).isNotNull());
        assertThat(eventFor(protocol).getPublishedAt()).isNotNull();
        var ticket = tickets.findById(protocol).orElseThrow();
        assertThat(ticket.getOriginalMessage()).isEqualTo(message);
        assertThat(ticket.getDepartment()).isEqualTo("FINANCE");
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ROUTED);
        assertThat(classifications.findById(protocol).orElseThrow().getModelId()).isEqualTo("test-model");
        verify(classifier).classify(message);
    }

    @Test
    void backsOffAndDeadLettersBeforeAllowingOneReplayOfTheOriginalEvent() throws Exception {
        String message = "O valor da cobrança está incorreto.";
        var attempts = new CopyOnWriteArrayList<Long>();
        when(classifier.classify(message)).thenAnswer(call -> {
            attempts.add(System.nanoTime());
            if (attempts.size() <= 4) {
                throw new IllegalStateException("AI unavailable");
            }
            return FINANCE_RESULT;
        });
        UUID protocol = createTicket(message);
        var eventId = eventFor(protocol).getEventId();

        await().atMost(WAIT).untilAsserted(() -> assertThat(eventFor(protocol).getFailureCount()).isPositive());
        var duplicate = MessageBuilder.withBody(json.writeValueAsBytes(TicketReceived.from(eventFor(protocol)))).build();
        worker.receive(duplicate);

        var failed = awaitDeadLetter(protocol);
        assertThat(failed.getFailureCount()).isEqualTo(4);
        assertThat(failed.getProcessedAt()).isNull();
        assertThat(classifications.findById(protocol)).isEmpty();
        assertThat(attempts).hasSize(4);
        for (int i = 1; i < attempts.size(); i++) {
            assertThat(Duration.ofNanos(attempts.get(i) - attempts.get(i - 1)))
                    .isGreaterThanOrEqualTo(Duration.ofSeconds(1L << (i - 1)));
        }

        mvc.perform(post("/staff/tickets/{protocol}/reprocess", protocol).with(staff(false)).with(csrf()))
                .andExpect(status().isForbidden());
        replay(protocol).andExpect(status().isAccepted());
        replay(protocol).andExpect(status().isConflict());
        await().atMost(WAIT).untilAsserted(() -> assertThat(eventFor(protocol).getProcessedAt()).isNotNull());
        worker.receive(duplicate);

        assertThat(eventFor(protocol).getEventId()).isEqualTo(eventId);
        assertThat(eventFor(protocol).getFailedAt()).isNull();
        assertThat(eventFor(protocol).getFailureCount()).isZero();
        assertThat(tickets.findById(protocol).orElseThrow().getDepartment()).isEqualTo("FINANCE");
        assertThat(classifications.findById(protocol)).isPresent();
        verify(classifier, times(5)).classify(message);
    }

    @Test
    void preservesManualRoutingWhileReprocessingIsInFlight() throws Exception {
        String message = "Preciso conferir uma cobrança.";
        when(classifier.classify(message)).thenThrow(new IllegalStateException("AI unavailable"));
        UUID protocol = createTicket(message);
        awaitDeadLetter(protocol);

        doAnswer(call -> {
            mvc.perform(patch("/staff/tickets/{protocol}/routing", protocol).with(staff(true)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"department\":\"SUPPORT\"}"))
                    .andExpect(status().isNoContent());
            return FINANCE_RESULT;
        }).when(classifier).classify(message);
        replay(protocol).andExpect(status().isAccepted());
        await().atMost(WAIT).untilAsserted(() -> assertThat(eventFor(protocol).getProcessedAt()).isNotNull());
        assertThat(tickets.findById(protocol).orElseThrow().getDepartment()).isEqualTo("SUPPORT");
        assertThat(classifications.findById(protocol)).isEmpty();
        replay(protocol).andExpect(status().isConflict());
    }

    @Test
    void deadLettersMalformedDeliveriesWithoutCallingTheClassifier() {
        var message = MessageBuilder.withBody(new byte[] {'{'}).build();
        rabbit.send(QUEUE, message);
        var deadLetter = rabbit.receive(DLQ, WAIT.toMillis());
        assertThat(deadLetter).isNotNull();
        assertThat(deadLetter.getBody()).isEqualTo(message.getBody());
        assertThat(deadLetter.getMessageProperties().getHeaders())
                .containsEntry("ticketia-dead-letter-reason", "Malformed ticket event");
        verifyNoInteractions(classifier);
    }

    private UUID createTicket(String message) throws Exception {
        var response = mvc.perform(post("/tickets").contentType(MediaType.APPLICATION_JSON)
                .content(json.createObjectNode().put("message", message).toString()))
                .andExpect(status().isCreated()).andReturn().getResponse();
        var data = json.readTree(response.getContentAsByteArray()).required("data");
        assertThat(data.required("status").asString()).isEqualTo("PENDENTE_TRIAGEM");
        return UUID.fromString(data.required("protocol").asString());
    }

    private TicketOutboxEvent eventFor(UUID protocol) {
        return outbox.findByProtocol(protocol).orElseThrow();
    }

    private TicketOutboxEvent awaitDeadLetter(UUID protocol) throws Exception {
        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(eventFor(protocol).getFailedAt()).isNotNull();
            assertThat(eventFor(protocol).getPublishedAt()).isNotNull();
        });
        var message = rabbit.receive(DLQ, WAIT.toMillis());
        assertThat(message).isNotNull();
        var event = eventFor(protocol);
        assertThat(json.readValue(message.getBody(), TicketReceived.class)).isEqualTo(TicketReceived.from(event));
        return event;
    }

    private ResultActions replay(UUID protocol) throws Exception {
        return mvc.perform(post("/staff/tickets/{protocol}/reprocess", protocol).with(staff(true)).with(csrf()));
    }

    private UserRequestPostProcessor staff(boolean reviewer) {
        return user("test-staff").authorities(new SimpleGrantedAuthority("ROLE_STAFF"),
                new SimpleGrantedAuthority(reviewer ? "ROLE_REVIEWER" : "DEPARTMENT_FINANCE"));
    }

    @AfterAll
    static void removeTestSchema(@Autowired ScheduledAnnotationBeanPostProcessor schedules,
            @Autowired RabbitListenerEndpointRegistry listeners, @Autowired JdbcTemplate jdbc,
            @Autowired RabbitAdmin rabbitAdmin) {
        schedules.destroy();
        listeners.stop();
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        rabbitAdmin.deleteQueue(QUEUE);
        rabbitAdmin.deleteQueue(DLQ);
    }
}
