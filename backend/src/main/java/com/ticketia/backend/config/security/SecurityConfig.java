package com.ticketia.backend.config.security;

import java.time.Clock;
import java.time.Duration;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import tools.jackson.databind.ObjectMapper;

/**
 * Define a segurança das rotas que não pertencem à área de atendentes.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {

    /**
     * Libera a abertura e a consulta de chamados e o health check; qualquer outra rota exige autenticação.
     * As duas rotas públicas de chamados dispensam o CSRF e têm um limite por minuto para cada IP.
     */
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper json,
            @Value("${ticketia.limits.tickets-per-minute}") int ticketsPerMinute,
            @Value("${ticketia.limits.lookups-per-minute}") int lookupsPerMinute) {
        var paths = PathPatternRequestMatcher.withDefaults();
        var createTicket = paths.matcher(HttpMethod.POST, "/tickets");
        var lookupTicket = paths.matcher(HttpMethod.POST, "/tickets/lookup");

        return http
                .csrf(csrf -> csrf.ignoringRequestMatchers(createTicket, lookupTicket))
                .authorizeHttpRequests(access -> access
                        .requestMatchers(createTicket, lookupTicket).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(limitPerMinute(createTicket, ticketsPerMinute, json),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(limitPerMinute(lookupTicket, lookupsPerMinute, json),
                        UsernamePasswordAuthenticationFilter.class)
                .httpBasic(Customizer.withDefaults())
                .formLogin(Customizer.withDefaults())
                .build();
    }

    /**
     * Cria o filtro que limita as requisições por minuto de cada IP em uma rota.
     */
    private RequestLimitFilter limitPerMinute(RequestMatcher route, int limit, ObjectMapper json) {
        var limiter = new RequestLimiter(limit, Duration.ofMinutes(1), Clock.systemUTC());
        return new RequestLimitFilter(route, limiter, HttpServletRequest::getRemoteAddr, json,
                "Muitas solicitações em pouco tempo. Aguarde um minuto e tente novamente.");
    }
}
