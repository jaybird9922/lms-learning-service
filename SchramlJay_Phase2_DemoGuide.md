# Phase 2 demo guide — learning-service (Jay)

## Tonight: get it running (once)

1. Docker Desktop running. In the repo: `git checkout phase2`
2. `docker compose down -v` (clean slate), then `docker compose up --build`.
   First build: 5–10 min. Keycloak needs ~40 s more after it starts.
3. Ready when http://localhost:8761 lists **GATEWAY-SERVICE, LEARNING-SERVICE, USER-SERVICE**.
4. Postman → Import → `SchramlJay_Phase2_Postman.json` → right-click the collection → **Run**. Every test should be green.
   If something is red, see "If it breaks" below.
5. Stress test, to fill in slide 9 and the README table:
   - `docker compose --profile load run --rm gatling -Dusers=200 -Dduration=60` → write down requests, failed, req/s, p95, pass/fail.
   - `docker compose up -d --scale learning-service=3` → wait ~30 s until Eureka shows 3 → run the same command again.
   - Resilience: start a run, and in a second terminal `docker ps` → `docker stop <one learning-service container>`. Note whether it still passed.
   - Reports: `gatling/target/gatling/<run>/index.html`. Screenshot the summary of each.
   - If 200 users is too easy (both pass with tiny numbers), use 400 like David did. Pick a load where 1 instance struggles.
6. Screenshots for backup (in case the live demo fails): Eureka dashboard with 3 instances, Postman runner all green, Mailpit inbox with the reset email, the Gatling report summary.
7. Push: `git push -u origin phase2` (or merge to main), so the GitHub link in the submission works.

## Tomorrow: before class (10 min)

