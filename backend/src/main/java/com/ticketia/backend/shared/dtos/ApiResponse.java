package com.ticketia.backend.shared.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Formato padrão das respostas da API; campos nulos são omitidos do JSON.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiResponse<T> {

    private boolean success;
    private String message;
    private T data;
    private ResponseMeta meta;
    private Long total;

    /**
     * Cria uma resposta de sucesso sem dados de paginação.
     */
    public static <T> ApiResponse<T> success(T data, String message) {
        return success(data, message, null, null);
    }

    /**
     * Cria uma resposta de sucesso com metadados de paginação e total opcionais.
     */
    public static <T> ApiResponse<T> success(T data, String message, ResponseMeta meta, Long total) {
        return ApiResponse.<T>builder()
                .success(true)
                .message(message)
                .data(data)
                .meta(meta)
                .total(total)
                .build();
    }

    /**
     * Cria uma resposta de erro contendo apenas a mensagem.
     */
    public static <T> ApiResponse<T> error(String message) {
        return ApiResponse.<T>builder()
                .success(false)
                .message(message)
                .build();
    }
}
