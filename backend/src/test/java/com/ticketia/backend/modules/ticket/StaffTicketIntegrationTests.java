package com.ticketia.backend.modules.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.ticketia.backend.modules.messaging.TicketOutboxEvent;
import com.ticketia.backend.modules.messaging.TicketOutboxRepository;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.DepartmentTotal;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Overview;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.ObjectMapper;

/**
 * Testa a autenticação, as permissões e as ações da área de atendentes.
 */
@SpringBootTest(properties = {"""
        ticketia.staff.users=[{"username":"reviewer","password":"reviewer-test","reviewer":true},{"username":"finance","password":"finance-test","department":"FINANCE"}]
        """, "spring.security.user.name=system", "spring.security.user.password=system-test"})
@AutoConfigureMockMvc
@Transactional
class StaffTicketIntegrationTests {

    private static final String FINANCE_RESULT = """
            {"category":"FINANCE","priority":"HIGH","subject":"Cobrança duplicada","requires_review":false}
            """;

    private static final String SUPPORT_RESULT = """
            {"category":"SUPPORT","priority":"MEDIUM","subject":"Problema técnico","requires_review":false}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TicketRepository tickets;

    @Autowired
    private ClassificationService classifications;

    @Autowired
    private ClassificationRepository classificationRecords;

    @Autowired
    private TicketOutboxRepository outbox;

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Garante que só quem tem a chave lê a resposta e que ela é única, validada e registra o autor.
     */
    @Test
    void publishesAnAuditedReplyOnlyToTheCustomerWithTheAccessKey() throws Exception {
        var receipt = mvc.perform(post("/tickets").contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Minha cobrança está duplicada.\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        var data = json.readTree(receipt.getContentAsByteArray()).required("data");
        UUID protocol = UUID.fromString(data.required("protocol").asString());
        String accessKey = data.required("access_key").asString();

        assertThat(accessKey).matches("[A-Za-z0-9_-]{43}");
        assertThat(tickets.findById(protocol).orElseThrow().getAccessKeyHash())
                .isEqualTo(TicketAccessKey.hash(accessKey))
                .isNotEqualTo(accessKey);

        var reviewer = login("reviewer", "reviewer-test");
        var reviewerCsrf = csrf(reviewer);
        var financeCsrf = csrf(login("finance", "finance-test"));
        String path = "/staff/tickets/{protocol}/reply";
        String message = "{\"message\":\"  Corrigimos sua cobrança.  \"}";
        var lookup = post("/tickets/lookup").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("protocol", protocol, "access_key", accessKey)));
        mvc.perform(lookup).andExpect(status().isOk()).andExpect(jsonPath("$.data.reply").doesNotExist())
                .andExpect(jsonPath("$.data.closed").value(false));

        mvc.perform(post(path, protocol).session(financeCsrf.session())
                .header(financeCsrf.header(), financeCsrf.token())
                .contentType(MediaType.APPLICATION_JSON).content(message))
                .andExpect(status().isNotFound());
        mvc.perform(post(path, protocol).session(reviewer)
                .contentType(MediaType.APPLICATION_JSON).content(message))
                .andExpect(status().isForbidden());
        mvc.perform(post(path, protocol).session(reviewerCsrf.session())
                .header(reviewerCsrf.header(), reviewerCsrf.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"   \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path, protocol).session(reviewerCsrf.session())
                .header(reviewerCsrf.header(), reviewerCsrf.token())
                .contentType(MediaType.APPLICATION_JSON).content(message))
                .andExpect(status().isCreated());
        mvc.perform(post(path, protocol).session(reviewerCsrf.session())
                .header(reviewerCsrf.header(), reviewerCsrf.token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Outra resposta\"}"))
                .andExpect(status().isConflict());

        mvc.perform(get("/staff/tickets/{protocol}", protocol).session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.can_reply").value(false))
                .andExpect(jsonPath("$.data.ticket.status").value("ENCERRADO"))
                .andExpect(jsonPath("$.data.closure.closed_by").value("reviewer"))
                .andExpect(jsonPath("$.data.reply.sent_by").value("reviewer"))
                .andExpect(jsonPath("$.data.reply.sent_at").isString())
                .andExpect(jsonPath("$.data.access_key").doesNotExist());
        mvc.perform(post("/tickets/lookup").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("protocol", protocol, "access_key", TicketAccessKey.generate()))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(post("/tickets/lookup").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("protocol", protocol))))
                .andExpect(status().isBadRequest());
        mvc.perform(lookup)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.closed").value(true))
                .andExpect(jsonPath("$.data.reply.message").value("Corrigimos sua cobrança."))
                .andExpect(jsonPath("$.data.reply.sent_at").isString())
                .andExpect(jsonPath("$.data.reply.sent_by").doesNotExist())
                .andExpect(jsonPath("$.data.original_message").doesNotExist());
    }

    /**
     * Garante que as rotas de atendentes exigem login e CSRF e que o logout invalida a sessão.
     */
    @Test
    void requiresAuthenticationAndCsrfForStaffRequests() throws Exception {
        mvc.perform(get("/staff/tickets"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/staff/login").param("username", "reviewer").param("password", "reviewer-test"))
                .andExpect(status().isForbidden());

        var csrf = csrf(null);
        mvc.perform(post("/staff/login").session(csrf.session()).header(csrf.header(), csrf.token())
                .param("username", "reviewer").param("password", "wrong-password"))
                .andExpect(status().isUnauthorized());

        var session = login("reviewer", "reviewer-test");
        mvc.perform(get("/staff/session").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("reviewer"))
                .andExpect(jsonPath("$.data.reviewer").value(true));
        mvc.perform(patch("/staff/tickets/{protocol}/routing", UUID.randomUUID()).session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{\"department\":\"SUPPORT\"}"))
                .andExpect(status().isForbidden());

        var logout = csrf(session);
        mvc.perform(post("/staff/logout").session(session).header(logout.header(), logout.token()))
                .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
    }

    /**
     * Garante que as contas de atendentes e a conta do sistema não funcionam uma no lugar da outra.
     */
    @Test
    void keepsStaffCredentialsSeparateFromExistingBasicAuthentication() throws Exception {
        mvc.perform(get("/actuator").with(httpBasic("system", "system-test")))
                .andExpect(status().isOk());
        mvc.perform(get("/actuator").with(httpBasic("reviewer", "reviewer-test")))
                .andExpect(status().isUnauthorized());

        var csrf = csrf(null);
        mvc.perform(post("/staff/login").session(csrf.session()).header(csrf.header(), csrf.token())
                .param("username", "system").param("password", "system-test"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Garante que o atendente só lista, consulta e encaminha chamados do próprio setor.
     */
    @Test
    void scopesListDetailAndUpdatesToTheAssignedDepartment() throws Exception {
        UUID finance = createTicket("Cobrança duplicada.");
        UUID support = createTicket("Falha no sistema.");
        UUID pending = createTicket("Preciso de ajuda.");
        classifications.apply(finance, FINANCE_RESULT, "test-model", "v1");
        classifications.apply(support, SUPPORT_RESULT, "test-model", "v1");

        var session = login("finance", "finance-test");
        mvc.perform(get("/staff/tickets").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].protocol", hasItem(finance.toString())))
                .andExpect(jsonPath("$.data[*].subject", hasItem("Cobrança duplicada")))
                .andExpect(jsonPath("$.data[*].protocol", not(hasItem(support.toString()))))
                .andExpect(jsonPath("$.data[*].protocol", not(hasItem(pending.toString()))));
        mvc.perform(get("/staff/tickets").param("page", "2").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.current_page").value(2));
        mvc.perform(get("/staff/tickets").param("department", "SUPPORT").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.total").value(0));
        mvc.perform(get("/staff/tickets/{protocol}", support).session(session))
                .andExpect(status().isNotFound());
        sendRoute(session, support, "FINANCE").andExpect(status().isNotFound());

        sendRoute(session, finance, "SUPPORT").andExpect(status().isNoContent());
        mvc.perform(get("/staff/tickets/{protocol}", finance).session(session))
                .andExpect(status().isNotFound());
    }

    /**
     * Garante que o encaminhamento manual mantém a classificação original e registra o histórico.
     */
    @Test
    void showsReviewQueueAndKeepsOriginalClassificationAndRoutingHistory() throws Exception {
        UUID protocol = createTicket("Fui cobrado duas vezes.");
        classifications.apply(protocol, FINANCE_RESULT.replace("false", "true"), "test-model", "v1");
        var session = login("reviewer", "reviewer-test");

        mvc.perform(get("/staff/tickets").param("status", "NEEDS_REVIEW").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].protocol", hasItem(protocol.toString())));
        sendRoute(session, protocol, "INVALID").andExpect(status().isBadRequest());
        sendRoute(session, protocol, "FINANCE").andExpect(status().isNoContent());
        sendRoute(session, protocol, "SUPPORT").andExpect(status().isNoContent());
        sendRoute(session, protocol, "SUPPORT").andExpect(status().isNoContent());

        mvc.perform(get("/staff/tickets/{protocol}", protocol).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.original_message").value("Fui cobrado duas vezes."))
                .andExpect(jsonPath("$.data.ticket.department").value("SUPPORT"))
                .andExpect(jsonPath("$.data.ticket.status").value("ENCAMINHADO"))
                .andExpect(jsonPath("$.data.classification.category").value("FINANCE"))
                .andExpect(jsonPath("$.data.classification.review_reason").value("MODEL_REQUESTED_REVIEW"))
                .andExpect(jsonPath("$.data.history.length()").value(2))
                .andExpect(jsonPath("$.data.history[0].changed_by").value("reviewer"))
                .andExpect(jsonPath("$.data.history[0].changed_at").isString())
                .andExpect(jsonPath("$.data.history[0].previous_department").value("FINANCE"))
                .andExpect(jsonPath("$.data.history[0].new_department").value("SUPPORT"))
                .andExpect(jsonPath("$.data.history[1].previous_department").doesNotExist())
                .andExpect(jsonPath("$.data.history[1].new_department").value("FINANCE"));
    }

    /**
     * Garante que uma classificação atrasada da IA não substitui a decisão manual.
     */
    @Test
    void preservesManualDecisionWhenDelayedClassificationArrives() throws Exception {
        UUID protocol = createTicket("Não consigo usar a plataforma.");
        var session = login("reviewer", "reviewer-test");
        mvc.perform(get("/staff/tickets").param("status", "PENDING_TRIAGE").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].protocol", hasItem(protocol.toString())));
        sendRoute(session, protocol, "ACCOUNT_ACCESS").andExpect(status().isNoContent());
        entityManager.flush();
        entityManager.clear();

        classifications.apply(protocol, SUPPORT_RESULT, "test-model", "v1");

        var ticket = tickets.findById(protocol).orElseThrow();
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ROUTED);
        assertThat(ticket.getDepartment()).isEqualTo("ACCOUNT_ACCESS");
        assertThat(classificationRecords.findById(protocol)).isEmpty();
    }

    /**
     * Garante que o encerramento respeita o setor, é definitivo e descarta a classificação atrasada.
     */
    @Test
    void closesTicketWithoutReplyAndRejectsLaterChanges() throws Exception {
        UUID protocol = createTicket("Mensagem enviada por engano.");
        var reviewer = login("reviewer", "reviewer-test");

        sendClose(login("finance", "finance-test"), protocol).andExpect(status().isNotFound());
        mvc.perform(post("/staff/tickets/{protocol}/close", protocol).session(reviewer))
                .andExpect(status().isForbidden());
        sendClose(reviewer, protocol).andExpect(status().isNoContent());
        entityManager.flush();
        entityManager.clear();

        sendClose(reviewer, protocol).andExpect(status().isConflict());
        sendRoute(reviewer, protocol, "SUPPORT").andExpect(status().isConflict());
        classifications.apply(protocol, SUPPORT_RESULT, "test-model", "v1");
        assertThat(classificationRecords.findById(protocol)).isEmpty();

        mvc.perform(get("/staff/tickets").param("status", "CLOSED").session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].protocol", hasItem(protocol.toString())));
        mvc.perform(get("/staff/tickets/{protocol}", protocol).session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ticket.status").value("ENCERRADO"))
                .andExpect(jsonPath("$.data.can_reply").value(false))
                .andExpect(jsonPath("$.data.reply").doesNotExist())
                .andExpect(jsonPath("$.data.closure.closed_by").value("reviewer"))
                .andExpect(jsonPath("$.data.closure.closed_at").isString());
    }

    /**
     * Garante a separação entre chamados pendentes e com falha e quando o reprocessamento é oferecido.
     */
    @Test
    void separatesAwaitingAndFailedTriageAndExposesOnlyAvailableReviewActions() throws Exception {
        UUID pending = createTicket("Aguardo a triagem.");
        UUID failed = createTicket("Preciso falar com o suporte.");
        outbox.saveAndFlush(new TicketOutboxEvent(failed, Instant.now()));
        jdbc.update("UPDATE ticket_outbox SET failed_at = CURRENT_TIMESTAMP WHERE protocol = ?", failed);
        entityManager.clear();
        var reviewer = login("reviewer", "reviewer-test");

        mvc.perform(get("/staff/tickets").param("status", "PENDING_TRIAGE").session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].protocol", hasItems(pending.toString(), failed.toString())));
        mvc.perform(get("/staff/tickets").param("status", "PENDING_TRIAGE")
                .param("triage_failed", "false").session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].protocol", hasItem(pending.toString())))
                .andExpect(jsonPath("$.data[*].protocol", not(hasItem(failed.toString()))));
        mvc.perform(get("/staff/tickets").param("triage_failed", "true").session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.total").value(1))
                .andExpect(jsonPath("$.data[0].protocol").value(failed.toString()))
                .andExpect(jsonPath("$.data[0].triage_failed").value(true));
        mvc.perform(get("/staff/tickets/{protocol}", failed).session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ticket.triage_failed").value(true))
                .andExpect(jsonPath("$.data.can_reprocess").value(false));

        jdbc.update("UPDATE ticket_outbox SET published_at = CURRENT_TIMESTAMP WHERE protocol = ?", failed);
        entityManager.clear();
        mvc.perform(get("/staff/tickets/{protocol}", failed).session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.can_reprocess").value(true));
        var finance = login("finance", "finance-test");
        mvc.perform(get("/staff/tickets").param("triage_failed", "true").session(finance))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.total").value(0));
        mvc.perform(get("/staff/tickets/{protocol}", failed).session(finance))
                .andExpect(status().isNotFound());

        sendRoute(reviewer, failed, "SUPPORT").andExpect(status().isNoContent());
        mvc.perform(get("/staff/tickets/{protocol}", failed).session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ticket.triage_failed").value(false))
                .andExpect(jsonPath("$.data.can_reprocess").value(false))
                .andExpect(jsonPath("$.data.history[0].new_department").value("SUPPORT"));
        mvc.perform(get("/staff/tickets").param("triage_failed", "true").session(reviewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.total").value(0));
    }

    /**
     * Garante que os indicadores respeitam o setor do atendente e o dia no fuso de São Paulo.
     */
    @Test
    void countsOverviewWithinTheDepartmentScopeAndSaoPauloDay() throws Exception {
        var zone = ZoneId.of("America/Sao_Paulo");
        var today = LocalDate.now(zone);
        var dayStart = today.atStartOfDay(zone).toInstant();
        var dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant();
        var reviewer = login("reviewer", "reviewer-test");
        var finance = login("finance", "finance-test");
        var previousGlobal = readOverview(reviewer, null);
        var previousSupport = readOverview(reviewer, "SUPPORT");
        var previousFinance = readOverview(finance, null);

        var automatic = createTicket("Cobrança duplicada.");
        classifications.apply(automatic, FINANCE_RESULT, "test-model", "v1");
        setCreatedAt(automatic, dayStart.minusSeconds(1));
        var manual = createTicket("Preciso de suporte.");
        sendRoute(reviewer, manual, "SUPPORT").andExpect(status().isNoContent());
        setCreatedAt(manual, dayStart);
        var review = createTicket("Não sei se é cobrança ou erro técnico.");
        classifications.apply(review, FINANCE_RESULT.replace("false", "true"), "test-model", "v1");
        setCreatedAt(review, dayStart.plusSeconds(1));
        setCreatedAt(createTicket("Preciso falar com o atendimento."), dayEnd);
        entityManager.flush();
        entityManager.clear();

        mvc.perform(get("/staff/tickets/overview"))
                .andExpect(status().isUnauthorized());

        var global = readOverview(reviewer, null);
        assertThat(global.receivedToday()).isEqualTo(previousGlobal.receivedToday() + 2);
        assertThat(global.automaticallyClassified()).isEqualTo(previousGlobal.automaticallyClassified() + 1);
        assertThat(global.pendingReview()).isEqualTo(previousGlobal.pendingReview() + 1);
        assertThat(departmentTotal(global, null)).isEqualTo(departmentTotal(previousGlobal, null) + 2);

        var support = readOverview(reviewer, "SUPPORT");
        assertThat(support.receivedToday()).isEqualTo(previousSupport.receivedToday() + 1);
        assertThat(support.automaticallyClassified()).isEqualTo(previousSupport.automaticallyClassified());
        assertThat(support.pendingReview()).isEqualTo(previousSupport.pendingReview());
        assertThat(support.byDepartment()).containsExactly(new DepartmentTotal("SUPPORT",
                departmentTotal(previousSupport, "SUPPORT") + 1));

        var ownDepartment = readOverview(finance, null);
        assertThat(ownDepartment.receivedToday()).isEqualTo(previousFinance.receivedToday());
        assertThat(ownDepartment.automaticallyClassified()).isEqualTo(previousFinance.automaticallyClassified() + 1);
        assertThat(ownDepartment.pendingReview()).isEqualTo(previousFinance.pendingReview());
        assertThat(ownDepartment.byDepartment()).containsExactly(new DepartmentTotal("FINANCE",
                departmentTotal(previousFinance, "FINANCE") + 1));
        mvc.perform(get("/staff/tickets/overview").param("department", "SUPPORT").session(finance))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.by_department").isEmpty());
    }

    /**
     * Consulta os indicadores pela API, com filtro opcional por setor.
     */
    private Overview readOverview(MockHttpSession session, String department) throws Exception {
        var request = get("/staff/tickets/overview").session(session);
        if (department != null) {
            request.param("department", department);
        }
        var response = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse();
        return json.treeToValue(json.readTree(response.getContentAsByteArray()).required("data"), Overview.class);
    }

    /**
     * Retorna o total de chamados do setor nos indicadores, ou zero se ele não aparecer.
     */
    private long departmentTotal(Overview overview, String department) {
        return overview.byDepartment().stream()
                .filter(entry -> Objects.equals(entry.department(), department))
                .mapToLong(DepartmentTotal::total).sum();
    }

    /**
     * Altera a data de abertura do chamado diretamente no banco.
     */
    private void setCreatedAt(UUID protocol, Instant createdAt) {
        jdbc.update("UPDATE tickets SET created_at = ? WHERE protocol = ?", Timestamp.from(createdAt), protocol);
    }

    /**
     * Grava um chamado diretamente no banco e retorna o protocolo.
     */
    private UUID createTicket(String message) {
        return tickets.saveAndFlush(new TicketEntity(message)).getProtocol();
    }

    /**
     * Faz login como atendente e confere se o identificador da sessão foi trocado.
     */
    private MockHttpSession login(String username, String password) throws Exception {
        var csrf = csrf(null);
        String previousId = csrf.session().getId();
        var result = mvc.perform(post("/staff/login").session(csrf.session()).header(csrf.header(), csrf.token())
                .param("username", username).param("password", password)
                .with(request -> {
                    request.setRequestedSessionId(previousId);
                    request.setRequestedSessionIdValid(true);
                    return request;
                }))
                .andExpect(status().isNoContent())
                .andReturn();
        var session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session.getId()).isNotEqualTo(previousId);
        return session;
    }

    /**
     * Obtém um token CSRF na sessão informada ou em uma nova.
     */
    private Csrf csrf(MockHttpSession session) throws Exception {
        var request = get("/staff/csrf");
        if (session != null) {
            request.session(session);
        }
        var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        var data = json.readTree(result.getResponse().getContentAsByteArray()).required("data");
        return new Csrf((MockHttpSession) result.getRequest().getSession(false),
                data.required("header").asString(), data.required("token").asString());
    }

    /**
     * Envia o encaminhamento do chamado com um token CSRF válido.
     */
    private ResultActions sendRoute(MockHttpSession session, UUID protocol,
            String department) throws Exception {
        var csrf = csrf(session);
        return mvc.perform(patch("/staff/tickets/{protocol}/routing", protocol).session(session)
                .header(csrf.header(), csrf.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("department", department))));
    }

    /**
     * Encerra o chamado com um token CSRF válido.
     */
    private ResultActions sendClose(MockHttpSession session, UUID protocol) throws Exception {
        var csrf = csrf(session);
        return mvc.perform(post("/staff/tickets/{protocol}/close", protocol).session(session)
                .header(csrf.header(), csrf.token()));
    }

    /**
     * Token CSRF e a sessão à qual ele pertence.
     */
    private record Csrf(MockHttpSession session, String header, String token) {
    }
}
