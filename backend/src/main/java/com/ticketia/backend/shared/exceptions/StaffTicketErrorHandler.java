package com.ticketia.backend.shared.exceptions;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import com.ticketia.backend.modules.ticket.StaffTicketController;
import com.ticketia.backend.shared.dtos.ApiResponse;

/**
 * Converte os erros das rotas de atendimento para o formato padrão da API.
 */
@RestControllerAdvice(assignableTypes = StaffTicketController.class)
class StaffTicketErrorHandler {

    /**
     * Mantém o status e a mensagem definidos pelas regras de negócio.
     */
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiResponse<Void>> handleStatus(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(ApiResponse.error(error.getReason()));
    }

    /**
     * Responde 400 para corpo inválido, com mensagem específica para resposta ou encaminhamento.
     */
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiResponse<Void> handleInvalidBody(HttpServletRequest request) {
        return ApiResponse.error(request.getRequestURI().endsWith("/reply")
                ? "Informe uma resposta de até 4.000 caracteres."
                : "Informe um setor de destino válido.");
    }

    /**
     * Responde 400 quando um filtro ou o protocolo da URL tem formato inválido.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiResponse<Void> handleInvalidParameter() {
        return ApiResponse.error("Verifique os filtros ou o protocolo informado.");
    }
}
