# gatekeeper

Identity service shared by all the owner's apps (Java 25, Spring Boot 4, Gradle with version
catalog, PostgreSQL). It owns the users, their login and their access to each app. Apps
(e.g. `mybudget`) never see passwords or user tables: they trust gatekeeper's signed tokens.
Built on **Spring Authorization Server** (OAuth 2.1 / OpenID Connect).

## Main principles (always apply)

1. **Keep it simple.** Before proposing any solution, check it against this principle first.
   Pick the simplest option that works: no extra layers, no interfaces with a single
   implementation, no abstractions or tooling "for later". If a more complex option seems
   necessary, explain why the simple one is not enough.
2. **Security first, but standard.** This service protects every app. Use what Spring
   Security and Spring Authorization Server provide; never write custom crypto, token
   formats or password hashing. When simplicity and security conflict, explain the trade-off
   and let the owner decide.
3. **Work by features.** All work is organized as features listed in [FEATURES.md](FEATURES.md).
   - Work on **one feature at a time**.
   - If a new feature is discovered during a session, add it to `FEATURES.md` (Phase 2,
     unless the Phase 1 goal can't be met without it)
     and to the session's todo list. Do not start it until the current one is finished.

## Working rules

- **Exceptions to the rules.** When Claude considers it necessary, it can propose an exception to
  any rule in this file, but it always asks the user first, explains why, and waits for the
  answer. No rule can be skipped with only a warning.
- **Only this repository.** Never work in another repository or project than the one the session
  has open: no file changes, no branches, no git. Reading the others and running them locally is
  fine. The only place outside to write in is the workspace guide (next rule).
- **Important decisions are stored in the workspace guide.** When a decision matters for the
  future, add one line to `../../claude/decisions.md` (date, project, decision, why), and keep
  the detail here.
- **Approval before any file change.** Before creating or modifying any file, describe what
  will be done. For several changes, give a numbered task list. Implement only after the user
  approves it. Unrelated or additional changes found along the way need a new approval.
- **Libraries and tools go in the plan.** While planning a feature, look for libraries, packages
  or tools that can help, and propose the useful ones in the plan (what for, and why it is better
  than doing without it). Never propose or add one during the execution: if one turns out to be
  needed, stop and go back to the plan with the user.
- **One branch per feature.** Never work on `main`. Before starting a new feature, check
  whether `main` has changes to pull from `origin`; if it does, ask the user before pulling.
  Then suggest a branch name (`feature/NNN-short-name`, numbered in sequence) and ask the
  user to confirm it. Once confirmed, create the branch from `main` and do all the feature's
  work there.
- **Git responsibilities.** Never commit: commits are the user's responsibility. Pushing and
  creating pull requests are Claude's, only when the user asks:
  - Push only what the user has committed; if there are uncommitted changes, warn before pushing.
  - Never force-push and never push to `main`; only feature branches.
  - Create PRs against `main` with a summary and test plan. Never merge them.
  - When the work of the plan is complete, suggest a short commit message.
  - Whenever the user asks for a PR, also update the local Docker container with the branch's
    code (`docker compose up -d --build gatekeeper`) and check that it starts healthy. Never
    delete the database volume for this.
- **Integration notes.** When a decision affects the apps that use gatekeeper (login flow,
  token claims, roles, endpoints, errors, how to register an app), add it to
  [INTEGRATION.md](INTEGRATION.md) in the same change. That file is the guide for every app
  (backend and frontend) that connects to gatekeeper.
- **Deployment notes.** When a feature adds something a deployment needs (a property, a
  file, a secret, a database step, a network rule), add it to the *Deploy* section of
  [README.md](README.md) in the same change (a new setting goes in its settings table, with
  its environment variable), so no setting is forgotten when deploying.
- **Never delete database rows Claude didn't create.** Only test rows Claude added itself may be
  deleted, selected by their own ids or test user, never by a broader condition. Before deleting,
  tell the user which rows (tables, counts and whose they are).
- **Temporary fixes are hardcoded** with a `TEMPORARY:` comment that explains what replaces
  them and when. Configuration properties and environment variables are only for settings
  that will stay.

## Project decisions

### General

- **App name:** `gatekeeper`. Base package `com.shk.gatekeeper`, organized by layer:
  `config/`, `controller/api/` (REST controllers, `/api/v1/**`), `controller/page/`
  (server-rendered pages and their forms), `service/`, `repository/`, `entity/`, `dto/request/`,
  `dto/response/`, `mapper/`, `exception/`. Server-rendered pages (login, signup) in
  `src/main/resources/templates/`.
- **Ports (local):** gatekeeper runs on `8081`, its actuator (monitoring) on `8091` (API
  port + 10). Other apps: `mybudget` API `8082` / monitoring `8092`. Management ports are
  never public.
- **Issuer URL (local):** `http://localhost:8081`. Apps configure it as their issuer; it must
  be the exact URL apps and browsers use.
- **Settings:** production settings are environment variables (documented in the README's
  settings table). Required settings have **no defaults** in `application.properties`
  (database, issuer, signing keys), so a deployment that forgets one fails at startup; the
  local values live in `application-local.properties` (profile `local`, set by `bootRun`).
  Tests that load the security configuration set the issuer with `@TestPropertySource`.
- **Language:** everything in code is English (names, comments, SQL, messages, pages).
- **API:** versioned under `/api/v1/...`, thin controllers, business logic in services,
  errors as RFC 9457 Problem Details, pagination with `Pageable`. The OAuth2/OIDC endpoints
  (`/oauth2/*`, `/.well-known/*`, `/userinfo`) are Spring Authorization Server's own and keep
  their standard paths and error format.
- **Mapping and docs:** DTOs are mapped to/from entities with MapStruct (Spring components).
  The OpenAPI description (`/v3/api-docs`) and Swagger UI (`/swagger-ui.html`) come from
  springdoc and are enabled **only in the `local` profile** (production doesn't publish the
  API's description).

### Identity model

- **User:** `id UUID` (generated by gatekeeper; this is the `sub` claim and the `user_id` every
  app stores), `email` (unique, stored lower case, the login name), `name`, `password_hash`,
  `active`. Users are **soft deleted** (`active = false`): they can't log in or refresh
  tokens, and their id stays valid in the apps' data. No hard delete.
- **Application:** a product that uses gatekeeper, identified by a stable `code` (e.g.
  `gatekeeper`, `mybudget`). Access and roles are granted **per application**.
- **Client:** an OAuth2 registered client (e.g. `mybudget-web`, `mybudget-mobile`). Each
  client belongs to **one** application; several clients share the application's grants.
- **Grant (access):** a user's access to an application, with a list of **role names** for
  that application (e.g. `["USER"]`). No grant = no access. Role names are free text: each
  app decides what they mean. gatekeeper itself only checks `ADMIN` on the `gatekeeper`
  application. No fixed role catalog and no fine-grained permissions for now.
- **Signup:** open on the signup page, but a new user has **no access** to any app. Logging in to
  an app without access shows a "waiting for access" page,
  not an error. The admin API can list users without access to approve them.
- **Automatic access and role requests:** each application has a `default_role`, an
  `automatic_access` switch and its `requestable_roles` (all off by default: an admin grants every
  access by hand). At the login (`AccessPendingFilter` → `AccessService.enter`) a user with nothing in
  an application with a default role gets it (switch on) or a `role_request` for it (switch off).
  Rules that must stay true:
  - A role is **never** taken from the request: the link and the form of `/request-role` only say
    what is asked for, and count only if it is in the application's list. Only an admin approves.
  - Issuing or refreshing a token never gives access (`findAccess` only reads).
  - Nobody who was rejected or removed gets in alone: an answered request is remembered
    (`to_enter`: also when the application's roles change later), and revoking in an application with a default role
    keeps the `user_access` row with no roles.
    **A grant without roles is no access.**
  - The `gatekeeper` application never has these settings (an automatic `ADMIN` would give every
    new user the admin API).
  - One request per user, application and role; approved is final, rejected can be approved later.
    Whoever gives a role closes its request. The page shows waiting and rejected with the same
    text (the owner's choice). The user's text (`reason`) is never logged.
  An admin can also create a user (`POST /api/v1/users`) with a temporary password and
  `password_change_required`, also without access; it reports a taken email
  (`user.emailTaken`), which signup never does.
- **First admin:** created by `sql/script.sql` (initial data), with its `ADMIN` grant on
  `gatekeeper`; no startup code and no environment variables (the owner's choice). The hash
  in the repository can be attacked offline by guessing, so three rules apply:
  1. The password is **long and random** (20+ characters, generated, kept only in the owner's
     password manager), never a human-chosen one. The script holds only its bcrypt hash.
  2. The admin **must change the password at the first login** (`password_change_required =
     true` in the script).
  3. A **generic email** (`admin@gatekeeper.local`), never personal data in the repository.
- **Passwords:** an admin's reset (`PUT /api/v1/users/{id}/password`) sets a temporary
  password the admin typed (12–128, never generated, returned or logged; no expiry) and
  `password_change_required`. While it is set the user gets no tokens (`AccessService`) and
  `PasswordChangeFilter` (in the OAuth2 chain before `AccessPendingFilter`, and in the pages
  chain) sends their login session to `/change-password`, saving the request so they
  continue to the app afterwards. The flag is read from the database on each page request,
  so a reset also reaches open sessions. The change page asks for the temporary password
  again, changes the session id and is only for flagged users (voluntary changes: the "Me"
  endpoints).
- **App-specific data stays in each app** (e.g. mybudget's base currency). gatekeeper only
  knows identity and access.

### OAuth2 / tokens

- **Flow:** authorization code + PKCE for all user logins (web and Capacitor apps). The login
  and signup pages are served by gatekeeper; apps never see passwords. There is **no**
  password grant (removed in OAuth 2.1). Capacitor apps open the login in the system browser
  and catch the redirect back.
- **Access token:** JWT, signed by gatekeeper, short-lived (`gatekeeper.token.access-ttl`,
  default 10 minutes). Claims: `sub` (user id), `aud` (the client's application code),
  `roles` (the user's roles for that application only), standard `iss`, `iat`, `exp`. No
  personal data beyond that (email and name go in the OIDC ID token / `userinfo`, by scope).
  Added by `TokenClaimsCustomizer`; a client with no application gets no token.
- **Access check:** the rule (user active, no pending password change, grant for the client's
  application) lives only in
  `AccessService`. It is enforced when every access token is issued (`TokenClaimsCustomizer`,
  `invalid_grant`; this also covers refreshes). `AccessPendingFilter`, placed right before
  Spring's authorization endpoint, only sends a logged-in user without access to the
  "waiting for access" page (`/access-pending`) instead of back to the app with a code. Spring stores the TTL **per client**: it is set from the property when a
  client is registered.
- **Claims are stored as JSON** (Spring keeps every token's claims in `oauth2_authorization`
  and reads them back for code reuse checks, `userinfo`, logout and refresh). Its Jackson
  allowlist refuses the JDK's immutable collections: in claims use `ArrayList`/`HashMap`,
  **never `List.of`, `Set.of`, `Map.of` or `List.copyOf`**, and test new claims with a
  round trip through `SecurityJacksonModules` (see `TokenClaimsCustomizerTest`).
- **Clients** are public (no secret), PKCE required, no consent screen (first-party apps),
  stored in Spring's `oauth2_registered_client` (through `RegisteredClientRepository`) and
  linked to their application in `application_client`; registered through the admin API
  (`ClientService`). That table has no version and can't hold an "active" flag: client
  updates are last-write-wins and deleting is final (it also deletes the client's
  `oauth2_authorization` rows, which Spring can't read without their client). Redirect URIs
  are exact: `https`, `http` only on loopback, or a private scheme with a dot; no commas
  (Spring stores lists comma separated). A closed application's clients get no tokens
  (`invalid_client`, in `AccessService`).
- **Bootstrap client:** `sql/script.sql` registers the public `postman` client of the
  `gatekeeper` application (the owner's choice, like the first admin), so the admin API can be
  reached from Postman in every environment. Its settings are Spring's JSON format, written
  by hand: check them against a client saved by `ClientService` when upgrading Spring
  Authorization Server.
- **Refresh token:** opaque, for every client (public ones included), rotated on every use (a
  used refresh token can't be reused), lifetime `gatekeeper.token.refresh-ttl` (default 30
  days) from the last refresh (sliding), set per client when it is registered. Every refresh
  checks the access rule again: revoking access, deactivating a user or resetting their
  password takes effect at the next refresh (within the access token's TTL). Instant
  revocation and reuse detection are not supported for now (Phase 2). Spring refuses refresh
  tokens for public clients, so gatekeeper extends it through its own extension points (no
  backend-for-frontend):
  - `PublicClientRefreshTokenGenerator`: Spring's opaque value (its key generator), without
    the public-client check. It is part of gatekeeper's `OAuth2TokenGenerator` bean, with
    Spring's `JwtGenerator` and `TokenClaimsCustomizer`; that bean replaces Spring's default,
    which also adds DPoP/mTLS `cnf` claims (not used by gatekeeper).
  - `PublicClientAuthenticationConverter` + `PublicClientAuthenticationProvider`: a refresh
    (`/oauth2/token`, `grant_type=refresh_token`) or revocation (`/oauth2/revoke`) with only
    a public client's `client_id`. They run before Spring's; the code exchange keeps Spring's
    PKCE check, introspection stays closed to public clients, and Spring checks that the
    token belongs to the client.
  - Logout (`/connect/logout`) ends the gatekeeper session but doesn't delete tokens: apps
    revoke their refresh token first (INTEGRATION.md).
- **Signing keys:** RSA, published at `/oauth2/jwks` with the key's thumbprint as `kid`. Keys
  must survive restarts (otherwise every issued token breaks): two PEM files
  (`gatekeeper.jwt.public-key` X.509, `gatekeeper.jwt.private-key` PKCS#8; no keystore),
  startup fails if they are missing or don't match. Only the `local` profile generates a key
  at startup.
- **Three security filter chains:** the OAuth2/OIDC endpoints (`AuthorizationServerConfig`,
  order 1, with CORS from `gatekeeper.cors.allowed-origins`), the API (`SecurityConfig`,
  order 2: `/api/v1/**`, stateless, no CSRF, same CORS) and everything else (`SecurityConfig`, order 3:
  pages and form login).
- **Testing the login flow** locally: the Playwright scripts in `e2e/` (see its README), with
  their own Chromium (no profile), started with
  `--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost` so redirects to external
  callbacks (e.g. Postman's) never leave the machine; read the code from the `request` event.
  Playwright's request interception does **not** apply to redirect hops: never rely on it to
  block them. A feature that changes the pages or the flow updates or adds a script there.
- **Apps validate tokens** as OAuth2 resource servers with `issuer-uri` = gatekeeper's issuer,
  check `aud` = their application code, and read the user id from `sub`.
- **gatekeeper protects its own API the same way:** `/api/v1/**` is a resource server that
  accepts only tokens with `aud = gatekeeper` (its own decoder, not a bean: a `JwtDecoder` bean
  would also replace the one `userinfo` uses, which accepts every app's tokens). `roles`
  become `ROLE_*` authorities. `/api/v1/me/**` needs any valid token; **every other API path
  needs `ADMIN`** (closed by default). 401/403 go through `GlobalExceptionHandler`
  (`auth.unauthenticated`, `auth.forbidden`) after Spring's `WWW-Authenticate` header. The
  acting user is `CurrentUser.id()` (the token's `sub`), also written to `updated_by`.

### Security rules

- Passwords are hashed with Spring Security's `DelegatingPasswordEncoder` (default bcrypt).
  Policy: 12–128 characters, no composition rules (NIST 800-63B). Never store, return or log
  a password.
- **Never log** passwords, tokens (access, refresh, ID), authorization codes, PKCE verifiers,
  client secrets, the `Authorization` header or cookies — not even at DEBUG.
- Login and signup errors don't reveal whether an email exists (no user enumeration): same
  message for "unknown email", "wrong password" and "inactive user". Signing up with an email
  that already has an account shows the same "Account created" message and creates nothing
  (logged without the email).
- **Every failed login takes the same time:** `UserService.loadUserByUsername` treats an
  inactive user as unknown (`UsernameNotFoundException`), so Spring runs its dummy bcrypt for
  them as for an unknown email (it would check "disabled" before the password and answer
  faster). Logged as `Login refused: userId=…, reason=inactive`. No lockout (it would let
  anyone lock the admin out): attempts are limited per IP by the reverse proxy, and counted
  (`gatekeeper.login.attempts`, tag `result`, in `AuthenticationEventLogger`).
- **The logged-in user's name is their id, not their email:** `UserService.loadUserByUsername`
  looks the user up by email but returns the id as the username, so `authentication.getName()`
  (and the tokens' `sub`) is always the user id.
- Server-rendered pages keep CSRF protection on (Thymeleaf's `th:action` adds the token) and
  show user-typed values only through Thymeleaf's escaping (`th:text`, `th:field`), never
  `th:utext`. Password fields are never filled back in.
- Emails are compared case-insensitively (stored lower case).
- CORS: only the configured app origins (`gatekeeper.cors.allowed-origins`), needed for the
  browser's token exchange and the admin UI's API calls. One rule for every path: `GET`,
  `POST`, `PUT`, `PATCH`, `DELETE`; headers `Authorization`, `Content-Type`, `X-Request-Id`;
  never credentials (cookies).
- Do not expose gatekeeper publicly before every Phase 1 feature in `FEATURES.md` is done.

### Errors

- `ResourceNotFoundException` → 404, `BusinessRuleException` → 422, optimistic lock
  conflict → 409. Reuse these; don't create new exception types unless a new status is
  needed. `GlobalExceptionHandler` also maps: invalid body → 400 with `errors`, unknown `sort`
  property → 400, database constraint violation → 409 (a safety net: services check unique
  values first and return 422), any other exception → 500 (logged).
- **Error codes (multi-language):** the backend writes English only (fixed locale). Every
  error response carries a stable `code` (e.g. `user.emailTaken`), `args` for the variable
  parts and the `requestId`; field errors carry the constraint code (`NotBlank`, `Size`) and
  its limits. Clients translate by code. Every new code goes into the table in
  [INTEGRATION.md](INTEGRATION.md).

### Database

- PostgreSQL, **own database** `gatekeeper`, schema `gatekeeper`. Never shared with an app's
  database; apps never read gatekeeper's tables.
- No Flyway or Liquibase: the whole schema lives in one script, `sql/script.sql`, edited in
  place. Spring Authorization Server's tables (`oauth2_registered_client`,
  `oauth2_authorization`, `oauth2_authorization_consent`) are copied from its official
  schema into the same script, with the changes the official files ask for on PostgreSQL
  (`blob` → `text`, `timestamp` → `timestamptz`); never add columns to them. Hibernate runs
  with `ddl-auto=validate`.
- **Tables:** `user_account` (the `User` entity: `user` is reserved in PostgreSQL),
  `application`, `application_client` (links each Spring registered client to its
  application) and `user_access` (one row per user and application; roles in a `TEXT[]`
  column, mapped as `List<String>`, always replaced as a whole list; revoking deletes the row, or
  empties its roles in an application with a default role) and `role_request` (the roles users ask
  for; one row per user, application and role).
- Locally, PostgreSQL runs in Docker via `compose.yaml` (own container, bound to
  `127.0.0.1:5433`, so it doesn't clash with mybudget's on `5432`). `compose.yaml` runs the
  script **only when the data volume is empty**: give every change to `script.sql` as a
  one-off SQL command (`docker compose exec postgres psql -U gatekeeper -d gatekeeper -c "..."`)
  in the PR description, or recreate the volume with `docker compose down -v` (deletes all
  local data).
- **No logic in the database:** only tables, primary keys, foreign keys, `NOT NULL`, unique
  constraints, indexes and enum types for fixed value sets. No triggers, functions or
  business `CHECK`s. If logic in the database seems necessary, ask the user first.
- **Optimistic locking:** `version` column (`@Version`) on every editable table.
- **Dates and time:** timestamps are `TIMESTAMPTZ` stored in UTC.

### Logging and monitoring

- Same setup as mybudget: a `RequestLoggingFilter` gives each request an id (`X-Request-Id`,
  the client's if valid, otherwise a UUID) in the MDC, the response header and every Problem
  Details (`requestId`), and writes one INFO access line per request (method, path without
  query string, status, error code, duration).
- Levels: ERROR for 500 (with stack trace), WARN for 409, INFO for writes and security events
  with **ids only** (`User created: id=…`, `Login succeeded: userId=…`, `Access granted:
  userId=…, application=mybudget`), DEBUG for details. At INFO and above never log personal
  data (emails, names) — a failed login is logged without the email.
- The `local` profile (`application-local.properties`, set by `bootRun`) enables DEBUG and SQL
  statements, without their values (they include password hashes). Request bodies are never
  logged. Never used in production.
- JSON logs (ECS): environment variable `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`.
- Actuator on port `8091`: `health`, `info` (build info), `prometheus`; health details only
  with the `local` profile; histogram buckets for `http.server.requests`.

### Testing

- All generated code must have **unit tests** (JUnit 5 + Mockito). A unit test is simple and
  checks only the class under test; every dependency is mocked. Classes with no logic
  (records, DTOs, exception classes that only hold a message) don't need their own test.
- Security configuration (which endpoint needs which token/role) is tested with standalone
  MockMvc or `spring-security-test` helpers (`jwt()` post-processor), without a database.
- Don't replace the `UserDetailsService` with a `@MockitoBean` in security tests: it is
  registered too late, Spring Boot also creates its default in-memory user store and form
  login uses neither. Use the real `UserService` with a mocked `UserRepository` (see
  `SecurityConfigTest`).
- Integration tests (Testcontainers + PostgreSQL, full login flow) are a future feature; until
  then the browser checks in `e2e/` cover the pages and the login flow.
- GitHub runs the unit tests (`.github/workflows/tests.yml`) on every pull request and on every
  change in `main`. A failed test shows on the pull request but doesn't block the merge.

## CRUD implementation

The first CRUD (Users admin API) becomes the reference pattern; follow it for every later
resource. For a resource `Foo`:

### Entity (`entity/Foo.java`)

- `@Entity`, `@Table(name = "foo")`, `@EntityListeners(AuditingEntityListener.class)`.
- Id: `Long` with `@GeneratedValue(strategy = GenerationType.IDENTITY)`, except `User`,
  whose id is a `UUID` generated by the service (it's shared with the apps).
- Plain getters and setters, no Lombok. No `equals`/`hashCode`/`toString` overrides (and never
  a `toString` that could print a password hash).
- Column names come from the default naming strategy; use `@Column` only for
  `updatable = false` or a `columnDefinition`.
- `@Version private long version;` on editable tables.
- Audit fields: `@CreatedDate @Column(updatable = false) Instant createdAt`,
  `@LastModifiedDate Instant updatedAt`, `@LastModifiedBy String updatedBy` (the acting
  user's id, or `system`). Getters only; `JpaAuditingConfig` fills them.
- Enums: Java enum in `entity/`, mapped with `@Enumerated(EnumType.STRING)`,
  `@JdbcType(PostgreSQLEnumJdbcType.class)` and `@Column(columnDefinition = "<pg_enum>")`.
- Soft delete: `boolean active = true`. No hard delete unless the feature asks for it.
- Map only the columns the feature uses.

### Repository, DTOs, mapper, service, controller

- `extends JpaRepository<Foo, ID>`, derived query methods. Lists are one
  `default Page<Foo> search(<filters>..., Pageable)` method that builds a Specification
  (`JpaSpecificationExecutor`) with each non-null filter; text filters match part of the
  value, ignoring case and accents (`cb.function("public.unaccent", ...)` on both sides:
  `unaccent` is in the `public` schema, not on the connection's search path), with `%`, `_`
  and `\` escaped (see `UserRepository`). A Specification keeps unknown `sort` properties a 400.
- Relations included in every response are loaded without N+1: `@EntityGraph` for single
  relations; collections in a paged list (e.g. a user's grants) load lazily in batches
  (`hibernate.default_batch_fetch_size=100`), because a fetch join on a collection can't be
  paged in the database.
- Records `FooCreateRequest`, `FooUpdateRequest`, one small request per single-field action
  (e.g. `FooActiveRequest`), `FooResponse`. Bean Validation matching the column lengths.
  Update and action requests carry `@NotNull Long version`. Optional text: blank → `null` in
  the compact constructor (tested in `FooRequestsTest`). References use natural keys
  (`applicationCode`), responses embed the related object.
- **Responses never contain secrets** (password hashes, client secrets, tokens).
- MapStruct `FooMapper`: `toResponse`, `toEntity`, `update(..., @MappingTarget)`, explicitly
  ignoring id, relations, `active`, `version` and secrets.
- Service: `@Service`, `@Transactional(readOnly = true)` on the class, `@Transactional` on
  writes, constructor injection. The acting user comes from the token (one `CurrentUser`
  component). Missing resource → `ResourceNotFoundException`; broken rule →
  `BusinessRuleException("<resource>.<problem>", "<English message>", Map.of(...))`; unique
  values checked with `exists...` first. Updates and actions check the version explicitly
  (`ObjectOptimisticLockingFailureException` → 409) and `saveAndFlush`.
- Controller: `@RestController` in `controller/api/`, `/api/v1/foos`, thin. `GET` list → `PagedModel` with
  `@SortDefault`; `GET /{id}`; `POST` → 201; `PUT /{id}` full update with version;
  `PATCH /{id}/<field>` single-field actions (e.g. `/active`); no `DELETE` on soft-deleted
  resources. `@Valid @RequestBody` on bodies.

### Tests

- `FooServiceTest` (`MockitoExtension`, mocks, `lenient()` for the shared `CurrentUser`
  stub): list (filters / empty), get (found / not found), create (ok / invalid), update and
  actions (ok / stale version → 409, nothing saved).
- `FooControllerTest`: standalone MockMvc with the real Jackson config,
  `GlobalExceptionHandler` and `Pageable` support: status codes, JSON fields, query param
  defaults, 400 with `errors`, one mapped exception. Access rules (no token → 401, wrong role
  → 403) are tested where the security config is.
- `FooMapperTest`: mapped fields, ignored fields never copied, secrets never in the response.

### Finishing the feature

1. `./gradlew test` passes.
2. Run the app against the Docker database (`./gradlew bootRun`): it must start
   (`ddl-auto=validate`). Call every endpoint, including the error cases (401, 403, 404, 409,
   422, 400), and the login flow in a browser (`e2e/`, `npm run all`) when the feature
   touches it. Delete any test data afterwards. On Windows (Git Bash), send non-ASCII bodies
   as UTF-8 from a file (`--data-binary @body.json`).
3. Update [INTEGRATION.md](INTEGRATION.md): endpoints, shapes, token claims, rules for apps,
   and every new error code.
4. Add the new endpoints to the Postman collection (`postman/gatekeeper.postman_collection.json`,
   one folder per resource, `{{baseUrl}}`, OAuth2 authorization code + PKCE configured on the
   collection).
