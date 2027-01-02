# gatekeeper

[![Tests](https://github.com/josefo225/gatekeeper/actions/workflows/tests.yml/badge.svg?branch=main)](https://github.com/josefo225/gatekeeper/actions/workflows/tests.yml)

The identity service shared by all the owner's apps (e.g. mybudget). It owns the users, their
login and their access to each app; apps never see passwords or user tables, they trust
gatekeeper's signed tokens. Built on **Spring Authorization Server** (OAuth 2.1 / OpenID
Connect): authorization code + PKCE, refresh tokens, its own login, signup and "change
password" pages, and an admin API for users, grants, applications and clients.

Java 25, Spring Boot 4, Gradle, PostgreSQL.

- [INTEGRATION.md](INTEGRATION.md): how an app (backend and frontend) connects to gatekeeper.
- [FEATURES.md](FEATURES.md): what is done and what comes next.
- [CLAUDE.md](CLAUDE.md): the project's decisions and working rules.

## Highlights

- **One login for every app:** OAuth 2.1 / OpenID Connect, authorization code + PKCE. Apps never
  see a password.
- **Access per app:** each user gets roles for each application, and a token only carries the
  roles for the app it was issued to.
- **Short-lived tokens:** signed access tokens that last 10 minutes by default, and refresh
  tokens that change on every use. Access is checked again at every refresh.
- **Careful with accounts:** login and signup don't reveal whether an email exists, and failed
  logins are designed to take the same time.
- **Standard security:** Spring Security and Spring Authorization Server, with no custom
  cryptography.
- **Each app chooses its door:** new users wait for an administrator, or enter at once with a
  default role. They can also ask for more roles, which an administrator approves.
- **Admin API:** users, access, applications and clients, only for administrators.

![gatekeeper's login page](docs/login.png)

## Run locally

**Needs:** Java 25, Docker; Node 22 for the browser checks in `e2e/`.

**Working on gatekeeper** (the database in Docker, the app from Gradle):

```bash
docker compose up -d postgres   # PostgreSQL on 127.0.0.1:5433, created from sql/script.sql
./gradlew bootRun               # gatekeeper with the "local" profile
```

**Working on another project** (e.g. the admin UI), with only Docker:

```bash
docker compose up -d --build    # PostgreSQL and gatekeeper (built from the Dockerfile)
docker compose stop gatekeeper  # before ./gradlew bootRun: both use ports 8081 and 8091
```

`--build` rebuilds the image from the current code (needed after pulling backend changes).
The container runs the same `local` profile as `bootRun`, on the same URLs below. The
`Dockerfile` is for local development only, not a production image.

| What | URL |
|---|---|
| Issuer, login and signup pages | http://localhost:8081 (`/login`, `/signup`) |
| Discovery | http://localhost:8081/.well-known/openid-configuration |
| Admin API | http://localhost:8081/api/v1/... |
| Swagger UI (local only) | http://localhost:8081/swagger-ui.html |
| Monitoring (actuator) | http://localhost:8091/actuator/health, `/info`, `/prometheus` |

The `local` profile (`application-local.properties`, set by `bootRun`) generates a signing key
at each start (tokens don't survive a restart), points to the Docker database, allows the
origins `http://localhost:5173` (mybudget's Vite dev server), `http://localhost:5174` (the
admin UI's), `http://localhost:5175` (myhealth's) and `http://localhost:5176` (tetrapod's), enables Swagger UI and DEBUG logs
(SQL without values). Never use it outside a developer's machine.

**Initial data** (from `sql/script.sql`): the first admin `admin@gatekeeper.local`, whose
password is in the owner's password manager and must be changed at the first login, and the
public `postman` client.

**Postman:** import `postman/gatekeeper.postman_collection.json`. In the collection's
Authorization tab, "Get New Access Token" logs in through gatekeeper's page in the browser
(authorization code + PKCE with the `postman` client).

**Tests:**

```bash
./gradlew test                 # unit and security tests (no database needed)
cd e2e && npm ci && npx playwright install chromium   # once
npm run all                    # browser checks against the running app (see e2e/README.md)
```

**Database changes:** the whole schema is `sql/script.sql`, edited in place, and Docker only
runs it when the data volume is empty. Each PR that changes it lists a one-off SQL command
to apply to an existing database:
`docker compose exec postgres psql -U gatekeeper -d gatekeeper -c "..."`.
To start over instead: `docker compose down -v` (deletes all local data), then `up -d`.

## Deploy

Every step and setting a deployment needs. Settings are **environment variables** (Spring
maps each property to one: upper case, `.` → `_`, dashes removed); the signing keys are
files. A required setting that is missing stops gatekeeper at startup. The deployment target
(server, container, platform) is not chosen yet: these steps apply to any.

**Don't expose gatekeeper publicly before every Phase 1 feature in [FEATURES.md](FEATURES.md)
is done.**

### 1. Build and run

```bash
./gradlew bootJar                       # build/libs/gatekeeper-<version>.jar
java -jar build/libs/gatekeeper-*.jar   # Java 25
```

Never activate the `local` profile (`SPRING_PROFILES_ACTIVE` unset or another profile).

### 2. Database

1. An **own** PostgreSQL database and user (never shared with an app), e.g. database
   `gatekeeper`.
2. Run `sql/script.sql` **once** on the empty database, as its owner: it creates the
   `gatekeeper` schema, the `unaccent` extension (needs the right to create extensions, or a
   superuser to create it first), the tables and the initial data (first admin, `postman`
   client).
3. Later schema changes: the one-off SQL commands listed in each PR, in order.

### 3. Signing key

Tokens are signed with an RSA key that must survive restarts (a new key invalidates every
issued token):

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out private.pem
openssl pkey -in private.pem -pubout -out public.pem
```

The private key is readable **only** by gatekeeper's user (e.g. `chmod 400`), never in the
repository, and **backed up** with the database backups. gatekeeper refuses to start if a file
is missing or the two don't match.

### 4. Settings

| Setting | Environment variable | Required | Example |
|---|---|---|---|
| Database URL (must end in `?currentSchema=gatekeeper`) | `DB_URL` | yes | `jdbc:postgresql://db:5432/gatekeeper?currentSchema=gatekeeper` |
| Database user | `DB_USERNAME` | yes | `gatekeeper` |
| Database password | `DB_PASSWORD` | yes | (secret) |
| Issuer: the exact public HTTPS URL of gatekeeper | `SPRING_SECURITY_OAUTH2_AUTHORIZATIONSERVER_ISSUER` | yes | `https://gatekeeper.example.com` |
| Public key (X.509 PEM) | `GATEKEEPER_JWT_PUBLICKEY` | yes | `file:/etc/gatekeeper/public.pem` |
| Private key (PKCS#8 PEM) | `GATEKEEPER_JWT_PRIVATEKEY` | yes | `file:/etc/gatekeeper/private.pem` |
| Apps' browser origins (token exchange, and the admin UI's API calls), comma separated | `GATEKEEPER_CORS_ALLOWEDORIGINS` | for web apps | `https://budget.example.com` |
| Real client address behind the reverse proxy | `SERVER_FORWARDHEADERSSTRATEGY` | behind a proxy | `native` |
| JSON logs (ECS) | `LOGGING_STRUCTURED_FORMAT_CONSOLE` | recommended | `ecs` |
| Access token lifetime | `GATEKEEPER_TOKEN_ACCESSTTL` | no (10 minutes) | `10m` |
| Refresh token lifetime (sliding) | `GATEKEEPER_TOKEN_REFRESHTTL` | no (30 days) | `30d` |

- The issuer is in every token and every app's configuration: choose it once. Changing it
  later breaks every app's token validation.
- The token lifetimes are copied to each client when it is registered: changing them later
  doesn't change existing clients.

### 5. Network and reverse proxy

- gatekeeper listens on `8081` (HTTP) behind a reverse proxy that terminates **HTTPS** at
  the issuer URL, and sends `X-Forwarded-Proto` and `X-Forwarded-For`. With
  `SERVER_FORWARDHEADERSSTRATEGY=native` gatekeeper trusts them from a proxy on a private or
  loopback address: the requests count as HTTPS (the session cookie gets `Secure`) and the
  client IP is the real one. Check the `Secure` flag on the first deployment.
- The **management port `8091` is never public** (health, metrics): only the monitoring
  system reaches it.
- **Limit login attempts per IP** at the proxy (gatekeeper has no lockout, which would let
  anyone lock the admin out): `POST /login` and `POST /signup`, about 60 a minute with a burst
  of 40, answering `429`; only `POST`, so the pages themselves still load. Not lower: people on
  the same Wi-Fi share one IP, and at a tournament (tetrapod) many players sign up at the same
  time, with two requests each. With nginx, for example (an empty key is not limited):

  ```nginx
  map $request_method $login_key { POST $binary_remote_addr; default ""; }
  limit_req_zone $login_key zone=login:10m rate=60r/m;
  limit_req_status 429;
  # in "location = /login" and "location = /signup":
  limit_req zone=login burst=40 nodelay;
  ```

- The database is reachable only from gatekeeper.

### 6. First start

1. Check `https://<issuer>/.well-known/openid-configuration`: its `issuer` is exactly the
   configured URL.
2. **Log in as the first admin** right away (e.g. Postman's "Get New Access Token") and change
   its password on the page gatekeeper shows; keep the new one in the password manager.
3. **Register the apps** through the admin API ([INTEGRATION.md](INTEGRATION.md), *Registering
   an app*), with the production URLs. For mybudget: the `mybudget` application, the
   `mybudget-web` client (redirect `https://<mybudget web>/callback`, post-logout
   `https://<mybudget web>/`), that origin in `GATEKEEPER_CORS_ALLOWEDORIGINS`, and the users'
   `USER` grants. mybudget's backend sets gatekeeper's issuer URL as its `issuer-uri`.
   For tetrapod, also its roles (`PUT /applications/tetrapod/roles`, INTEGRATION.md, *How users
   get roles*): with `automaticAccess: false` every new player waits for an admin; it can be
   turned on and off at any time.
4. The `postman` client (callback `https://oauth.pstmn.io/v1/callback`) stays for the admin's
   own use until the Admin UI replaces it; delete it through the admin API when it is no
   longer needed.

### 7. Monitoring and logs

- Health: `http://<host>:8091/actuator/health` (and `/health/liveness`, `/health/readiness`
  for container probes).
- Metrics for Prometheus: `http://<host>:8091/actuator/prometheus`. Alert on a rise of
  `gatekeeper_login_attempts_total{result="failure"}` (someone guessing passwords).
- Logs go to the console, one JSON object per line with `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`.
  They never contain passwords or tokens, and at INFO no personal data (ids only). Each
  request has an id (`X-Request-Id`), also shown in every error response.

### 8. Backups and upgrades

- **Back up** the database and the private key together. Restoring the database without the
  key it was signed with keeps the users but makes every issued token invalid (users just log
  in again).
- **Upgrading gatekeeper:** apply the one-off SQL commands of the PRs since the deployed
  version, in order, then deploy the new jar (startup validates the schema).
- **Upgrading Spring Authorization Server:** the `postman` client's settings in
  `sql/script.sql` are its JSON format written by hand; compare them with a client saved
  through the admin API.
