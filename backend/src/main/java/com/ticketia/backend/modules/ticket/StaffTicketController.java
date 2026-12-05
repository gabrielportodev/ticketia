package com.ticketia.backend.modules.ticket;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ticketia.backend.config.security.StaffAccess;
import com.ticketia.backend.modules.department.Department;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Detail;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Overview;
import com.ticketia.backend.modules.ticket.dtos.StaffTicketResponses.Summary;
import com.ticketia.backend.shared.dtos.ApiResponse;
import com.ticketia.backend.shared.dtos.ResponseMeta;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/staff/tickets")
@RequiredArgsConstructor
public class StaffTicketController {

    private final StaffTicketService tickets;

    @GetMapping
    ApiResponse<List<Summary>> list(Authentication authentication,
            @RequestParam(required = false) Department department,
            @RequestParam(required = false) TicketStatus status,
            @RequestParam(name = "triage_failed", required = false) Boolean triageFailed,
            @RequestParam(defaultValue = "1") int page) {
        var result = tickets.list(StaffAccess.from(authentication), department, status, triageFailed, page);
        var meta = ResponseMeta.builder().currentPage(page).perPage(result.getSize())
                .lastPage(result.getTotalPages()).total(result.getTotalElements()).build();
        return ApiResponse.success(result.getContent(), "Atendimentos consultados.", meta, null);
    }

    @GetMapping("/overview")
    ApiResponse<Overview> overview(Authentication authentication,
            @RequestParam(required = false) Department department) {
        return ApiResponse.success(tickets.overview(StaffAccess.from(authentication), department),
                "Indicadores de atendimento consultados.");
    }

    @GetMapping("/{protocol}")
    ApiResponse<Detail> detail(Authentication authentication, @PathVariable UUID protocol) {
        return ApiResponse.success(tickets.detail(StaffAccess.from(authentication), protocol), "Atendimento consultado.");
    }

    @PatchMapping("/{protocol}/routing")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void route(Authentication authentication, @PathVariable UUID protocol,
            @Valid @RequestBody RouteRequest request) {
        tickets.route(StaffAccess.from(authentication), protocol, request.department());
    }

    @PostMapping("/{protocol}/reprocess")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void reprocess(Authentication authentication, @PathVariable UUID protocol) {
        tickets.reprocess(StaffAccess.from(authentication), protocol);
    }

    @PostMapping("/{protocol}/reply")
    @ResponseStatus(HttpStatus.CREATED)
    void reply(Authentication authentication, @PathVariable UUID protocol,
            @Valid @RequestBody ReplyRequest request) {
        tickets.reply(StaffAccess.from(authentication), protocol, request.message());
    }

    record ReplyRequest(@NotBlank @Size(max = 4000) String message) {
    }

    record RouteRequest(@NotNull Department department) {
    }
}
