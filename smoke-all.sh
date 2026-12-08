#!/bin/bash
# Read-only smoke test of the WHOLE LearningHub API through the gateway: every GET endpoint of every
# service, called as admin1, janderson (teacher) and student1. Nothing is created, changed or deleted.
#
# Each response is classed as:
#   OK      2xx
#   denied  403 / 404 — usually by design (a student calling an admin view, an id the user can't see)
#   stub    501 — that endpoint is not implemented yet (owner shown); not a failure of the stack
#   FAIL    5xx, no response, or 401 with a valid token — something is broken
#
# Exit code 0 when there is no FAIL. Run after ./start.sh and ./test.sh, e.g. after merging main.
#   ./smoke-all.sh          summary per service + every non-OK line
#   ./smoke-all.sh -v       also list every OK call
#   GATEWAY_URL=https://academy.pluggablecloud.com ./smoke-all.sh    check a deployed stack
set -uo pipefail
cd "$(dirname "$0")"

GW="${GATEWAY_URL:-http://localhost:${APP_PORT:-8080}}"; GW="${GW%/}"
VERBOSE=false; [ "${1:-}" = "-v" ] && VERBOSE=true

# service | owner | path  (GET only; path variables filled with ids that exist in the seed data)
ENDPOINTS=(
  "dashboard-service|Sanjay|/api/dashboard/analytics"
  "dashboard-service|Sanjay|/api/dashboard/today"
  "user-service|David|/api/users/me"
  "user-service|David|/api/users/admin/users"
  "user-service|David|/api/users/teachers"
  "user-service|David|/api/users/profile"
  "user-service|David|/api/users/directory"
  "user-service|David|/api/users/avatar/student1"
  "schedule-service|Victoria|/api/schedule/sessions"
  "schedule-service|Victoria|/api/schedule/month?year=2026&month=12"
  "schedule-service|Victoria|/api/schedule/term"
  "schedule-service|Victoria|/api/schedule/terms"
  "schedule-service|Victoria|/api/schedule/today"
  "schedule-service|Victoria|/api/schedule/week"
  "enrollment-service|Renae|/api/enrollment/classes"
  "enrollment-service|Renae|/api/enrollment/courses"
  "enrollment-service|Renae|/api/enrollment/my-classes"
  "enrollment-service|Renae|/api/enrollment/state"
  "enrollment-service|Renae|/api/enrollment/grade-levels"
  "enrollment-service|Renae|/api/enrollment/subjects"
  "enrollment-service|Renae|/api/enrollment/roster"
  "learning-service|Jay|/api/learning/classes"
  "learning-service|Jay|/api/learning/overview"
  "learning-service|Jay|/api/learning/plan/ap-calc-winter"
  "assessment-service|Sai|/api/assessment/list"
  "assessment-service|Sai|/api/assessment/performance"
  "assessment-service|Sai|/api/assessment/summary"
  "assessment-service|Sai|/api/assessment/submissions"
  "assessment-service|Sai|/api/assessment/submissions/1"
  "payment-service|Victoria|/api/payments/billing"
  "payment-service|Victoria|/api/payments/history"
  "payment-service|Victoria|/api/payments/methods"
  "payment-service|Victoria|/api/payments/summary"
  "payment-service|Victoria|/api/payments/upcoming"
  "payment-service|Victoria|/api/payments/invoices/1/details"
)
USERS=("admin1:admin123" "janderson:teacher123" "student1:student123")

login() {
  curl -s --max-time 20 "$GW/auth/realms/learninghub/protocol/openid-connect/token" \
    -d grant_type=password -d client_id=learninghub-frontend -d "username=$1" -d "password=$2" \
    | grep -o '"access_token":"[^"]*"' | cut -d'"' -f4
}

echo "LearningHub — read-only API smoke test against $GW"
echo "${#ENDPOINTS[@]} GET endpoints x ${#USERS[@]} users"
echo

declare -A TOKEN
for u in "${USERS[@]}"; do
  name=${u%%:*}; TOKEN[$name]=$(login "$name" "${u#*:}")
  if [ -z "${TOKEN[$name]}" ]; then echo "FAIL  could not log in as $name (is Keycloak up? run ./test.sh)"; exit 1; fi
done

declare -A S_OK S_DENIED S_STUB S_FAIL
FAILS=0; LINES=()
for e in "${ENDPOINTS[@]}"; do
  IFS='|' read -r svc owner path <<<"$e"
  for u in "${USERS[@]}"; do
    name=${u%%:*}
    code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 20 -H "Authorization: Bearer ${TOKEN[$name]}" "$GW$path")
    case "$code" in
      2??) S_OK[$svc]=$(( ${S_OK[$svc]:-0} + 1 )); $VERBOSE && LINES+=("  OK      $code  $name  GET $path") ;;
      403|404) S_DENIED[$svc]=$(( ${S_DENIED[$svc]:-0} + 1 )); LINES+=("  denied  $code  $name  GET $path") ;;
      501) S_STUB[$svc]=$(( ${S_STUB[$svc]:-0} + 1 )); LINES+=("  stub    $code  $name  GET $path   (owner: $owner)") ;;
      *)   S_FAIL[$svc]=$(( ${S_FAIL[$svc]:-0} + 1 )); FAILS=$((FAILS+1)); LINES+=("  FAIL    ${code/000/---}  $name  GET $path   (owner: $owner)") ;;
    esac
  done
done

printf '%-20s %5s %7s %5s %5s\n' "service" "OK" "denied" "stub" "FAIL"
for svc in dashboard-service user-service schedule-service enrollment-service learning-service assessment-service payment-service; do
  printf '%-20s %5s %7s %5s %5s\n' "$svc" "${S_OK[$svc]:-0}" "${S_DENIED[$svc]:-0}" "${S_STUB[$svc]:-0}" "${S_FAIL[$svc]:-0}"
done
echo
[ ${#LINES[@]} -gt 0 ] && printf '%s\n' "${LINES[@]}" && echo

if [ "$FAILS" -eq 0 ]; then
  echo "No failures. (denied = by-design 403/404; stub = 501, endpoint not implemented yet by its owner.)"
else
  echo "$FAILS FAILED call(s) above: 5xx, no response, or 401 with a valid token."
  echo "Look at that service's log: docker compose logs <service> | tail -80"
fi
exit $(( FAILS > 0 ))
