# LearningHub — stub build

This is the team starter of LearningHub: the whole application with **login, the dashboard and one worked
example endpoint per service working for the admin role**. Every other endpoint — and every example when the
caller is a teacher or a student — answers **501 Not Implemented** until its owner implements it. The databases carry the full
demo dataset (the same seed as the full stack: 29 accounts, 18 subjects, enrolments, lesson plans, assessments
and invoices), so each service has real rows to implement against from day one.

## Start, stop, reset

```bash
./start.sh                 # builds the jars and images, starts the stack (first run: 5–10 minutes)
docker compose stop        # pause everything, keep the data
docker compose start       # resume
./drop-db.sh && ./start.sh # wipe all 7 databases (incl. Keycloak accounts) and re-seed from scratch
```

Requires Java 21, Maven and Docker/Podman. This stack is called `learninghub-stub`. The application shares port 8080 with the full stack in `__learninghub`
(its other ports differ: 9180 / 9761 / 6545 here versus 8180 / 8761 / 6544 there), and the podman
machine (6 GiB) cannot run both at once: stop one before starting the other.

## URLs

| What | URL |
|---|---|
| Application | http://localhost:8080 |
| Swagger UI per service | http://localhost:8080/api/`<prefix>`/swagger-ui.html — prefixes: `users`, `schedule`, `enrollment`, `learning`, `assessment`, `payments`, `dashboard` |
| OpenAPI JSON | http://localhost:8080/api/`<prefix>`/v3/api-docs |
| Keycloak admin console | http://localhost:9180/auth |
| Eureka dashboard | http://localhost:9761 |
| Postgres | localhost:6545 |
| Zipkin (traces) | http://localhost:9411 |
| Artemis console (JMS) | http://localhost:8161 (artemis / artemis) |
| Mailpit (receipt emails) | http://localhost:8025 |

## Logins

Application users (realm `learninghub`):

| User id | Password | Role | Person |
|---|---|---|---|
| `admin1` | `admin123` | admin | Alice Admin |
| `teacher1` | `teacher123` | teacher | Mr Tom Teacher |
| `janderson` | `teacher123` | teacher | Dr John Anderson |
| `ecarter` | `teacher123` | teacher | Ms Emily Carter |
| `swilson` | `teacher123` | teacher | Ms Sarah Wilson |
| `dlee` | `teacher123` | teacher | Mr David Lee |
| `ppatel` | `teacher123` | teacher | Dr Priya Patel |
| `student1` | `student123` | student | John Smith (Junior) |
| 20 more students | `student123` | student | e.g. `ajohnson` (Freshman), `egarcia` (Sophomore), `slewis` (Junior), `jwright` (Senior) |

Every teacher on a student's schedule has a login. The dataset is described in the full stack's `seed/high-school.json`.

Keycloak admin console: user `admin`, password `password` (set `LH_KEYCLOAK_PASSWORD` to change it).

Postgres: user `pguser`, password `pgpass`; databases `userdb`, `scheduledb`, `enrollmentdb`, `learningdb`,
`assessmentdb`, `paymentdb` and `keycloak`.

```bash
psql -h localhost -p 6545 -U pguser -d enrollmentdb
# or, without a local psql:
docker exec -it learninghub-stub_postgres_1 psql -U pguser -d enrollmentdb
```

Swagger: click **Authorize**, enter one of the user ids and passwords above (client `learninghub-frontend`, no
secret). Tokens last 30 minutes.

Keycloak clients: `learninghub-frontend` (public, password flow, used by the SPA and Swagger) and
`learninghub-user-admin` (confidential, service account, used by user-service for account management; secret
`learninghub-user-admin-secret`, variable `LH_KEYCLOAK_ADMIN_CLIENT_SECRET`).

## What works and what does not

