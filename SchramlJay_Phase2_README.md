# LearningHub — learning-service

**Jay Schraml · Phase 2: Security**

The *Course progress & lesson plans* service of LearningHub (the Learning page),
now behind a gateway with Keycloak authentication, role- and ownership-based
authorization, service discovery through Eureka, a real service-to-service call
that forwards the user's bearer token, and a Gatling load test.

The Phase 2 platform (gateway, Eureka, Keycloak realm, Mailpit, Gatling setup)
and user-service (registration, password reminder) are David Coulter's, from
the team skeleton [David-Coulter/lms-skeleton](https://github.com/David-Coulter/lms-skeleton),
so every service in the team is secured the same way. learning-service plugs into it.

---

## What runs

Eight containers on one Docker network. **The only port the outside world needs is 8080.**

| | Port | Role |
|---|---|---|
| `gateway-service` | **8080** | Single origin. `/auth/**` → Keycloak, `/api/learning/**` → `lb://learning-service`, `/api/users/**` → `lb://user-service` |
| `learning-service` | *(internal, 8105)* | **Mine.** Overview tiles, courses with progress, lesson plans, mark a class complete |
| `user-service` | *(internal, 8101)* | David's. Profiles, teacher names, registration, password reminder |
| `keycloak` | *(internal)* | Identity provider. Realm `learninghub`, roles admin / teacher / student |
| `discovery-service` | 8761 | Eureka registry |
| `config-service` | 8888 | Spring Cloud Config, dev / prod profiles |
| `postgres` | 5433 | One database per service (`learningdb`, `userdb`, …) plus Keycloak's |
| `mailpit` | 8025 | Fake SMTP: password-reset mail lands here |

learning-service and user-service publish no host port on purpose: everything
reaches them through the gateway, and a service without a fixed host port can be scaled.

---

## Deploy and run

**Prerequisites:** Docker Desktop. Java and Maven build inside the containers.

    git clone https://github.com/jaybird9922/lms-learning-service.git
    cd lms-learning-service
    git checkout phase2          # if Phase 2 is not merged into main yet
    docker compose up --build

First run takes several minutes (Maven dependencies plus the Keycloak image).
Keycloak needs about 40 s on first boot to import the realm. The stack is ready when
http://localhost:8761 lists `GATEWAY-SERVICE`, `LEARNING-SERVICE` and `USER-SERVICE`.

Reset everything (fresh seed data and a fresh realm): `docker compose down -v`.

### Verify it came up

    TOKEN=$(curl -s -X POST \
      'http://localhost:8080/auth/realms/learninghub/protocol/openid-connect/token' \
      -d grant_type=password -d client_id=learninghub-spa \
      -d username=student1 -d password=student123 \
      | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])')

    curl -s -o /dev/null -w "classes:  %{http_code}\n" -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/learning/classes
    curl -s -o /dev/null -w "courses:  %{http_code}\n" -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/learning/courses
    curl -s -o /dev/null -w "no token: %{http_code}\n" http://localhost:8080/api/learning/classes

Expect **200 / 403 / 401**: authentication and authorization working end to end.

### Test accounts

| Username | Password | Role | In learning-service |
|---|---|---|---|
| `student1` | `student123` | student | Enrolled in 5 courses |
| `gadams` | `student123` | student | Enrolled in none |
| `janderson` | `teacher123` | teacher | Teaches AP Pre Calculus, AP Calc AB, AP Calc BC |
| `ppatel` | `teacher123` | teacher | Teaches AP Chemistry (used for the "not your course" 403) |
| `admin1` | `admin123` | admin | Sees everything |

Keycloak console: http://localhost:8080/auth/admin (`admin` / `admin`).

---

## The four security features

### 1. Authentication

Keycloak issues a signed JWT (password grant) at
`/auth/realms/learninghub/protocol/openid-connect/token`, through the gateway.
learning-service is an OAuth2 **resource server**: it verifies the token's signature
against the realm's public keys (JWKS), its expiry and its issuer. No token or a bad
token → **401**. It never sees a password.

Who the caller is now comes **only** from the token: `preferred_username` and the realm
role. The Phase 1 stand-in headers `X-User` / `X-Role` are ignored (Postman folder 0 proves it).

Code: `SecurityConfig.java`, `KeycloakRoleConverter.java` (same class as user-service),
`CallerResolver.java`. Config: `spring.security.oauth2.resourceserver.jwt.*` in `application.yml`.

