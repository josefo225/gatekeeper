# Features

Work on one feature at a time. New features discovered during a session go into the backlog.

Status: `[ ]` todo · `[~]` in progress · `[x]` done · **(prod)** = required before exposing
gatekeeper publicly

## Backlog

- [x] **Project setup:** Gradle build (Java 25, Spring Boot 4.2, version catalog), base
      package `com.shk.gatekeeper` with the layer packages, `CLAUDE.md`, `INTEGRATION.md`
      (empty guide for apps), Problem Details handler with error `code`s, `args` and
      `requestId` (same as mybudget), fixed English locale (no Jackson config: Spring's
      defaults are enough), JPA auditing (`system` until there is a current user),
      `compose.yaml` (own PostgreSQL container on `127.0.0.1:5433`, database `gatekeeper`),
      empty `sql/script.sql` with the `gatekeeper` schema and `unaccent`. Logging as in
      mybudget (request id filter, access log line, `local` profile set by `bootRun`, ECS by
      environment variable; local body logging skips login, signup, password and `/oauth2/*`)
      and monitoring (actuator on `8091`, Prometheus, build info, health details locally).
      Postman collection and `curl.md` skeletons. Unit tests. CORS comes with the
      authorization server.
- [ ] **Database script:** `user` (UUID id, email unique lower case, name, password_hash,
      active, version, audit), `application` (code unique, name, active), client → application
      link, `user_access` (user, application, roles; unique per user and application), Spring
      Authorization Server's official tables. Initial data: the `gatekeeper` application.
      To decide: roles as a PostgreSQL `TEXT[]` column on `user_access` or one row per role;
      the client → application link as a column in our own table or a client setting.
- [ ] **Signup and login pages:** server-rendered signup (email, name, password; 12–128
      characters; new users have no access) and login pages, `DelegatingPasswordEncoder`,
      inactive users can't log in, no user enumeration in errors, "waiting for access" page.
      To decide: Thymeleaf or plain static pages with Spring Security's form login.
- [ ] **Authorization server:** Spring Authorization Server with registered clients from the
      database, authorization code + PKCE, OIDC discovery and `userinfo`, JWKS. Access token
      JWT with `sub`, `aud` (application code) and `roles` (only that application's),
      configurable TTL (default 10 minutes). Refresh tokens rotated on every use, also for
      public (browser and Capacitor) clients. Signing key loaded from configuration (keystore
      path and password by environment variables; a dev key for the `local` profile).
      To decide: how to issue refresh tokens to public clients (Spring Authorization Server
      doesn't by default) — customization vs a backend-for-frontend.
- [ ] **Access check:** a token is only issued (and refreshed) when the user is active and has
      a grant for the client's application; otherwise the "waiting for access" page. Revoking
      a grant or deactivating a user takes effect at the next refresh.
- [ ] **First admin:** at startup, if no user has `ADMIN` on `gatekeeper`, create one from
      `GATEKEEPER_ADMIN_EMAIL` / `GATEKEEPER_ADMIN_PASSWORD` (fail to start if missing), with
      that grant. Logged with the user id only.
- [ ] **Own API protection and "me":** `/api/v1/**` as a resource server that accepts only
      tokens with `aud = gatekeeper`; `CurrentUser` from `sub`. Endpoints: `GET /me`,
      `PUT /me` (name, with version), `PUT /me/password` (current + new password). 401 without
      token, 403 without the needed role (Problem Details with codes).
- [ ] **Admin API — users:** for `ADMIN` on `gatekeeper`: list users (paged; filters `name`,
      `email`, `active`, `hasAccess` to find users waiting for access), get, deactivate /
      reactivate (`PATCH /users/{id}/active`, soft delete). An admin can't deactivate
      themselves.
- [ ] **Admin API — applications and clients:** CRUD of applications (code fixed after
      creation, soft delete) and of their OAuth2 clients (client id, redirect URIs, allowed
      scopes, public client with PKCE). The `gatekeeper` application can't be closed.
- [ ] **Admin API — grants:** grant access to an application with roles, change the roles,
      revoke (`/users/{id}/access/{applicationCode}`). An admin can't remove their own `ADMIN`
      on `gatekeeper` if they are the last admin.
- [ ] **Integration guide and first app:** complete `INTEGRATION.md` (register an app and its
      clients, login flow for React and Capacitor, token claims, how a Spring resource server
      validates `iss`/`aud` and reads `sub` and `roles`, error codes). Register `mybudget` and
      its clients. (The mybudget side — resource server, `CurrentUser` from `sub` — is a
      mybudget feature.)
- [ ] **Login protection (prod):** limit failed logins per email and per IP (temporary
      lockout), log and count failed logins (Prometheus metric), same timing for unknown and
      known emails.
- [ ] **Password reset (prod):** "forgot password" by email with a single-use, short-lived
      link. Needs an email sender (to decide: SMTP provider).
- [ ] **Email verification:** a new user confirms their email before an admin can grant access.
- [ ] **Admin UI:** a small web app (a gatekeeper client) for the admin API; until then the
      admin API is used from Postman with the authorization code flow.
- [ ] **Audit log:** who granted, revoked, deactivated, when (admin actions), stored and
      queryable.
- [ ] **Service-to-service tokens:** client credentials grant for backends that call other
      apps without a user.
- [ ] **Instant revocation:** revoke access tokens before they expire (token introspection or
      a deny list). Only if the short access token TTL proves not enough.
- [ ] **Multi-factor login:** TOTP as a second factor.
- [ ] **Integration tests:** whole system against a real PostgreSQL with Testcontainers,
      including the full login and token flow.
- [ ] **Monitoring dashboards:** Prometheus and Grafana (shared with the other apps' feature).

## Not planned

- Social login (Google, Apple, …): the owner chose simple email + password login.
- Password grant (username and password sent to a token endpoint): removed in OAuth 2.1.
- Storing app-specific user data (e.g. base currency): it stays in each app.
