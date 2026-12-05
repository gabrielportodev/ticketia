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

@RestControllerAdvice(assignableTypes = TicketController.class)
public class TicketErrorHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleInvalidMessage(MethodArgumentNotValidException error) {
        if (error.getBindingResult().getTarget() instanceof TicketLookup.Request) {
            return ApiResponse.error("Informe um protocolo e uma chave de consulta válidos.");
        }
        return ApiResponse.error("A mensagem é obrigatória.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleStatus(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(ApiResponse.error(error.getReason()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleUnreadableBody() {
        return ApiResponse.error("Envie um corpo JSON válido.");
    }
}
