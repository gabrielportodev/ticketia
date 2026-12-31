package com.ticketia.backend.config.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ticketia.backend.modules.department.Department;
import com.ticketia.backend.shared.dtos.ApiResponse;

/**
 * Expõe os dados de sessão usados pelo portal dos atendentes.
 */
@RestController
@RequestMapping("/staff")
class StaffSessionController {

    /**
     * Retorna o nome do cabeçalho e o token CSRF que o cliente deve enviar nas requisições de escrita.
     */
    @GetMapping("/csrf")
    ApiResponse<CsrfResponse> csrf(CsrfToken csrf) {
        return ApiResponse.success(new CsrfResponse(csrf.getHeaderName(), csrf.getToken()), "Token de segurança.");
    }

    /**
     * Retorna o usuário, o setor e o papel do atendente autenticado.
     */
    @GetMapping("/session")
    ApiResponse<SessionResponse> session(Authentication authentication) {
        var access = StaffAccess.from(authentication);
        return ApiResponse.success(new SessionResponse(access.username(), access.department(), access.reviewer()),
                "Sessão do atendente.");
    }

    /**
     * Resposta com o cabeçalho e o valor do token CSRF.
     */
    record CsrfResponse(String header, String token) {
    }

    /**
     * Resposta com a identificação e as permissões do atendente.
     */
    record SessionResponse(String username, Department department, boolean reviewer) {
    }
}
