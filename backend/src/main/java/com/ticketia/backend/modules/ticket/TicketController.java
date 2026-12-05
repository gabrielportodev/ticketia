package com.ticketia.backend.modules.ticket;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ticketia.backend.modules.ticket.dtos.CreateTicketRequest;
import com.ticketia.backend.modules.ticket.dtos.CreateTicketResponse;
import com.ticketia.backend.modules.ticket.dtos.TicketLookup;
import com.ticketia.backend.shared.dtos.ApiResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/tickets")
@RequiredArgsConstructor
public class TicketController {

    private final TicketService ticketService;

    @PostMapping
    public ResponseEntity<ApiResponse<CreateTicketResponse>> create(
            @Valid @RequestBody CreateTicketRequest request) {
        CreateTicketResponse ticket = ticketService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(ticket, "Atendimento registrado."));
    }

    @PostMapping("/lookup")
    public ResponseEntity<ApiResponse<TicketLookup.Result>> lookup(@Valid @RequestBody TicketLookup.Request request) {
        var result = ticketService.lookup(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(result, "Atendimento consultado."));
    }
}
