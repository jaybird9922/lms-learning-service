"""Generates SchramlJay_Phase2_Postman.json (run from the repo root:
python3 learning-service/tools/gen_postman_phase2.py).

Every request goes to {{gatewayUrl}} = http://localhost:8080, so the
"everything through the gateway" requirement holds by construction.
"""
import json

GW = "{{gatewayUrl}}"
TOKEN_URL = GW + "/auth/realms/learninghub/protocol/openid-connect/token"


def url(raw):
    # Postman v11 imports a bare {"raw": ...} object as an EMPTY url, so give the full form.
    # The string form below is accepted by every Postman version.
    return raw


def tests(*lines):
    return [{"listen": "test", "script": {"type": "text/javascript", "exec": list(lines)}}]


def prereq(*lines):
    return [{"listen": "prerequest", "script": {"type": "text/javascript", "exec": list(lines)}}]


def req(name, method, raw, token=None, body=None, ev=None, headers=None, noauth=False):
    h = list(headers or [])
    if token:
        h.append({"key": "Authorization", "value": "Bearer {{" + token + "}}"})
    r = {"method": method, "header": h, "url": url(raw)}
    if noauth or not token:
        r["auth"] = {"type": "noauth"}
    if body is not None:
        h.append({"key": "Content-Type", "value": "application/json"})
        r["body"] = {"mode": "raw", "raw": json.dumps(body, indent=2) if not isinstance(body, str) else body}
    item = {"name": name, "request": r}
    if ev:
        item["event"] = ev
    return item


def login(name, user, pw, var, status=200):
    body = {"mode": "urlencoded", "urlencoded": [
        {"key": "grant_type", "value": "password"},
        {"key": "client_id", "value": "learninghub-spa"},
        {"key": "username", "value": user},
        {"key": "password", "value": pw}]}
    if status == 200:
        ev = tests(
            "pm.test('200 - Keycloak issued a token', () => pm.response.to.have.status(200));",
            "const b = pm.response.json();",
            "pm.test('got an access_token', () => pm.expect(b.access_token).to.be.a('string'));",
            f"pm.collectionVariables.set('{var}', b.access_token);",
            "// decode the payload so username + roles are visible in the console during the demo",
            "const p = JSON.parse(atob(b.access_token.split('.')[1].replace(/-/g,'+').replace(/_/g,'/')));",
            "console.log(p.preferred_username, p.realm_access.roles, 'iss=' + p.iss);",
        )
    else:
        ev = tests(
            "pm.test('401 - credentials rejected', () => pm.response.to.have.status(401));",
            "pm.test('no token issued', () => pm.expect(pm.response.json().access_token).to.be.undefined);",
        )
    return {"name": name, "event": ev, "request": {
        "auth": {"type": "noauth"}, "method": "POST",
        "header": [{"key": "Content-Type", "value": "application/x-www-form-urlencoded"}],
        "body": body, "url": url(TOKEN_URL)}}


def status(code, label=None):
    return f"pm.test('{code}{(' - ' + label) if label else ''}', () => pm.response.to.have.status({code}));"


folders = []

# 0 ---------------------------------------------------------------- no token
folders.append({"name": "0 · No token → 401", "item": [
    req("GET /api/learning/classes (no Authorization header) → 401", "GET", GW + "/api/learning/classes",
        ev=tests(status(401, "the gateway forwarded it, learning-service rejected it"))),
    req("GET /api/learning/overview (no token) → 401", "GET", GW + "/api/learning/overview",
        ev=tests(status(401))),
    req("Phase 1 headers X-User/X-Role are ignored → still 401", "GET", GW + "/api/learning/classes",
        headers=[{"key": "X-User", "value": "admin1"}, {"key": "X-Role", "value": "admin"}],
        ev=tests(status(401, "identity only comes from a verified token now"))),
]})

# 1 ---------------------------------------------------------------- authentication
folders.append({"name": "1 · Authentication", "item": [
    login("Login as student1", "student1", "student123", "studentToken"),
    login("Login as janderson (teacher of AP Pre Calculus)", "janderson", "teacher123", "teacherToken"),
    login("Login as ppatel (a different teacher)", "ppatel", "teacher123", "otherTeacherToken"),
    login("Login as admin1", "admin1", "admin123", "adminToken"),
    login("Login with a wrong password → 401", "student1", "wrong-password", None, status=401),
]})

