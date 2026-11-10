package edu.lms.service;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Phase 2 resource-server security for learning-service (same pattern as user-service).
 *
 * Authentication: every /api/learning request must carry a Keycloak bearer token. The
 * signature is checked against the realm's JWKS; no password ever reaches this service.
 *
 * Authorization, in two layers:
 *   1. here, by role, before any controller runs (wrong role -> 403)
 *   2. in LearningService, by ownership: a teacher only sees/marks their own courses,
 *      a student only sees courses they are enrolled in (-> 403)
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // Stateless: no session, every request proves itself with its own token.
            // That is what lets learning-service run as several instances.
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable())

            .authorizeHttpRequests(auth -> auth
                // --- public ---
                .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers("/error").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/learning/whoami").permitAll()

                // --- role rules ---
                // only teachers (own course, checked in the service) and admins mark classes
                .requestMatchers(HttpMethod.PUT, "/api/learning/plan/items/**").hasAnyRole("TEACHER", "ADMIN")
                // course records are admin-only
                .requestMatchers("/api/learning/courses/**").hasRole("ADMIN")

                // --- everything else: any signed-in user (role-aware in the service) ---
                .anyRequest().authenticated()
            )

            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(new KeycloakRoleConverter()))
            );

        return http.build();
    }
}
