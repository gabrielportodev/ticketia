package com.ticketia.backend.shared.exceptions;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import org.springframework.web.server.ResponseStatusException;

import com.ticketia.backend.modules.ticket.TicketController;
import com.ticketia.backend.modules.ticket.dtos.TicketLookup;
import com.ticketia.backend.shared.dtos.ApiResponse;

/**
 * Converte os erros das rotas públicas de chamados para o formato padrão da API.
 */
@RestControllerAdvice(assignableTypes = TicketController.class)
public class TicketErrorHandler {

    /**
     * Responde 400 para campos inválidos, com mensagem específica para consulta ou abertura.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleInvalidMessage(MethodArgumentNotValidException error) {
        if (error.getBindingResult().getTarget() instanceof TicketLookup.Request) {
            return ApiResponse.error("Informe um protocolo e uma chave de consulta válidos.");
        }
        return ApiResponse.error("Informe uma mensagem de até 4.000 caracteres.");
    }

    /**
     * Mantém o status e a mensagem definidos pelas regras de negócio, sem permitir cache.
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleStatus(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(ApiResponse.error(error.getReason()));
    }

    /**
     * Responde 400 quando o corpo da requisição não é um JSON válido.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleUnreadableBody() {
        return ApiResponse.error("Envie um corpo JSON válido.");
    }
}
