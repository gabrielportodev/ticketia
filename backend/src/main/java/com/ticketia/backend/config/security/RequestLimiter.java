package com.ticketia.backend.config.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Conta em memória as requisições de cada chave em janelas de tempo fixas.
 * Os contadores valem para uma instância da API e se perdem quando ela reinicia.
 */
class RequestLimiter {

    private static final int MAX_KEYS = 10_000;

    private final int limit;
    private final Duration window;
    private final Clock clock;
    private final Map<String, Usage> usages = new LinkedHashMap<>();

    /**
     * Define quantas requisições cada chave pode fazer por janela.
     */
    RequestLimiter(int limit, Duration window, Clock clock) {
        this.limit = limit;
        this.window = window;
        this.clock = clock;
    }

    /**
     * Contabiliza uma requisição e retorna zero se ela for permitida ou a espera até a próxima janela.
     * Ao passar do máximo de chaves, descarta a janela mais antiga para limitar o uso de memória.
     */
    synchronized Duration acquire(String key) {
        var now = clock.instant();
        var usage = usages.get(key);
        if (usage == null || !now.isBefore(usage.expiresAt())) {
            usages.remove(key);
            if (usages.size() >= MAX_KEYS) {
                usages.remove(usages.keySet().iterator().next());
            }
            usage = new Usage(0, now.plus(window));
        }
        if (usage.count() >= limit) {
            return Duration.between(now, usage.expiresAt());
        }
        usages.put(key, new Usage(usage.count() + 1, usage.expiresAt()));
        return Duration.ZERO;
    }

    /**
     * Esquece as requisições já contabilizadas para a chave.
     */
    synchronized void reset(String key) {
        usages.remove(key);
    }

    /**
     * Requisições feitas na janela atual e o momento em que ela termina.
     */
    private record Usage(int count, Instant expiresAt) {
    }
}
