package com.ticketia.backend.config.security;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import com.ticketia.backend.shared.dtos.ApiResponse;

import tools.jackson.databind.ObjectMapper;

/**
 * Define a segurança por sessão das rotas da área de atendentes.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class StaffSecurity {

    /**
     * Protege as rotas /staff com login, logout e CSRF, respondendo com status HTTP em vez de redirecionar.
     * Tem prioridade sobre a cadeia geral e deixa públicos apenas o login e a obtenção do token CSRF.
     * As tentativas de login são limitadas por IP e usuário, e um login correto zera a contagem.
     */
    @Bean
    @Order(1)
    SecurityFilterChain staffSecurityFilterChain(HttpSecurity http, ObjectMapper json, StaffAccounts accounts,
            @Value("${ticketia.limits.login-attempts}") int loginAttempts) {
        var limiter = new RequestLimiter(loginAttempts, Duration.ofMinutes(15), Clock.systemUTC());
        var login = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/staff/login");
        return http
                .securityMatcher("/staff/**")
                .authenticationManager(accounts.authenticationManager())
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(access -> access
                        .requestMatchers(HttpMethod.GET, "/staff/csrf").permitAll()
                        .requestMatchers(login).permitAll()
                        .anyRequest().hasAuthority(StaffAccess.STAFF))
                .addFilterBefore(new RequestLimitFilter(login, limiter, StaffSecurity::loginKey, json,
                        "Muitas tentativas de entrada. Aguarde 15 minutos e tente novamente."),
                        UsernamePasswordAuthenticationFilter.class)
                .formLogin(form -> form
                        .loginPage("/staff/login")
                        .loginProcessingUrl("/staff/login")
                        .successHandler((request, response, authentication) -> {
                            limiter.reset(loginKey(request));
                            response.setStatus(204);
                        })
                        .failureHandler((request, response, failure) ->
                                reject(response, json, HttpStatus.UNAUTHORIZED, "Usuário ou senha inválidos.")))
                .logout(logout -> logout
                        .logoutUrl("/staff/logout")
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) ->
                                reject(response, json, HttpStatus.UNAUTHORIZED, "Entre para acessar a fila."))
                        .accessDeniedHandler((request, response, failure) ->
                                reject(response, json, HttpStatus.FORBIDDEN, "Solicitação não autorizada.")))
                .build();
    }

    /**
     * Identifica as tentativas pelo IP e pelo usuário, normalizado da mesma forma que na autenticação.
     */
    private static String loginKey(HttpServletRequest request) {
        String username = request.getParameter(UsernamePasswordAuthenticationFilter.SPRING_SECURITY_FORM_USERNAME_KEY);
        String normalized = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        return request.getRemoteAddr() + " " + normalized.substring(0, Math.min(normalized.length(), 64));
    }

    /**
     * Escreve uma resposta de erro em JSON com o status e a mensagem informados.
     */
    static void reject(HttpServletResponse response, ObjectMapper json, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), ApiResponse.error(message));
    }
}
