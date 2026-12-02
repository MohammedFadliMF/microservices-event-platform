package com.net.gatewayservice.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtGrantedAuthoritiesConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.util.Arrays;
import java.util.stream.Stream;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
        private JwtAuthConverter jwtAuthConverter;

        public SecurityConfig(JwtAuthConverter jwtAuthConverter) {
                this.jwtAuthConverter = jwtAuthConverter;
        }

        private String[] servicePaths(String serviceName, String... suffixes) {
                String lower = "/" + serviceName.toLowerCase();
                String upper = "/" + serviceName.toUpperCase();
                return Arrays.stream(suffixes)
                        .flatMap(suffix -> Stream.of(lower + suffix, upper + suffix))
                        .toArray(String[]::new);
        }

        @Bean
        public SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http) {
                http
                        .csrf(csrf -> csrf.disable())
                        .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                        .authorizeExchange(exchanges -> exchanges
                                // ==================== PREFLIGHT CORS ====================
                                .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                                // ==================== ENDPOINTS PUBLICS ====================
                                // Actuator
                                .pathMatchers("/actuator/health", "/actuator/health/**", "/actuator/info")
                                .permitAll()

                                // Swagger
                                .pathMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**", "/*/v3/api-docs/**")
                                .permitAll()

                                // ==================== INTERNAL ENDPOINTS BLOCKED ====================
                                .pathMatchers(servicePaths("event-service", "/api/internal/**"))
                                .denyAll()

                                // ==================== EVENT SERVICE - SECURED (spécifiques avant /**) ====================
                                // My Events (ORGANIZER only)
                                .pathMatchers(HttpMethod.GET, servicePaths("event-service", "/api/events/my-events"))
                                .hasAuthority("ORGANIZER")

                                // Ticket Types (public GET, secured POST/PUT/PATCH)
                                .pathMatchers(HttpMethod.GET, servicePaths("event-service", "/api/events/*/ticket-types"))
                                .permitAll()

                                .pathMatchers(HttpMethod.POST, servicePaths("event-service", "/api/events/*/ticket-types"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                .pathMatchers(HttpMethod.PUT, servicePaths("event-service", "/api/events/*/ticket-types/**"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                .pathMatchers(HttpMethod.PATCH, servicePaths("event-service", "/api/events/*/ticket-types/*/deactivate"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                // ==================== EVENT SERVICE - PUBLIC ====================
                                // GET Events (public)
                                .pathMatchers(HttpMethod.GET, servicePaths("event-service", "/api/events", "/api/events/**"))
                                .permitAll()

                                // POST Search Events (public)
                                .pathMatchers(HttpMethod.POST, servicePaths("event-service", "/api/events/search"))
                                .permitAll()

                                // GET Categories (public)
                                .pathMatchers(HttpMethod.GET, servicePaths("event-service", "/api/categories", "/api/categories/**"))
                                .permitAll()

                                // ==================== EVENT SERVICE - SECURED ====================
                                // Create/Update/Delete Events (ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.POST, servicePaths("event-service", "/api/events"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                .pathMatchers(HttpMethod.PUT, servicePaths("event-service", "/api/events/**"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                .pathMatchers(HttpMethod.DELETE, servicePaths("event-service", "/api/events/**"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                .pathMatchers(HttpMethod.PATCH, servicePaths("event-service", "/api/events/*/tickets"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                // Categories (ADMIN only for create/update/delete)
                                .pathMatchers(HttpMethod.POST, servicePaths("event-service", "/api/categories"))
                                .hasAuthority("ADMIN")

                                .pathMatchers(HttpMethod.PUT, servicePaths("event-service", "/api/categories/**"))
                                .hasAuthority("ADMIN")

                                .pathMatchers(HttpMethod.DELETE, servicePaths("event-service", "/api/categories/**"))
                                .hasAuthority("ADMIN")

                                // ==================== TICKET SERVICE ====================
                                // Create reservation (USER, ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.POST, servicePaths("ticket-service", "/api/reservations"))
                                .hasAnyAuthority("USER", "ORGANIZER", "ADMIN")

                                // My reservations (USER, ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.GET, servicePaths("ticket-service", "/api/reservations/my-reservations"))
                                .hasAnyAuthority("USER", "ORGANIZER", "ADMIN")

                                // Event reservations (ORGANIZER, ADMIN) - avant /api/reservations/**
                                .pathMatchers(HttpMethod.GET, servicePaths("ticket-service", "/api/reservations/event/*"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                // Get reservation by ID (USER, ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.GET, servicePaths("ticket-service", "/api/reservations/**"))
                                .hasAnyAuthority("USER", "ORGANIZER", "ADMIN")

                                // Confirm reservation (ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.PATCH, servicePaths("ticket-service", "/api/reservations/*/confirm"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                // Cancel reservation (USER, ADMIN)
                                .pathMatchers(HttpMethod.PATCH, servicePaths("ticket-service", "/api/reservations/*/cancel"))
                                .hasAnyAuthority("USER", "ADMIN")

                                // QR Code validation (USER, ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.GET, servicePaths("ticket-service", "/api/qr/validate"))
                                .hasAnyAuthority("USER", "ORGANIZER", "ADMIN")

                                // QR Code scan (ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.POST, servicePaths("ticket-service", "/api/qr/scan"))
                                .hasAnyAuthority("ORGANIZER", "ADMIN")

                                // ==================== PAYMENT SERVICE ====================
                                // Process payment (USER, ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.POST, servicePaths("payment-service", "/api/payments/process"))
                                .hasAnyAuthority("USER", "ORGANIZER", "ADMIN")

                                // Refund payment (ADMIN, ORGANIZER)
                                .pathMatchers(HttpMethod.POST, servicePaths("payment-service", "/api/payments/*/refund"))
                                .hasAnyAuthority("ADMIN", "ORGANIZER")

                                // Get payment by reservation (USER, ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.GET, servicePaths("payment-service", "/api/payments/reservation/*"))
                                .hasAnyAuthority("USER", "ORGANIZER", "ADMIN")

                                // Get payment by ID (USER, ORGANIZER, ADMIN)
                                .pathMatchers(HttpMethod.GET, servicePaths("payment-service", "/api/payments/*"))
                                .hasAnyAuthority("USER", "ORGANIZER", "ADMIN")

                                // Get all payments (ADMIN only)
                                .pathMatchers(HttpMethod.GET, servicePaths("payment-service", "/api/payments"))
                                .hasAuthority("ADMIN")

                                // ==================== DEFAULT ====================
                                // Tous les autres endpoints nécessitent une authentification
                                .anyExchange().authenticated()
                        )
                        .oauth2ResourceServer(oauth2 -> oauth2
                                .jwt(jwt -> jwt.jwtAuthenticationConverter(
                                        new ReactiveJwtAuthenticationConverterAdapter(jwtAuthConverter)
                                ))
                        );

                return http.build();
        }

        @Bean
        public CorsConfigurationSource corsConfigurationSource() {
                CorsConfiguration corsConfig = new CorsConfiguration();
                corsConfig.setAllowedOriginPatterns(Arrays.asList("*"));
                corsConfig.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                corsConfig.setAllowedHeaders(Arrays.asList("*"));
                corsConfig.setExposedHeaders(Arrays.asList("*"));
                UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                source.registerCorsConfiguration("/**", corsConfig);
                return source;
        }

}
