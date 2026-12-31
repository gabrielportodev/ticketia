package com.ticketia.backend.config.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import com.ticketia.backend.modules.department.Department;

/**
 * Representa as permissões do atendente autenticado: usuário, setor e se faz parte da revisão.
 */
public record StaffAccess(String username, Department department, boolean reviewer) {

    static final String STAFF = "ROLE_STAFF";
    static final String REVIEWER = "ROLE_REVIEWER";
    static final String DEPARTMENT_PREFIX = "DEPARTMENT_";

    /**
     * Extrai o setor e o papel de revisor a partir das autoridades da autenticação do Spring Security.
     */
    public static StaffAccess from(Authentication authentication) {
        var authorities = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        var department = authorities.stream()
                .filter(authority -> authority.startsWith(DEPARTMENT_PREFIX))
                .map(authority -> Department.valueOf(authority.substring(DEPARTMENT_PREFIX.length())))
                .findFirst().orElse(null);
        return new StaffAccess(authentication.getName(), department, authorities.contains(REVIEWER));
    }

    /**
     * Indica se o atendente pode acessar um chamado do setor informado; revisores acessam todos.
     */
    public boolean canAccess(String ticketDepartment) {
        return reviewer || (department != null && department.name().equals(ticketDepartment));
    }
}
