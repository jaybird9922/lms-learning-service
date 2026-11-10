package lms;

import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.time.Duration;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

/**
 * Load test for learning-service (Jay), driven entirely through the gateway.
 * Same structure and pass/fail thresholds as UserServiceSimulation (David).
 *
 * Each virtual user is a student who:
 *   1. logs in once at /auth and gets a JWT from Keycloak
 *   2. reuses that token to open the Learning page over and over:
 *        GET /api/learning/overview
 *        GET /api/learning/classes          (learning-service -> user-service, token forwarded)
 *        GET /api/learning/plan/ap-precalc  (learning-service -> user-service, token forwarded)
 *
 * So the test loads the whole chain: gateway -> Eureka -> learning-service -> Eureka -> user-service.
 *
 * Run it:
 *     docker compose --profile load run --rm gatling
 *     docker compose --profile load run --rm gatling -Dusers=200 -Dduration=90
 *
 * Scale, then run again and compare the two reports:
 *     docker compose up -d --scale learning-service=3
 *
 * Resilience: while it runs, stop one instance:
 *     docker stop lms-learning-service-learning-service-2
 *
 * Report: gatling/target/gatling/<run>/index.html
 */
public class LearningServiceSimulation extends Simulation {

    private static final String GATEWAY =
            System.getProperty("gateway", "http://gateway-service:8080");

    private static final int USERS    = Integer.getInteger("users", 60);
    private static final int RAMP     = Integer.getInteger("ramp", 30);
    private static final int DURATION = Integer.getInteger("duration", 60);

    private final HttpProtocolBuilder httpProtocol = http
            .baseUrl(GATEWAY)
            .acceptHeader("application/json")
            .userAgentHeader("Gatling/LearningHub-Phase2-learning");

    private final ScenarioBuilder scn = scenario("Student opens the Learning page")

            .exec(http("POST /auth - login")
                    .post("/auth/realms/learninghub/protocol/openid-connect/token")
                    .formParam("grant_type", "password")
                    .formParam("client_id", "learninghub-spa")
                    .formParam("username", "student1")
                    .formParam("password", "student123")
                    .check(status().is(200))
                    .check(jsonPath("$.access_token").saveAs("token")))

            .pause(Duration.ofMillis(200))

            .repeat(10).on(
                    exec(http("GET /api/learning/overview")
                            .get("/api/learning/overview")
                            .header("Authorization", "Bearer #{token}")
                            .check(status().is(200))
                            .check(jsonPath("$.role").is("student")))

                    .pause(Duration.ofMillis(100))

                    .exec(http("GET /api/learning/classes")
                            .get("/api/learning/classes")
                            .header("Authorization", "Bearer #{token}")
                            .check(status().is(200))
                            .check(jsonPath("$[0].id").exists()))

                    .pause(Duration.ofMillis(100))

                    .exec(http("GET /api/learning/plan/ap-precalc")
                            .get("/api/learning/plan/ap-precalc")
                            .header("Authorization", "Bearer #{token}")
                            .check(status().is(200))
                            .check(jsonPath("$.items[0].id").exists()))

                    .pause(Duration.ofMillis(100))
            );

    {
        setUp(
                scn.injectOpen(
                        rampUsers(10).during(Duration.ofSeconds(5)),          // warm-up
                        rampUsers(USERS).during(Duration.ofSeconds(RAMP)),
                        constantUsersPerSec(USERS / 10.0).during(Duration.ofSeconds(DURATION))
                )
        )
        .protocols(httpProtocol)
        .assertions(
                global().failedRequests().percent().lt(1.0),          // resilience
                global().responseTime().percentile3().lt(1500),       // p95 (scalability)
                global().responseTime().mean().lt(500)
        );
    }
}