# 2 ---------------------------------------------------------------- authorization
folders.append({"name": "2 · Authorization (role + ownership)", "item": [
    req("Student → /overview → student tiles", "GET", GW + "/api/learning/overview", "studentToken",
        ev=tests(status(200), "pm.test('role = student', () => pm.expect(pm.response.json().role).to.eql('student'));")),
    req("Teacher → /overview → teacher tiles", "GET", GW + "/api/learning/overview", "teacherToken",
        ev=tests(status(200), "pm.test('role = teacher', () => pm.expect(pm.response.json().role).to.eql('teacher'));")),
    req("Admin → /overview → admin tiles", "GET", GW + "/api/learning/overview", "adminToken",
        ev=tests(status(200), "pm.test('role = admin', () => pm.expect(pm.response.json().role).to.eql('admin'));")),
    req("Student → /classes → only enrolled courses", "GET", GW + "/api/learning/classes", "studentToken",
        ev=tests(status(200),
                 "const ids = pm.response.json().map(c => c.id);",
                 "pm.test('5 enrolled courses', () => pm.expect(ids.length).to.eql(5));",
                 "pm.test('not enrolled in AP Calc BC', () => pm.expect(ids).to.not.include('ap-calc-bc'));")),
    req("Teacher → /classes → only own courses", "GET", GW + "/api/learning/classes", "teacherToken",
        ev=tests(status(200),
                 "pm.test('every row is janderson\\'s', () => pm.response.json().forEach(c => pm.expect(c.teacherUsername).to.eql('janderson')));")),
    req("Admin → /classes → all 7 courses", "GET", GW + "/api/learning/classes", "adminToken",
        ev=tests(status(200), "pm.test('7 courses', () => pm.expect(pm.response.json().length).to.eql(7));")),
    req("Student → plan of an enrolled course → 200", "GET", GW + "/api/learning/plan/ap-precalc", "studentToken",
        ev=tests(status(200), "pm.test('student cannot mark', () => pm.expect(pm.response.json().canMark).to.eql(false));")),
    req("Student → plan of a course not enrolled → 403", "GET", GW + "/api/learning/plan/ap-calc-bc", "studentToken",
        ev=tests(status(403, "ownership check"))),
    req("Other teacher (ppatel) → janderson's plan → 403", "GET", GW + "/api/learning/plan/ap-precalc", "otherTeacherToken",
        ev=tests(status(403, "not your course"))),
    req("Teacher → own plan (remember next class)", "GET", GW + "/api/learning/plan/ap-precalc", "teacherToken",
        ev=tests(status(200),
                 "const b = pm.response.json();",
                 "pm.test('teacher can mark', () => pm.expect(b.canMark).to.eql(true));",
                 "pm.collectionVariables.set('itemId', b.nextClass.id);",
                 "pm.collectionVariables.set('percentBefore', b.percent);",
                 "console.log('next class id', b.nextClass.id, 'percent', b.percent);")),
    req("Student → mark a class complete → 403 (role rule)", "PUT", GW + "/api/learning/plan/items/{{itemId}}",
        "studentToken", body={"completed": True}, ev=tests(status(403, "students never mark"))),
    req("Other teacher → mark janderson's class → 403 (ownership)", "PUT", GW + "/api/learning/plan/items/{{itemId}}",
        "otherTeacherToken", body={"completed": True}, ev=tests(status(403, "not your course"))),
    req("Teacher → mark own class complete → 200", "PUT", GW + "/api/learning/plan/items/{{itemId}}",
        "teacherToken", body={"completed": True},
        ev=tests(status(200),
                 "const b = pm.response.json();",
                 "pm.test('completed by janderson', () => pm.expect(b.item.completedBy).to.eql('janderson'));",
                 "pm.test('percent went up', () => pm.expect(b.coursePercent).to.be.above(Number(pm.collectionVariables.get('percentBefore'))));")),
    req("Student sees the teacher's change", "GET", GW + "/api/learning/plan/ap-precalc", "studentToken",
        ev=tests(status(200),
                 "const id = Number(pm.collectionVariables.get('itemId'));",
                 "pm.test('that class is now completed', () => pm.expect(pm.response.json().items.find(i => i.id === id).completed).to.eql(true));")),
    req("Teacher → undo (mark not complete) → 200", "PUT", GW + "/api/learning/plan/items/{{itemId}}",
        "teacherToken", body={"completed": False}, ev=tests(status(200))),
    req("Admin → /courses → 200", "GET", GW + "/api/learning/courses", "adminToken", ev=tests(status(200))),
    req("Student → /courses → 403 (admin only)", "GET", GW + "/api/learning/courses", "studentToken",
        ev=tests(status(403))),
]})

# 3 ---------------------------------------------------------------- registration (user-service, David)
reg_body = ("{\n  \"username\": \"{{newUsername}}\",\n  \"email\": \"{{newUsername}}@learninghub.local\",\n"
            "  \"firstName\": \"New\",\n  \"lastName\": \"Student\",\n  \"password\": \"newpass123\",\n"
            "  \"gradeLevel\": \"junior\"\n}")
