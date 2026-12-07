package com.learninghub.stress;

import io.gatling.javaapi.core.FeederBuilder;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

/**
 * Stress test for schedule-service and payment-service, entirely through the gateway.
 * Phase 3: every request it sends becomes a trace in Zipkin (gateway -> service -> other
 * services), so running this test is what fills Zipkin with traces to look at.
 *
 * Students log in to Keycloak through the gateway, keep the access token, then for
 * DURATION_SECONDS keep opening their week timetable, today's classes, the payment summary
 * and their unpaid invoices. Admins (a smaller group) open the school-wide timetable,
 * every class slot and every invoice. Each call sends "Authorization: Bearer <token>".
 *
 * Settings (environment variables): BASE_URL, USERS, RAMP_SECONDS, DURATION_SECONDS.
 */
public class LearningHubSimulation extends Simulation {

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    // inside docker compose the gateway is gateway-service:8090; from the host it is localhost:8080
    private final String baseUrl = env("BASE_URL", "http://localhost:8080");
    private final int users = Integer.parseInt(env("USERS", "50"));
    private final int rampSeconds = Integer.parseInt(env("RAMP_SECONDS", "20"));
    private final int durationSeconds = Integer.parseInt(env("DURATION_SECONDS", "60"));

    private final HttpProtocolBuilder httpProtocol = http
            .baseUrl(baseUrl)
            .acceptHeader("application/json")
            .userAgentHeader("Gatling - LearningHub stress test");

    // seeded team realm users (keycloak/realm-export.json)
    private final FeederBuilder<Object> students = listFeeder(List.of(
            Map.<String, Object>of("username", "student1"),
            Map.<String, Object>of("username", "ajohnson"),
            Map.<String, Object>of("username", "lbrown"),
            Map.<String, Object>of("username", "mdavis"),
            Map.<String, Object>of("username", "nwilson")
    )).circular();

    private static io.gatling.javaapi.core.ChainBuilder login(String password) {
        return exec(http("Keycloak login (through gateway)")
                .post("/auth/realms/learninghub/protocol/openid-connect/token")
                .formParam("grant_type", "password")
                .formParam("client_id", "learninghub-frontend")
                .formParam("username", "#{username}")
                .formParam("password", password)
                .check(status().is(200), jsonPath("$.access_token").saveAs("token")));
    }

    private static io.gatling.javaapi.core.ChainBuilder get(String name, String path) {
        return exec(http(name).get(path)
                        .header("Authorization", "Bearer #{token}")
                        .check(status().is(200)))
                .pause(Duration.ofMillis(200), Duration.ofMillis(800));
    }

    private final ScenarioBuilder student = scenario("Student: schedule, payments and learning")
            .feed(students)
            .exec(login("student123"))
            .during(Duration.ofSeconds(durationSeconds)).on(
                    get("GET /api/schedule/week", "/api/schedule/week")
                    .exec(get("GET /api/schedule/today", "/api/schedule/today"))
                    .exec(get("GET /api/payments/summary", "/api/payments/summary"))
                    .exec(get("GET /api/payments/upcoming", "/api/payments/upcoming"))
                    // learning-service (Jay): each call fans out to enrollment- and schedule-service,
                    // so one Zipkin trace shows gateway -> learning -> enrollment + schedule
                    .exec(get("GET /api/learning/overview", "/api/learning/overview"))
                    .exec(get("GET /api/learning/classes", "/api/learning/classes")));

    private final ScenarioBuilder admin = scenario("Admin: whole school")
            .exec(session -> session.set("username", "admin1"))
            .exec(login("admin123"))
            .during(Duration.ofSeconds(durationSeconds)).on(
                    get("GET /api/schedule/week (admin)", "/api/schedule/week")
                    .exec(get("GET /api/schedule/sessions", "/api/schedule/sessions"))
                    .exec(get("GET /api/payments/invoices", "/api/payments/invoices"))
                    .exec(get("GET /api/learning/classes (admin)", "/api/learning/classes")));

    {
        int admins = Math.max(1, users / 10);
        setUp(
                student.injectOpen(rampUsers(users).during(Duration.ofSeconds(rampSeconds))),
                admin.injectOpen(rampUsers(admins).during(Duration.ofSeconds(rampSeconds))))
                .protocols(httpProtocol)
                .assertions(
                        global().successfulRequests().percent().gt(95.0),   // resilience: errors stay rare
                        global().responseTime().percentile3().lt(2000));    // 95th percentile under 2 s
    }
}
