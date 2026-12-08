#!/bin/bash
# Functional test of learning-service (Jay Schraml) on a running LearningHub stack, end to end
# through the gateway: Keycloak logins for every role, all four endpoints, the 401/403 rules,
# marking a class complete (and undoing it), the JMS message it sends, the Winter-term data,
# and the Zipkin traces.
# Needs only curl and grep (works in Git Bash). Exit code 0 only if every check passes.
#
#   ./test-learning.sh            (run ./start.sh first and wait until ./test.sh passes)
#   GATEWAY_URL=https://academy.pluggablecloud.com ./test-learning.sh
#                                 test a deployed stack; the checks that need local docker
#                                 (service log, Zipkin) are skipped
set -uo pipefail
cd "$(dirname "$0")"

GW="${GATEWAY_URL:-http://localhost:${APP_PORT:-8080}}"; GW="${GW%/}"
ZIPKIN="http://localhost:${ZIPKIN_PORT:-9411}"
REMOTE=false; [ -n "${GATEWAY_URL:-}" ] && REMOTE=true
PASS=0; FAIL=0

ok()   { echo "  PASS  $1"; PASS=$((PASS+1)); }
bad()  { echo "  FAIL  $1"; FAIL=$((FAIL+1)); }
check(){ if [ "$2" = "$3" ]; then ok "$1"; else bad "$1 (expected $3, got $2)"; fi; }
has()  { if printf '%s' "$2" | grep -q -- "$3"; then ok "$1"; else bad "$1 (missing: $3)"; fi; }

# call METHOD PATH TOKEN [JSON-BODY] -> sets CODE, BODY, HDRS
call() {
  local method=$1 path=$2 token=${3:-} data=${4:-} out hdr
  hdr=$(mktemp); out=$(mktemp)
  local args=(-s -o "$out" -D "$hdr" -w '%{http_code}' -X "$method" --max-time 20)
  [ -n "$token" ] && args+=(-H "Authorization: Bearer $token")
  [ -n "$data" ]  && args+=(-H 'Content-Type: application/json' -d "$data")
  CODE=$(curl "${args[@]}" "$GW$path"); BODY=$(cat "$out"); HDRS=$(cat "$hdr"); rm -f "$out" "$hdr"
}

login() {
  curl -s --max-time 20 "$GW/auth/realms/learninghub/protocol/openid-connect/token" \
    -d grant_type=password -d client_id=learninghub-frontend -d "username=$1" -d "password=$2" \
    | grep -o '"access_token":"[^"]*"' | cut -d'"' -f4
}

echo "learning-service — functional test against $GW"
echo

# After a fresh ./start.sh a service can be registered in Eureka while the gateway still answers 503
# for it (the gateway refreshes its list every ~30 s) and its own calls to enrollment-/schedule-service
# can still fail. Wait until learning-service really answers before testing (up to ~3 minutes).
printf 'Waiting for learning-service through the gateway'
READY=false
for i in $(seq 1 36); do
  T=$(login student1 student123)
  if [ -n "$T" ]; then
    call GET /api/learning/classes "$T"
    if [ "$CODE" = "200" ] && printf '%s' "$BODY" | grep -q '"id":"ap-calc-winter"'; then READY=true; break; fi
  fi
  printf '.'; sleep 5
done
if $READY; then echo " ready"; else echo " still not ready after 3 minutes (last answer: ${CODE:-none}); testing anyway"; fi
echo

echo "Authentication"
call GET /api/learning/classes ""
check "no token -> 401" "$CODE" 401
STUDENT=$(login student1 student123); TEACHER=$(login janderson teacher123)
OTHER=$(login ppatel teacher123);     ADMIN=$(login admin1 admin123)
for v in STUDENT TEACHER OTHER ADMIN; do
  if [ -n "${!v}" ]; then ok "login ${v,,} -> token"; else bad "login ${v,,} -> no token (is Keycloak up?)"; fi
done
call GET /api/learning/classes "${STUDENT}x"
check "tampered token -> 401" "$CODE" 401
echo

echo "Courses and overview (role-aware, current term = Winter)"
call GET /api/learning/classes "$STUDENT"
check "student1 /classes -> 200" "$CODE" 200
has   "student1 sees Winter course ap-calc-winter" "$BODY" '"id":"ap-calc-winter"'
has   "response carries X-Implemented-By" "$HDRS" 'X-Implemented-By: learning-service'
call GET /api/learning/classes "$TEACHER"
check "janderson /classes -> 200" "$CODE" 200
has   "janderson sees his course ap-calc-winter" "$BODY" '"id":"ap-calc-winter"'
if printf '%s' "$BODY" | grep -q '"id":"chem-winter-lab"'; then bad "janderson must not see ppatel's chem-winter-lab"; else ok "janderson does not see ppatel's course"; fi
call GET /api/learning/classes "$ADMIN"
check "admin1 /classes -> 200" "$CODE" 200
has   "admin1 sees chem-winter-lab" "$BODY" '"id":"chem-winter-lab"'
for v in STUDENT TEACHER ADMIN; do
  call GET /api/learning/overview "${!v}"
  check "${v,,} /overview -> 200" "$CODE" 200
