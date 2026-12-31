package com.ticketia.backend.config.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * Testa os limites de requisições das rotas públicas e do login de atendentes.
 */
@SpringBootTest(properties = {"""
        ticketia.staff.users=[{"username":"reviewer","password":"reviewer-test","reviewer":true}]
        """, "ticketia.limits.tickets-per-minute=2", "ticketia.limits.lookups-per-minute=1",
        "ticketia.limits.login-attempts=2"})
@AutoConfigureMockMvc
@Transactional
class RequestLimitIntegrationTests {

    @Autowired
    private MockMvc mvc;

    /**
     * Garante que abertura e consulta têm limites separados e que um IP não afeta outro.
     */
    @Test
    void limitsPublicRoutesPerClient() throws Exception {
        send("/tickets", "{\"message\":\"Oi\"}", "203.0.113.1").andExpect(status().isCreated());
        send("/tickets", "{\"message\":\"Oi\"}", "203.0.113.1").andExpect(status().isCreated());
        send("/tickets", "{\"message\":\"Oi\"}", "203.0.113.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").isString());
        send("/tickets", "{\"message\":\"Oi\"}", "203.0.113.2").andExpect(status().isCreated());

        send("/tickets/lookup", "{}", "203.0.113.1").andExpect(status().isBadRequest());
        send("/tickets/lookup", "{}", "203.0.113.1").andExpect(status().isTooManyRequests());
    }

    /**
     * Garante que senhas erradas bloqueiam o usuário naquele IP, mesmo com outra grafia ou a senha certa.
     */
    @Test
    void blocksLoginAfterRepeatedFailures() throws Exception {
        login("reviewer", "wrong", "203.0.113.3").andExpect(status().isUnauthorized());
        login(" REVIEWER ", "wrong", "203.0.113.3").andExpect(status().isUnauthorized());
        login("reviewer", "reviewer-test", "203.0.113.3").andExpect(status().isTooManyRequests());
        login("reviewer", "reviewer-test", "203.0.113.4").andExpect(status().isNoContent());
    }

    /**
     * Garante que um login correto zera as tentativas anteriores.
     */
    @Test
    void resetsLoginAttemptsAfterSuccess() throws Exception {
        for (int round = 0; round < 2; round++) {
            login("reviewer", "wrong", "203.0.113.5").andExpect(status().isUnauthorized());
            login("reviewer", "reviewer-test", "203.0.113.5").andExpect(status().isNoContent());
        }
    }

    /**
     * Envia um corpo JSON a partir do IP informado.
     */
    private ResultActions send(String path, String body, String address) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).with(request -> {
            request.setRemoteAddr(address);
            return request;
        }));
    }

    /**
     * Tenta entrar como atendente a partir do IP informado.
     */
    private ResultActions login(String username, String password, String address) throws Exception {
        return mvc.perform(post("/staff/login").param("username", username).param("password", password)
                .with(csrf()).with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                }));
    }
}