### 2. Authorization

Two layers:

| Layer | Rule | Broken → |
|---|---|---|
| `SecurityConfig` (before any controller) | `PUT /api/learning/plan/items/**` needs teacher or admin | 403 |
| `SecurityConfig` | `/api/learning/courses/**` needs admin | 403 |
| `LearningService` (ownership) | student: only enrolled courses; teacher: only own courses, only marks own classes | 403 / filtered |

Same URL, different token, different answer: `GET /api/learning/classes` returns 5
enrolled courses for `student1`, janderson's 3 for `janderson`, all 7 for `admin1`.

### 3. User registration (user-service)

`POST /api/users/register`: public (you cannot hold a token before you have an
account). Creates the Keycloak account and the profile; **the role is forced to student
server-side**. The new account can log in immediately and call learning-service:
`/overview` answers with student tiles, `/classes` is empty until they enrol.

### 4. Password reminder (user-service)

`POST /api/users/password-reminder`: public. Keycloak sends its reset-password email,
which lands in Mailpit at http://localhost:8025. Returns 202 whether or not the account
exists, so the endpoint cannot be used to guess usernames.

---

## Bearer token across services

Teacher display names belong to user-service. When learning-service builds
`/classes` or `/plan/{courseId}`, it calls user-service and forwards **the same bearer
token** the user sent:

    browser ──token──► gateway ──token──► learning-service ──same token──► user-service
                                                    (lb://, Eureka)

- `TeacherDirectoryClient.java` attaches `Authorization: Bearer <caller's token>` to
  `GET http://user-service/api/users/teachers`.
- user-service verifies the token **itself** and applies its own rule (`isAuthenticated()`).
  Without a token it answers 401 (Postman folder 5, first request), so the call only works
  because the token was forwarded.
- Proof: the response header `X-Teacher-Names-From: user-service`, and the log line

      docker compose logs learning-service | grep "bearer token of"
      -> user-service GET /api/users/teachers with the bearer token of student1 (student)

- If user-service is down, learning-service uses the names stored in learningdb and the
  header says so: the page still works (graceful degradation).

The gateway passes the header through untouched and does not validate tokens; every
service validates for itself, so a request that bypassed the gateway would still be rejected.

---

## Service discovery

- `discovery-service` is a Netflix Eureka registry on 8761. learning-service, user-service and
  the gateway register under their `spring.application.name`.
- The gateway routes `/api/learning/**` to `lb://learning-service`: it asks Eureka for live
  instances and load-balances across them.
- learning-service calls `http://user-service` through a `@LoadBalanced` `RestClient`
  (`HttpClientConfig.java`): a **name**, not a host and port.

Scale:

    docker compose up -d --scale learning-service=3

Eureka then lists three `LEARNING-SERVICE` instances and the gateway spreads traffic across
them. No configuration changed anywhere.

---

## Stress test (scalability and resilience)

Gatling, run inside the compose network, so nothing is needed on the host:

    docker compose --profile load run --rm gatling
    docker compose --profile load run --rm gatling -Dusers=200 -Dduration=90

Simulation: `gatling/src/test/java/lms/LearningServiceSimulation.java`. Each virtual student
logs in once, then opens the Learning page 10 times (`/overview`, `/classes`, `/plan/ap-precalc`),
so the whole chain is loaded: gateway → learning-service → user-service, with the token forwarded.
The run **fails** unless < 1% of requests fail, p95 < 1500 ms and mean < 500 ms.
(David's user-service test is still there: `-Dgatling.simulationClass=lms.UserServiceSimulation`.)

Report: `gatling/target/gatling/<run>/index.html`.

**Scalability:** run once with 1 instance, then `--scale learning-service=3` and run again
with the same load; compare the two reports.

**Resilience:** during a run, stop one instance (`docker ps` shows the names):

    docker stop lms-learning-service-learning-service-2

Eureka drops it and the gateway stops routing to it. Stateless services mean any instance
can answer any request.

### Results

Measured 2026-12-07 on one laptop (Docker Desktop, Windows), `-Dusers=200 -Dduration=60`:
1,410 virtual students, 43,710 requests per run.

**Scalability**

| | 1 instance (3 runs) | 3 instances |
|---|---|---|
| Requests | 43,710 | 43,710 |
| Failed | 0 | 0 |
| Throughput | 441.5 req/s | 441.5 req/s |
| Mean response | 15–17 ms | 17 ms |
| 95th percentile | 19–34 ms | 26 ms |
| Assertions | pass | pass |

Throughput is identical by design: the test injects users at a fixed rate, so it measures how
the system copes with that load, not its maximum. At this load one instance already answers in
milliseconds, so three instances do not make it faster on a single laptop (all containers share
its CPU); they add capacity and redundancy, which the next test uses.

**Resilience: 3 instances, `learning-service-2` stopped ~20 s into the run**

| | Before the gateway fix | After the gateway fix |
|---|---|---|
| Failed | **1,167 (2.67%)**, all HTTP 500 | **31 (0.07%)**, all HTTP 500 |
| Errors for how long | ~75 s after the stop | ~5–10 s after the stop, then none |
| Slowest request | 30,162 ms | 3,163 ms |
| Mean / p95 | 679 ms / 383 ms | 21 ms / 27 ms |
| Assertions | **fail** (failures > 1%, mean > 500 ms) | pass |

The first resilience run found a real problem: the gateway kept routing about a third of the
traffic to the stopped instance (its instance list was cached for 30–35 s) and each of those
requests hung ~30 s (no connect timeout) before returning 500. The fix, in
`gateway-service/src/main/resources/application.yml`:

- connect timeout 1 s, response timeout 10 s (fail fast instead of hanging)
- a `Retry` filter for GET: 2 retries on connection errors or 5xx; the `lb://` route picks
  another instance on each retry
- instance list refreshed every 5 s (`spring.cloud.loadbalancer.cache.ttl`,
  `eureka.client.registry-fetch-interval-seconds`)

The 31 remaining failures all happen in the few seconds before the gateway's next refresh, when
a request and both of its retries happen to land on the stopped instance.

---

## Postman

`SchramlJay_Phase2_Postman.json`: 7 folders, run in order (folder 1 stores the tokens):

0. No token → 401 (and the old X-User/X-Role headers no longer work)
1. Authentication: password grant for student, two teachers, admin; wrong password → 401
2. Authorization: role-aware overview/classes, ownership 403s, teacher marks a class, student sees it, undo
3. Registration: sign up, duplicate → 409, new account logs in and calls learning-service
4. Password reminder: 202, email in Mailpit, no account enumeration
5. Bearer token across services: user-service rejects no token; learning-service's forwarded call succeeds; tampered token → 401
6. Service discovery: Eureka lists LEARNING-SERVICE and USER-SERVICE

Every request targets `http://localhost:8080` (except the Eureka checks on 8761).

    newman run SchramlJay_Phase2_Postman.json

---

## What changed in learning-service since Phase 1

| File | Change |
|---|---|
| `pom.xml` | + `spring-boot-starter-oauth2-resource-server`, `spring-boot-starter-security` |
| `SecurityConfig.java` | new: JWT required, role rules, stateless |
| `KeycloakRoleConverter.java` | new: realm roles → `ROLE_*` (same as user-service) |
| `CallerResolver.java` | reads the verified JWT instead of `X-User` / `X-Role` headers |
| `HttpClientConfig.java` | new: `@LoadBalanced` RestClient (Eureka names) with timeouts |
| `TeacherDirectoryClient.java` | new: calls user-service with the forwarded bearer token |
| `LearningController.java` | `/classes` and `/plan` use teacher names from user-service |
| `application.yml`, config-service `learning-service-*.yml` | issuer / JWKS, user-service name, no default admin caller |
| gateway `application.yml` | + route `/api/learning/**` → `lb://learning-service` |
| `docker-compose.yml` | learning-service registers with Eureka, no host port, Keycloak settings |
| `keycloak/realm-learninghub.json` | + teacher `ppatel` |

## Known gaps

- Enrollment is still the Phase 1 stub (`lms.enrollment.stub` in `application.yml`):
  enrollment-service (Renae) is not in this repo. `ENROLLMENT_MODE=rest` switches to the real
  call, which already forwards the bearer token.
- Courses are still stored in learningdb; in the team design they move to enrollment-service.
- No circuit breaker on the gateway; resilience comes from stateless scaling, gateway timeouts and GET retries, faster instance refresh and the user-service fallback. A few requests can still fail in the seconds right after an instance dies.
- Client secrets and demo passwords are in `docker-compose.yml` / the realm file: fine for a local demo only.
