package edu.lms.service;

/**
 * Who is calling, built by CallerResolver from the verified Keycloak JWT.
 *
 * @param authorization "Bearer <token>": the caller's own token, forwarded unchanged
 *                      when learning-service calls another service (e.g. user-service)
 */
public record Caller(String username, Role role, String authorization) {
}
