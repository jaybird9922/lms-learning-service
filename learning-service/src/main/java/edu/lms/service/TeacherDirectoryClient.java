package edu.lms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bearer token passed across services.
 *
 * Teacher display names belong to user-service (David). To show them, learning-service
 * calls GET /api/users/teachers on user-service, found by NAME through Eureka, and
 * attaches the SAME bearer token the user sent to learning-service. user-service then
 * verifies that token itself and applies its own rule (isAuthenticated()).
 *
 *   browser --token--> gateway --token--> learning-service --same token--> user-service
 *
 * If user-service is down or rejects the call, the names stored in learningdb are used,
 * so the Learning page still works (graceful degradation).
 */
@Component
public class TeacherDirectoryClient {

    private static final Logger log = LoggerFactory.getLogger(TeacherDirectoryClient.class);
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST =
            new ParameterizedTypeReference<>() { };

    private final RestClient http;

    public TeacherDirectoryClient(RestClient.Builder loadBalanced,
                                  @Value("${lms.user-service.url:http://user-service}") String baseUrl) {
        // clone(): never mutate the shared builder bean
        this.http = loadBalanced.clone().baseUrl(baseUrl).build();
    }

    /** username -> display name, e.g. janderson -> "Dr John Anderson". Empty map if user-service can't answer. */
    public Map<String, String> teacherNames(Caller caller) {
        try {
            log.info("-> user-service GET /api/users/teachers with the bearer token of {} ({})",
                    caller.username(), caller.role().name().toLowerCase(Locale.ROOT));
            List<Map<String, Object>> teachers = http.get()
                    .uri("/api/users/teachers")
                    .header("Authorization", caller.authorization())
                    .retrieve()
                    .body(LIST);
            Map<String, String> names = new HashMap<>();
            if (teachers != null) {
                for (Map<String, Object> t : teachers) {
                    Object u = t.get("username");
                    Object n = t.get("fullName");
                    if (u != null && n != null) {
                        names.put(u.toString(), n.toString());
                    }
                }
            }
            log.info("<- user-service answered: {} teachers", names.size());
            return names;
        } catch (Exception e) {
            log.warn("user-service unavailable ({}); using teacher names stored in learningdb", e.getMessage());
            return Map.of();
        }
    }
}
