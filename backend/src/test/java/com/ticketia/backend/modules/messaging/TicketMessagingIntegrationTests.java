package com.ticketia.backend.modules.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import com.sun.net.httpserver.HttpServer;
import com.ticketia.backend.modules.classification.AiClassifier;
import com.ticketia.backend.modules.ticket.ClassificationRepository;
import com.ticketia.backend.modules.ticket.TicketRepository;
import com.ticketia.backend.modules.ticket.TicketStatus;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Testa o fluxo de mensageria com RabbitMQ em contêiner e um provedor de IA simulado.
 * Só roda com a propriedade ticketia.test.messaging=true.
 */
@SpringBootTest(properties = {
        "ticketia.ai.model=test-model",
        "ticketia.ai.api-key=test-key",
        "ticketia.outbox.interval-ms=100"
})
@AutoConfigureMockMvc
@ActiveProfiles({"publisher", "worker"})
@DirtiesContext
@Testcontainers
@EnabledIfSystemProperty(named = "ticketia.test.messaging", matches = "true")
class TicketMessagingIntegrationTests {

    private static final String SCHEMA = "messaging_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String QUEUE = TicketReceived.ROUTING_KEY + "." + SCHEMA;
    private static final String DLQ = QUEUE + TicketReceived.DEAD_LETTER_SUFFIX;
    private static final Duration WAIT = Duration.ofSeconds(20);
    private static final String FINANCE_RESULT = """
            {"category":"FINANCE","priority":"HIGH","subject":"Cobrança duplicada","requires_review":false}
            """;
    private static final CopyOnWriteArrayList<Long> PROVIDER_ATTEMPTS = new CopyOnWriteArrayList<>();

    @Container
    private static final RabbitMQContainer BROKER = new RabbitMQContainer("rabbitmq:4-alpine")
            .withAdminUser("ticketia_test")
            .withAdminPassword("ticketia_test");

    private static HttpServer provider;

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

    @MockitoSpyBean
    private AiClassifier classifier;

    /**
     * Inicia o provedor simulado e aponta a aplicação para o schema, o broker e a fila de teste.
     */
    @DynamicPropertySource
    static void configureTestServices(DynamicPropertyRegistry registry) throws IOException {
        provider = startProvider();
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.datasource.hikari.schema", () -> SCHEMA);
        registry.add("spring.rabbitmq.host", BROKER::getHost);
        registry.add("spring.rabbitmq.port", BROKER::getAmqpPort);
        registry.add("spring.rabbitmq.username", BROKER::getAdminUsername);
        registry.add("spring.rabbitmq.password", BROKER::getAdminPassword);
        registry.add("ticketia.messaging.queue", () -> QUEUE);
        registry.add("ticketia.ai.base-url", () -> "http://127.0.0.1:" + provider.getAddress().getPort() + "/openai/v1");
    }

