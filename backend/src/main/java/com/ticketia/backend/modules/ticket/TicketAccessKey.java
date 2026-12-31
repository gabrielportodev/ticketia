package com.ticketia.backend.modules.ticket;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Gera a chave de consulta do cliente e o hash que é gravado no banco no lugar dela.
 */
final class TicketAccessKey {

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Impede a criação de instâncias, pois a classe só tem métodos estáticos.
     */
    private TicketAccessKey() {
    }

    /**
     * Gera uma chave aleatória de 32 bytes em Base64 seguro para URL, com 43 caracteres.
     */
    static String generate() {
        var bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Calcula o SHA-256 da chave em hexadecimal, para que o valor original nunca seja armazenado.
     */
    static String hash(String key) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(key.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