done
call GET /api/learning/overview "$STUDENT"
has   "student1 overview role = student" "$BODY" '"role":"student"'
echo

echo "Lesson plan"
call GET /api/learning/plan/ap-calc-winter "$STUDENT"
check "student1 plan ap-calc-winter -> 200" "$CODE" 200
has   "plan has 13 Winter classes" "$BODY" '"classes":13'
has   "plan includes item 1002" "$BODY" '"id":1002'
call GET /api/learning/plan/ap-calc-winter "$OTHER"
check "ppatel plan of janderson's course -> 403" "$CODE" 403
echo

echo "Mark a class complete (teacher of the course only)"
call PUT /api/learning/plan/items/1002 "$STUDENT" '{"completed":true}'
check "student1 PUT -> 403" "$CODE" 403
call PUT /api/learning/plan/items/1002 "$OTHER" '{"completed":true}'
check "ppatel PUT on janderson's class -> 403" "$CODE" 403
call PUT /api/learning/plan/items/1002 "$ADMIN" '{"completed":true}'
check "admin1 PUT -> 403 (admins view only)" "$CODE" 403
call PUT /api/learning/plan/items/1002 "$TEACHER" '{"completed":true}'
check "janderson PUT completed=true -> 200" "$CODE" 200
has   "completedBy = janderson" "$BODY" '"completedBy":"janderson"'
call GET /api/learning/plan/ap-calc-winter "$STUDENT"
ITEM=$(printf '%s' "$BODY" | grep -o '"id":1002,[^}]*')
has   "student1 sees item 1002 completed" "$ITEM" '"completed":true'
call PUT /api/learning/plan/items/1002 "$TEACHER" '{"completed":false}'
check "janderson undo -> 200" "$CODE" 200
echo

if ! $REMOTE; then
  echo "JMS (Artemis): marking a class sends a lesson-progress message, the listener receives it"
  sleep 3   # the listener runs on its own thread, after the HTTP response
  JMSLOG=$(docker compose logs learning-service 2>/dev/null | grep "learninghub.learning.lesson-progress")
  has "message SENT to learninghub.learning.lesson-progress"     "$JMSLOG" 'JMS sent to learninghub.learning.lesson-progress: ap-calc-winter class #2'
  has "message RECEIVED from learninghub.learning.lesson-progress" "$JMSLOG" 'JMS received from learninghub.learning.lesson-progress: ap-calc-winter'
  if printf '%s' "$JMSLOG" | grep -q 'JMS send to .* failed'; then bad "a JMS send failed (is artemis up?)"; else ok "no failed JMS sends"; fi
  echo
fi

echo "Consumers of learning-service"
call GET /api/dashboard/analytics "$STUDENT"
check "student1 dashboard analytics -> 200" "$CODE" 200
has   "dashboard shows learning progress for Winter Calculus Lab" "$BODY" '"name":"Winter Calculus Lab"'
echo

if $REMOTE; then
  echo "(remote stack: skipping the Zipkin and service-log checks, which need local docker)"
  echo
  echo "$PASS passed, $FAIL failed"
  [ "$FAIL" -eq 0 ]; exit
fi

echo "Tracing (Zipkin)"
SERVICES=$(curl -s --max-time 10 "$ZIPKIN/api/v2/services")
has "Zipkin knows learning-service" "$SERVICES" 'learning-service'
sleep 2   # spans are reported asynchronously
TRACES=$(curl -s --max-time 10 "$ZIPKIN/api/v2/traces?serviceName=learning-service&limit=20")
has "a learning-service trace includes enrollment-service" "$TRACES" '"serviceName":"enrollment-service"'
has "a learning-service trace includes schedule-service"   "$TRACES" '"serviceName":"schedule-service"'
echo

echo "Startup"
LOGS=$(docker compose logs learning-service 2>/dev/null)
if printf '%s' "$LOGS" | grep -qE 'to version "3 - winter seed"|version of schema "public": 3'; then
  ok "Winter migration (V3) applied (now or on an earlier start)"
else
  bad "Winter migration (V3) not applied (docker compose logs learning-service | grep -i flyway)"
fi
if printf '%s' "$LOGS" | grep -q ' ERROR '; then bad "learning-service log has ERROR lines (docker compose logs learning-service | grep ERROR)"; else ok "no ERROR lines in learning-service log"; fi
echo

echo "$PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