- `docker compose up -d` (no `--build`, it's already built), wait until Eureka shows all three.
- Postman: run **folder 1** so the tokens are fresh (they last 30 min — rerun folder 1 right before you present).
- Open tabs: the deck, Eureka (8761), Mailpit (8025), a terminal in the repo.

## Presenting: ~2 minutes, 9 slides

| Slide | Say (one or two lines) | Show |
|---|---|---|
| 1 Cover | "I own learning-service: the Learning page." | — |
| 2 What changed | "Phase 1 trusted headers; now it only trusts a verified Keycloak token, behind the gateway." | — |
| 3 Architecture | "Only 8080 is public. The gateway finds my service through Eureka by name." | — |
| 4 Auth | "Same URL, different token, different answer. No token is 401." | Postman folder 0 (401) |
| 5 Use case | "A teacher marks a class done, the student sees it; wrong people get 403." | **Postman folder 2, live** |
| 6 Register / reminder | "User-service owns these; a new account works in my service immediately." | Folder 3, then Mailpit |
| 7 Bearer token | "My service forwards the user's own token to user-service." | Folder 5 + the `grep` log line |
| 8 Discovery | "Nothing hard-codes where anything runs." | Eureka tab |
| 9 Stress test | "Same load, 1 vs 3 instances; one stopped mid-run." | Just the numbers (prof said not live) |

If the live demo misbehaves, don't debug in front of the class: switch to your screenshots.

The log line for slide 7:

    docker compose logs learning-service | grep "bearer token of"

## If it breaks

| Symptom | Fix |
|---|---|
| Everything 401, even with a token | Token expired (30 min): rerun folder 1. Or Keycloak was still starting: wait, rerun. |
| 503 / 500 from the gateway on /api/learning | learning-service not registered yet: wait for Eureka to list it (~30 s). |
| Login itself fails | Keycloak still importing the realm: `docker compose logs keycloak`, wait. |
| `X-Teacher-Names-From: learningdb (...)` | user-service not up/registered yet. The fallback working is itself a resilience point. |
| Registration 500 | Keycloak admin API not ready yet; try again in a minute. |
| Port 8080 already in use | Stop Sanjay's stack (`docker compose stop` in that repo): his also uses 8080. |
| Weird old data | `docker compose down -v && docker compose up --build`. |

---

## Questions you may be asked

### Authentication

1. **How does learning-service know who I am?** It reads the `preferred_username` claim and realm role from the JWT, after verifying it. Nothing from headers or the request body.
2. **Does your service talk to Keycloak on every request?** No. It downloads Keycloak's public keys (JWKS) once, caches them, and verifies each token's signature locally.
3. **What does it check on a token?** Signature, expiry, and issuer (`iss` must be `http://localhost:8080/auth/realms/learninghub`).
4. **What happens with a tampered or expired token?** 401. Postman folder 5 has the tampered case.
5. **Why is the issuer the gateway's address and not Keycloak's?** Tokens are issued through the gateway, so the public issuer is `localhost:8080/auth`. The keys are fetched internally from `keycloak:8080`.
6. **What grant type are you using?** Password grant with the public client `learninghub-spa`. It's simple for a demo; a real browser app would use authorization code + PKCE.
7. **What happened to the X-User / X-Role headers from Phase 1?** Ignored. Folder 0 sends `X-Role: admin` with no token and gets 401.
8. **How long do tokens last?** 30 minutes (realm setting `accessTokenLifespan: 1800`).
9. **Why stateless / no sessions?** Every request carries its own proof, so any instance can answer it. That's what allows scaling.
10. **Why is CSRF disabled?** CSRF attacks ride on cookies. There are no cookies or sessions here, only bearer tokens.

### Authorization

11. **Where are roles defined?** In the Keycloak realm (admin, teacher, student), assigned per user. They arrive in the token's `realm_access.roles`.
12. **Why do you need KeycloakRoleConverter?** Spring only reads the flat `scope` claim by default. Keycloak nests roles, so the converter maps them to `ROLE_ADMIN` etc. Without it, every role check fails silently with 403.
13. **What's the difference between your two layers?** Role rules in `SecurityConfig` run before the controller (e.g. students can never PUT). Ownership checks in the service need data (is this your course? are you enrolled?).
14. **Why can't the role check alone handle "not your course"?** The token says you're a teacher, not which courses you teach. That needs the database.
15. **Can an admin mark classes?** Yes, the role rule allows teacher or admin, and the service lets admins mark any course.
16. **What's the difference between 401 and 403?** 401: we don't know who you are. 403: we know, and you're not allowed.
17. **What would a student get for another student's course plan?** 403 "Not enrolled / not your course".

### Registration and password reminder

18. **Why aren't these in your service?** Identities belong to user-service (David). The services share one Keycloak realm, so an account created there works in every service.
19. **Can someone register as an admin?** No. user-service forces the role to student on the server, whatever the request says.
20. **Why is register public?** You can't have a token before you have an account.
21. **Why does the reminder return 202 for unknown users?** A different answer would let anyone check which usernames exist.
22. **Where does the email go?** Mailpit, a fake SMTP server at localhost:8025, so no real email provider is needed.
23. **What does a new student see in your service?** Student tiles on /overview and an empty /classes, because they aren't enrolled in anything yet.

### Bearer token across services

24. **Show me the token being passed.** Folder 5: user-service rejects a call without a token (401); then `/api/learning/classes` succeeds with `X-Teacher-Names-From: user-service`, and the log shows whose token arrived.
25. **Why forward the user's token instead of a service account?** user-service then applies its own rules to the real user. A service account would act with its own, usually bigger, permissions.
26. **Where in the code?** `TeacherDirectoryClient.java` sets `Authorization` from `Caller.authorization()`, which `CallerResolver` fills from the verified token.
27. **Does the gateway validate the token?** No, it passes it through. Each service validates for itself, so security doesn't depend on traffic coming through the front door.
28. **What if user-service is down?** Timeouts (1 s connect, 2 s read), then fallback to the names stored in learningdb. The page still loads; the header says which source was used.
29. **What if the token expires mid-chain?** user-service would reject it, the call falls back, and the next request from the client gets 401 and needs a new login.

### Service discovery

30. **Show me it's in play.** Eureka dashboard at localhost:8761 lists LEARNING-SERVICE; Postman folder 6 queries Eureka's API.
31. **What does `lb://learning-service` mean?** Ask Eureka for live instances named learning-service and load-balance across them.
32. **How does your service find user-service?** A `@LoadBalanced` RestClient: `http://user-service` is a Eureka name, resolved to a live instance.
33. **What if an instance dies?** It stops renewing its lease and Eureka drops it (eviction every 5 s, self-preservation off for the demo).
34. **Why no host port on learning-service?** So it's only reachable through the gateway, and so you can run several (a fixed host port can only be claimed once).
35. **What's config-service for?** Spring Cloud Config, from Phase 1: serves dev / prod settings. Separate from discovery.

### Stress test

36. **What exactly does the test do?** Virtual students log in once, then each hits /overview, /classes and /plan 10 times, through the gateway.
37. **Why log in only once per user?** That's what real users do, and it shows tokens are reused without calling Keycloak.
38. **What are the pass criteria?** Under 1% failed requests, p95 under 1500 ms, mean under 500 ms. The run fails otherwise.
39. **What did scaling change?** At 200 users, nothing measurable: 0 failures either way, p95 19–34 ms on 1 instance vs 26 ms on 3. One instance already handles this load, and on one laptop all instances share the same CPU. What 3 instances buy is redundancy: the resilience run only works because two others are left.
40. **How did you show resilience?** Stopped one of 3 instances 20 s into the run. The first time it failed: 1,167 errors (2.7%), requests hanging 30 s, because the gateway kept routing to the dead instance. After adding a 1 s connect timeout, GET retries and a 5 s instance refresh to the gateway: 31 errors (0.07%), all within ~5–10 s of the stop, and the run passed.
41. **Why isn't it a straight line (3× instances ≠ 3× throughput)?** Everything runs on one laptop sharing CPU, and Postgres and user-service are shared.
42. **Does your test also load user-service?** Yes: /classes and /plan each call it, so the whole chain is under load.

### Integration and teamwork

43. **What did you build vs. reuse?** Reused the team platform from David's skeleton (gateway, Eureka, realm, Mailpit, Gatling setup) and his user-service. Mine: securing learning-service, the role and ownership rules, the token-forwarding call, the gateway route, my Gatling simulation and Postman collection.
44. **Why not Sanjay's full stack?** [If asked] It's the team's integration build; my repo shows my service end to end the same way David's shows his.
45. **Where does enrollment come from?** Still a stub list (Phase 1); enrollment-service is Renae's. `ENROLLMENT_MODE=rest` switches to the real call, which already forwards the token.
46. **What's next / known gaps?** Real enrollment-service, courses moving to enrollment-service per the team design, a circuit breaker (Resilience4j), secrets out of the compose file.
47. **What was hardest?** The resilience test: it passed on paper until I actually killed an instance and saw 30-second hangs. Tracing it to the gateway's cached instance list and missing timeouts, and fixing it, took the most thought.
48. **What changed in your code since Phase 1?** The business logic didn't. `CallerResolver` now reads the JWT; new `SecurityConfig`, `KeycloakRoleConverter`, `HttpClientConfig`, `TeacherDirectoryClient`; controller uses teacher names from user-service.
