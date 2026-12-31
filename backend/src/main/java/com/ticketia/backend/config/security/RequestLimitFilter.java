package com.ticketia.backend.config.security;

import java.io.IOException;
import java.util.function.Function;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

/**
 * Recusa com 429 as requisições de uma rota que passarem do limite da sua chave.
 * Não é um bean, para que o Spring Boot não o aplique fora da cadeia de segurança.
 */
@RequiredArgsConstructor
class RequestLimitFilter extends OncePerRequestFilter {

    private final RequestMatcher route;
    private final RequestLimiter limiter;
    private final Function<HttpServletRequest, String> key;
    private final ObjectMapper json;
    private final String message;

    /**
     * Ignora as requisições de outras rotas.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !route.matches(request);
    }

    /**
     * Segue a cadeia se houver saldo; caso contrário, informa a espera no cabeçalho Retry-After.
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var wait = limiter.acquire(key.apply(request));
        if (wait.isZero()) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(wait.toSeconds() + 1));
        StaffSecurity.reject(response, json, HttpStatus.TOO_MANY_REQUESTS, message);
    }
}
