package com.ticketia.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Ponto de entrada da API do TicketIA.
 */
@SpringBootApplication
public class BackendApplication {

	/**
	 * Inicia a aplicação Spring Boot com os argumentos recebidos da linha de comando.
	 */
	public static void main(String[] args) {
		SpringApplication.run(BackendApplication.class, args);
	}

}