    /**
     * Garante que o chamado passa pela fila, é encaminhado e que a IA é chamada fora de transação.
     */
    @Test
    void routesCommittedTicketThroughRabbitAndRecordsCompletion() throws Exception {
        String message = "Fui cobrado duas vezes";
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return FINANCE_RESULT;
        }).when(classifier).classify(message);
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

    /**
     * Garante que um chamado aberto com o RabbitMQ fora do ar é publicado quando ele volta.
     */
    @Test
    void publishesStoredTicketWhenRabbitMqComesBack() throws Exception {
        String message = "Fui cobrado enquanto a fila estava indisponível.";
        doReturn(FINANCE_RESULT).when(classifier).classify(message);

        UUID protocol;
        runBrokerCommand("stop_app");
        try {
            protocol = createTicket(message);
            assertThat(tickets.findById(protocol).orElseThrow().getOriginalMessage()).isEqualTo(message);
            await().during(Duration.ofMillis(400)).atMost(WAIT).untilAsserted(() -> {
                var event = eventFor(protocol);
                assertThat(event.getPublishedAt()).isNull();
                assertThat(event.getProcessedAt()).isNull();
            });
            verifyNoInteractions(classifier);
        } finally {
            runBrokerCommand("start_app");
        }

        await().atMost(WAIT).untilAsserted(() -> assertThat(eventFor(protocol).getProcessedAt()).isNotNull());
        assertThat(eventFor(protocol).getPublishedAt()).isNotNull();
        assertThat(tickets.findById(protocol).orElseThrow().getDepartment()).isEqualTo("FINANCE");
        verify(classifier).classify(message);
    }

    /**
     * Garante quatro tentativas com atraso crescente, envio à DLQ e reprocessamento do mesmo evento.
     * Também confere que duplicatas são ignoradas e que só revisores podem reprocessar.
     */
    @Test
    void backsOffOnProviderHttpErrorsAndReplaysTheOriginalEvent() throws Exception {
        String message = "O valor da cobrança está incorreto.";
        PROVIDER_ATTEMPTS.clear();
        UUID protocol = createTicket(message);
        var eventId = eventFor(protocol).getEventId();

        await().atMost(WAIT).untilAsserted(() -> assertThat(eventFor(protocol).getFailureCount()).isPositive());
        var duplicate = MessageBuilder.withBody(json.writeValueAsBytes(TicketReceived.from(eventFor(protocol)))).build();
        worker.receive(duplicate);

        var failed = awaitDeadLetter(protocol);
        assertThat(failed.getFailureCount()).isEqualTo(4);
        assertThat(failed.getProcessedAt()).isNull();
        assertThat(classifications.findById(protocol)).isEmpty();
        assertThat(PROVIDER_ATTEMPTS).hasSize(4);
        for (int i = 1; i < PROVIDER_ATTEMPTS.size(); i++) {
            assertThat(Duration.ofNanos(PROVIDER_ATTEMPTS.get(i) - PROVIDER_ATTEMPTS.get(i - 1)))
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
        assertThat(PROVIDER_ATTEMPTS).hasSize(5);
        verify(classifier, times(5)).classify(message);
    }

    /**
     * Garante que um encaminhamento manual feito durante o reprocessamento prevalece sobre a IA.
     */
    @Test
    void preservesManualRoutingWhileReprocessingIsInFlight() throws Exception {
        String message = "Preciso conferir uma cobrança.";
        doThrow(new IllegalStateException("AI unavailable")).when(classifier).classify(message);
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

    /**
     * Garante que uma mensagem malformada vai para a DLQ com o motivo, sem chamar a IA.
     */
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

    /**
     * Inicia um provedor de IA local que falha nas quatro primeiras chamadas e responde a partir da quinta.
     */
    private static HttpServer startProvider() throws IOException {
        var mapper = JsonMapper.builder().build();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/openai/v1/chat/completions", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                PROVIDER_ATTEMPTS.add(System.nanoTime());
                boolean available = PROVIDER_ATTEMPTS.size() > 4;
                String body = available ? """
                        {"id":"test","model":"test-model","object":"chat.completion","created":1,
                         "choices":[{"index":0,"message":{"role":"assistant","content":%s},"finish_reason":"stop"}]}
                        """.formatted(mapper.writeValueAsString(FINANCE_RESULT))
                        : "{\"error\":{\"message\":\"Provider unavailable\"}}";
                byte[] reply = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(available ? 200 : 503, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        return server;
    }

    /**
     * Executa um comando do rabbitmqctl no contêiner e confere se terminou com sucesso.
     */
    private void runBrokerCommand(String command) throws IOException, InterruptedException {
        var result = BROKER.execInContainer("rabbitmqctl", command);
        assertThat(result.getExitCode()).as("rabbitmqctl %s: %s", command, result.getStderr()).isZero();
    }

    /**
     * Abre um chamado pela API e retorna o protocolo.
     */
    private UUID createTicket(String message) throws Exception {
        var response = mvc.perform(post("/tickets").contentType(MediaType.APPLICATION_JSON)
                .content(json.createObjectNode().put("message", message).toString()))
                .andExpect(status().isCreated()).andReturn().getResponse();
        var data = json.readTree(response.getContentAsByteArray()).required("data");
        assertThat(data.required("status").asString()).isEqualTo("PENDENTE_TRIAGEM");
        return UUID.fromString(data.required("protocol").asString());
    }

    /**
     * Busca o evento de outbox do chamado.
     */
    private TicketOutboxEvent eventFor(UUID protocol) {
        return outbox.findByProtocol(protocol).orElseThrow();
    }

    /**
     * Espera o evento falhar e confere se a mensagem recebida na DLQ corresponde a ele.
     */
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

    /**
     * Solicita o reprocessamento do chamado como revisor.
     */
    private ResultActions replay(UUID protocol) throws Exception {
        return mvc.perform(post("/staff/tickets/{protocol}/reprocess", protocol).with(staff(true)).with(csrf()));
    }

    /**
     * Simula um atendente autenticado, revisor ou do setor financeiro.
     */
    private UserRequestPostProcessor staff(boolean reviewer) {
        return user("test-staff").authorities(new SimpleGrantedAuthority("ROLE_STAFF"),
                new SimpleGrantedAuthority(reviewer ? "ROLE_REVIEWER" : "DEPARTMENT_FINANCE"));
    }

    /**
     * Encerra os serviços e remove o schema e as filas criados para os testes.
     */
    @AfterAll
    static void removeTestSchema(@Autowired ScheduledAnnotationBeanPostProcessor schedules,
            @Autowired RabbitListenerEndpointRegistry listeners, @Autowired JdbcTemplate jdbc,
            @Autowired RabbitAdmin rabbitAdmin) {
        provider.stop(0);
        schedules.destroy();
        listeners.stop();
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        rabbitAdmin.deleteQueue(QUEUE);
        rabbitAdmin.deleteQueue(DLQ);
    }
}