| Service | Owner | Worked example (implemented) | Everything else |
|---|---|---|---|
| dashboard-service | Sanjay Chaudhuri | `GET /api/dashboard/analytics`, `GET /api/dashboard/today` — the whole service | — |
| user-service | David Coulter | `GET /api/users/profile` — Profile page | 501 Not Implemented |
| schedule-service | Victoria Achom | **Every endpoint, every role**: `/terms` (+ CRUD), `/week`, `/term`, `/today`, `/month` (optional `?date=` on `/today` and `/week`), `/sessions` (+ CRUD, `/by-course/{id}` upsert/delete; classes are exactly 1 h) | — |
| enrollment-service | Renae Nicole Weiss | `GET /api/enrollment/my-classes` — My Classes page and the Schedule page's class list, role-aware; also the course list behind the Learning and Assessments examples | 501 Not Implemented |
| learning-service | Jay Bruhn Schraml | **Every endpoint, every role**: `/overview`, `/classes`, `/plan/{courseId}` (student: enrolled courses, teacher: own courses, admin: all) and `PUT /plan/items/{id}` (the course's teacher marks a class complete; sends a JMS lesson-progress message) | — |
| assessment-service | Sai Sudha Piratla | `GET /api/assessment/summary` — Assessments page, stat tiles | 501 Not Implemented |
| payment-service | Victoria Achom | **Every endpoint, student and admin**: `/summary`, `/upcoming`, `/history`, `/methods` (+ CRUD), `/billing` (+ PUT/DELETE), `/pay`, `/invoices` (+ admin CRUD), `/invoices/{id}/details`; a student's term invoice is raised from their enrolments on first visit | — |

The worked examples are the real implementation from the design, unchanged; nothing else is switched on. Where an
example reads another service that is still a stub, it uses its fallback (see the dependency table below). Class days and
times come from `GET /api/schedule/sessions`, which is still a stub, so class lists show no meeting days or times
until Victoria implements it. Teacher display names come from
`GET /api/users/teachers`, which is still a stub, so until David implements it the other services show the
teacher's username (e.g. `janderson`) instead of "Dr John Anderson" — the fallback in `enrollment/common/Remote.java`.

A stubbed endpoint answers, for example:

```json
{"status":501,"error":"Not Implemented","service":"schedule-service","owner":"Victoria Achom",
 "endpoint":"GET /api/schedule/week",
 "message":"Not Implemented: GET /api/schedule/week — schedule-service (Victoria Achom)"}
```

Security still applies before the stub: no token → 401, wrong role → 403. The contracts are real: every
controller, request body and example is in Swagger, and the database schema (`V1__schema.sql`) is in place.
The page shows an amber **Not Implemented** banner naming the endpoint and the service whenever it hits one, and a green **Implemented** strip naming the endpoint, service and owner for each implemented endpoint the page used.

## Phase 3: tracing and JMS (schedule-service, payment-service)

**Tracing.** The gateway, schedule-service and payment-service use Micrometer Tracing (Brave) and send
their spans to Zipkin. The gateway starts a trace for each request and passes the trace headers on; the
services add their own spans and one span per call to another service (through Eureka). Logs show the
trace id next to each line. To add your service: copy the two `micrometer-tracing-bridge-brave` /
`zipkin-reporter-brave` dependencies and the `management.tracing` / `management.zipkin` block from
`services/schedule-service`, and build your `@LoadBalanced RestClient.Builder` with the observation
registry as in `schedule-service/.../common/ClientConfig.java`.

**JMS.** When a student pays (`POST /api/payments/pay`), payment-service puts a `PaymentCompletedEvent`
(JSON) on the Artemis queue `learninghub.payment.completed` after the payment is committed. A
`@JmsListener` in payment-service takes it off the queue and emails the receipt (see Mailpit). Other
services can listen to the same queue. The trace continues through the message, so Zipkin shows the
send and the receive under the `/pay` trace.

**learning-service (Jay).** Traced the same way: one Zipkin trace shows gateway → learning-service →
enrollment-service (`/my-classes`) and schedule-service (`/terms`). JMS: when a teacher marks a class
complete or not complete (`PUT /api/learning/plan/items/{id}`), learning-service puts a
`LessonProgressEvent` (JSON) on the Artemis queue `learninghub.learning.lesson-progress` after the change is
saved; a `@JmsListener` takes it off the queue and acknowledges it in the log (where a notification to the
course's students would go). A broker outage never fails the request. To see it: mark a class as `janderson`,
then `docker compose logs learning-service | grep lesson-progress`, or open the queue in the Artemis console.
Tests: `./test-learning.sh` (every learning endpoint and role, JMS, Zipkin) and `./smoke-all.sh`
(read-only sweep of every GET endpoint of every service as admin, teacher and student).

**Stress test (Gatling) to fill Zipkin.** With the stack running:

```bash
docker compose --profile stress run --rm gatling                 # 50 students + 5 admins for 60 s
USERS=100 DURATION_SECONDS=120 docker compose --profile stress run --rm gatling
```

The report is written to `gatling/results/<run>/index.html`; then open Zipkin, pick a service
(e.g. `payment-service`) and **Run Query** to see the traces from the test.

## The worked example: how one request flows, and where the role is used

Try it in Swagger (`http://localhost:8080/api/learning/swagger-ui.html`, **Authorize** as `admin1`, then
`GET /api/learning/classes`): every course. Log out and authorize again as `janderson` or `student1`: the same call
answers 501 "implemented for the admin role only". The examples are switched on for admins only; the controllers
behind them are already role-aware (a teacher would get taught courses, a student enrolled courses) and that
behaviour appears as soon as the owner widens the gate. The code path is the same in every service:

1. **Login.** The SPA (`frontend/src/lib/auth.svelte.js`) posts the username and password to Keycloak
   (`/auth/realms/learninghub/protocol/openid-connect/token`, client `learninghub-frontend`) and gets a JWT whose
   `realm_access.roles` holds `admin`, `teacher` or `student`. Every API call sends it as `Authorization: Bearer`.
2. **Gateway.** gateway-service routes `/api/schedule/**` to schedule-service (found through Eureka), `/api/users/**`
   to user-service, and so on. The token is passed through untouched.
3. **Security.** `config/SecurityConfig.java` in each service validates the JWT against Keycloak and maps the
   realm roles to `ROLE_admin` / `ROLE_teacher` / `ROLE_student`. Path rules live there (for example only an admin
   may `PUT /api/schedule/sessions/**`); everything under `/api/**` needs a valid token (no token → 401, wrong role
   → 403).
4. **Stub gate.** `common/NotImplementedFilter.java` runs next: a request whose `METHOD /path` is in its
   `IMPLEMENTED` set **and whose caller has the admin role** reaches the controller and its response carries
   `X-Implemented-By: <service> (<owner>)`; anything else gets the 501 JSON with your name on it (for an
   implemented endpoint called by a teacher or student the message adds "implemented for the admin role only").
   The admin check is `isAdmin()` in that class — the place to widen when your service is ready for every role. The page shows both: a green **Implemented** strip
   listing the implemented endpoints the current page used, with service and owner, and the amber
   **Not Implemented** banner listing every 501 the current page hit (a page often calls several endpoints at once).
5. **Role-aware controller.** `common/CurrentUser.java` reads the token: `CurrentUser.isAdmin()`,
   `isTeacher()`, `isStudent()`, `username()`. The example controllers branch on it —
   `EnrollmentController.myClasses()` (behind the Learning example) lists all courses for an admin, taught courses
   for a teacher and enrolled courses for a student; `AssessmentViewController.summary()` builds different stat
   tiles for staff and for students; `ScheduleController.visible()` (behind the still-stubbed timetable views) is
   the pattern to copy: all rows for an admin, filtered by `teacherUsername` for a teacher, by enrolments for a
   student.
6. **Calling another service.** A controller never reads another service's tables. `common/ServiceClient.java`
   calls the owning service by name (`client.get("enrollment-service", "/api/enrollment/courses", …)`) and forwards
   the caller's token, so the downstream service applies the same role rules. Every call has a fallback (empty
   list, `null`, or 503 for the current term) so a page still renders when a dependency is down or still a stub.

What each worked example needs from the other services:

| Example | Calls | Via |
|---|---|---|
| `GET /api/schedule/terms` | nothing (its own table) | — |
| `GET /api/learning/classes` | `GET /api/enrollment/my-classes` (the caller's courses), `GET /api/schedule/terms` (current term) | `learning/common/Catalog.java` |
| `GET /api/assessment/summary` | `GET /api/enrollment/my-classes`, `GET /api/schedule/terms` | `assessment/common/Courses.java`, `Terms.java` |
| `GET /api/users/profile` | `GET /api/enrollment/grade-levels` (grade names — still a stub, so a student's grade shows blank); for a student also `/my-classes` and `/terms` | `user/common/Academic.java` |
| `GET /api/enrollment/my-classes` | `GET /api/schedule/terms` (current term), `/sessions` (class days and times — still a stub, falls back to none), `GET /api/users/teachers` (display names — still a stub, falls back to usernames) | `enrollment/common/Remote.java` |

Note on dates: the seed's current term is Q1 · Fall 2026 (24 Aug – 23 Oct 2026); the term picker shows it as current.

## Implementing your service

1. Make the controller method work (the controllers are the full implementation from the design; keep, change or
   rewrite them), then add its `"METHOD /path"` to `IMPLEMENTED` in
   `src/main/java/com/learninghub/<service>/common/NotImplementedFilter.java`. The path is matched exactly and the
   query string is ignored. Delete the class once every endpoint is implemented.
2. Your `src/main/resources/db/migration/V2__seed.sql` already holds the full demo data for your service; use it
   as is or change it. Schema changes go in new `V3__…sql` files — never edit an applied file (Flyway refuses to
   start on a checksum mismatch; `./drop-db.sh <db>` resets one database).
3. Update (and finally remove) the **STUB BUILD** sentence in `config/OpenApiConfig.java` so Swagger says what works.
4. Rebuild and restart just your service:

```bash
(cd services/<service> && mvn -q clean package -DskipTests)
docker compose build <service> && docker compose up -d --no-build <service>
```

Full design: slides, service contracts (with the reason behind every endpoint) and database design are in the
`design/` folder of this repository.
