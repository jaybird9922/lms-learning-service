package edu.lms.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Phase 2: who is calling now comes ONLY from the verified Keycloak JWT.
 *
 *   username  = preferred_username claim
 *   role      = realm role (realm_access.roles), mapped to ROLE_* by KeycloakRoleConverter
 *   authorization = "Bearer <the same token>", forwarded when this service calls another one
 *
 * The Phase 1 X-User / X-Role headers are ignored; sending them changes nothing.
 * Nothing else in the service changed: it still receives a Caller.
 */
@Component
public class CallerResolver {

    public Caller resolve(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken jwt)) {
            // SecurityConfig already rejects these with 401; this is a safety net.
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bearer token required");
        }
        Set<String> roles = jwt.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());

        // A user with several roles gets the strongest one.
        Role role;
        if (roles.contains("ROLE_ADMIN")) {
            role = Role.ADMIN;
        } else if (roles.contains("ROLE_TEACHER")) {
            role = Role.TEACHER;
        } else if (roles.contains("ROLE_STUDENT")) {
            role = Role.STUDENT;
        } else {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Token has no LearningHub role");
        }

        String username = jwt.getToken().getClaimAsString("preferred_username");
        return new Caller(username, role, "Bearer " + jwt.getToken().getTokenValue());
    }
}
