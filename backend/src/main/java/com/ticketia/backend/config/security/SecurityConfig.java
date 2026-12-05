package com.ticketia.backend.config.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) {
        var paths = PathPatternRequestMatcher.withDefaults();
        var createTicket = paths.matcher(HttpMethod.POST, "/tickets");
        var lookupTicket = paths.matcher(HttpMethod.POST, "/tickets/lookup");

        return http
                .csrf(csrf -> csrf.ignoringRequestMatchers(createTicket, lookupTicket))
                .authorizeHttpRequests(access -> access
                        .requestMatchers(createTicket, lookupTicket).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                .formLogin(Customizer.withDefaults())
                .build();
    }
}