folders.append({"name": "3 · User registration (user-service)", "item": [
    req("Register a new account (no token, public)", "POST", GW + "/api/users/register", body=reg_body,
        ev=prereq("const u = 'demo' + Date.now().toString().slice(-8);",
                  "pm.collectionVariables.set('newUsername', u);",
                  "console.log('registering:', u);")
        + tests(status(201, "Created"),
                "pm.test('role forced to student', () => pm.expect(pm.response.json().role).to.eql('student'));")),
    req("Register the same username again → 409", "POST", GW + "/api/users/register", body=reg_body,
        ev=tests(status(409, "Conflict"))),
    login("Log in as the new account", "{{newUsername}}", "newpass123", "newUserToken"),
    req("New student → /api/learning/overview → 200 (role from the token)", "GET",
        GW + "/api/learning/overview", "newUserToken",
        ev=tests(status(200), "pm.test('role = student', () => pm.expect(pm.response.json().role).to.eql('student'));")),
    req("New student → /api/learning/classes → 200, enrolled in nothing yet", "GET",
        GW + "/api/learning/classes", "newUserToken",
        ev=tests(status(200), "pm.test('no courses yet', () => pm.expect(pm.response.json().length).to.eql(0));")),
    req("New student → /api/learning/courses → 403", "GET", GW + "/api/learning/courses", "newUserToken",
        ev=tests(status(403))),
]})

# 4 ---------------------------------------------------------------- password reminder (user-service, David)
folders.append({"name": "4 · Password reminder (user-service)", "item": [
    req("Request a reminder for student1 → 202", "POST", GW + "/api/users/password-reminder",
        body={"usernameOrEmail": "student1"},
        ev=tests(status(202, "Accepted"),
                 "console.log('Open http://localhost:8025 - the reset email is there.');")),
    req("Reminder for an account that does not exist → still 202", "POST", GW + "/api/users/password-reminder",
        body={"usernameOrEmail": "no-such-person"},
        ev=tests(status(202, "same answer, so usernames cannot be guessed"))),
]})

# 5 ---------------------------------------------------------------- bearer token across services
folders.append({"name": "5 · Bearer token across services", "item": [
    req("user-service on its own rejects a call with no token → 401", "GET", GW + "/api/users/teachers",
        ev=tests(status(401, "so learning-service MUST forward a token to get names"))),
    req("Student → /api/learning/classes: learning-service forwards the token to user-service", "GET",
        GW + "/api/learning/classes", "studentToken",
        ev=tests(status(200),
                 "pm.test('teacher names came from user-service', () => pm.expect(pm.response.headers.get('X-Teacher-Names-From')).to.eql('user-service'));",
                 "pm.test('display name, not username', () => pm.expect(pm.response.json().find(c => c.id === 'ap-precalc').teacher).to.eql('Dr John Anderson'));",
                 "console.log('Now run: docker compose logs learning-service | grep \"bearer token of\"');")),
    req("Same token, a different service (user-service) → 200", "GET", GW + "/api/users/teachers", "studentToken",
        ev=tests(status(200, "one login, accepted everywhere"))),
    req("Tampered token → 401", "GET", GW + "/api/learning/classes",
        headers=[{"key": "Authorization", "value": "Bearer {{studentToken}}x"}],
        ev=tests(status(401, "signature check fails"))),
]})

# 6 ---------------------------------------------------------------- service discovery
folders.append({"name": "6 · Service discovery (Eureka)", "item": [
    req("Eureka knows LEARNING-SERVICE", "GET", "http://localhost:8761/eureka/apps/LEARNING-SERVICE",
        headers=[{"key": "Accept", "value": "application/json"}],
        ev=tests(status(200),
                 "const inst = [].concat(pm.response.json().application.instance);",
                 "pm.test('at least one instance UP', () => pm.expect(inst.filter(i => i.status === 'UP').length).to.be.above(0));",
                 "console.log('learning-service instances:', inst.map(i => i.instanceId));")),
    req("Eureka knows USER-SERVICE", "GET", "http://localhost:8761/eureka/apps/USER-SERVICE",
        headers=[{"key": "Accept", "value": "application/json"}], ev=tests(status(200))),
    req("Profile label (config-service) through the gateway", "GET", GW + "/api/learning/whoami",
        ev=tests(status(200))),
]})

collection = {
    "info": {
        "name": "LMS - learning-service (Phase 2: Security)",
        "description": "Jay Schraml - learning-service. Run the folders in order; folder 1 stores the tokens the "
                       "others use. Everything goes through the gateway at {{gatewayUrl}}. Start the stack first: "
                       "docker compose up --build",
        "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json",
    },
    "item": folders,
    "variable": [{"key": k, "value": v} for k, v in [
        ("gatewayUrl", "http://localhost:8080"), ("studentToken", ""), ("teacherToken", ""),
        ("otherTeacherToken", ""), ("adminToken", ""), ("newUserToken", ""), ("newUsername", ""),
        ("itemId", ""), ("percentBefore", "")]],
}

with open("SchramlJay_Phase2_Postman.json", "w") as f:
    json.dump(collection, f, indent=2)
print("wrote SchramlJay_Phase2_Postman.json:", sum(len(x["item"]) for x in folders), "requests")
