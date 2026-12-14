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
- [x] **Database script:** `user_account` (`user` is reserved in PostgreSQL; UUID id, email
      unique lower case, name, password_hash, active, version, audit), `application` (code
      unique, name, active), `application_client` (client → application link in our own
      table, so Spring's table stays official), `user_access` (user, application, roles as a
      `TEXT[]` column; unique per user and application), Spring Authorization Server's
      official tables. Initial data: the `gatekeeper` application.
- [x] **Signup and login pages:** Thymeleaf pages with Spring Security's form login (CSRF
      token and escaped values without JavaScript; plain HTML and one small CSS file, no
      app branding). Signup (email, name, password; 12–128 characters; new users have no
      access), then back to the login page with "Account created" (the saved request takes
      the user back to the app after login). Login with `DelegatingPasswordEncoder`, inactive
      users can't log in, no user enumeration in errors. Until the authorization server
      exists, a successful login shows a temporary "You are logged in" page.
- [ ] **Authorization server:** Spring Authorization Server with registered clients from the
      database, authorization code + PKCE, OIDC discovery and `userinfo`, JWKS. Access token
      JWT with `sub`, `aud` (application code) and `roles` (only that application's),
      configurable TTL (default 10 minutes). Refresh tokens rotated on every use, also for
      public (browser and Capacitor) clients. Signing key loaded from configuration (keystore
      path and password by environment variables; a dev key for the `local` profile).
      Logout: OIDC RP-initiated logout ends the gatekeeper session and returns to the app.
      To decide: how to issue refresh tokens to public clients (Spring Authorization Server
      doesn't by default) — customization vs a backend-for-frontend.
- [ ] **Access check:** a token is only issued (and refreshed) when the user is active and has
      a grant for the client's application; otherwise the "waiting for access" page (a
      Thymeleaf page, not an error). Revoking a grant or deactivating a user takes effect at
      the next refresh.
- [ ] **First admin:** created by `sql/script.sql`, no startup code and no environment
      variables: an `INSERT` of the admin user (generic email `admin@gatekeeper.local`, bcrypt
      hash of a long random password generated for it, kept in the owner's password manager)
      and its `ADMIN` grant on `gatekeeper`. Once the "Admin API — create and edit users"
      feature adds `password_change_required`, the script sets it to `true` for this admin,
      so the hash in the repository is useless after the first login.
- [ ] **Own API protection and "me":** `/api/v1/**` as a resource server that accepts only
      tokens with `aud = gatekeeper`; `CurrentUser` from `sub`. Endpoints: `GET /me`,
      `PUT /me` (name, with version), `PUT /me/password` (current + new password). 401 without
      token, 403 without the needed role (Problem Details with codes).
- [ ] **Admin API — users:** for `ADMIN` on `gatekeeper`: list users (paged; filters `name`,
      `email`, `active`, `hasAccess` to find users waiting for access), get, deactivate /
      reactivate (`PATCH /users/{id}/active`, soft delete). An admin can't deactivate
      themselves.
- [ ] **Admin API — create and edit users:** for `ADMIN` on `gatekeeper`: create a user
      (email, name and a temporary password; the new user has no access until granted) and
      edit a user's name and email (with version; email unique, stored lower case). A user
      created with a temporary password must change it at the next login before continuing
      (a "change password" page in the login flow; a `password_change_required` column on
      `user_account`). The temporary password is never returned or logged.
      To decide: the admin types the temporary password (same 12–128 policy) or gatekeeper
      generates it; whether it expires.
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
- [ ] **Admin UI:** a small web app in its own repository (a client of the `gatekeeper`
      application, logging in through gatekeeper's login page) for the admin API: users,
      grants and roles, applications and clients. Until then the admin API is used from
      Postman with the authorization code flow.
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
- [ ] **Access log status fix:** when Tomcat refuses a request before it reaches the app (e.g.
      a form body that isn't valid UTF-8), the client gets 400 but `RequestLoggingFilter`
      logs 500, because it treats any exception escaping the chain as a 500. Log the status
      the client really gets.

## Not planned

- Social login (Google, Apple, …): the owner chose simple email + password login.
- Password grant (username and password sent to a token endpoint): removed in OAuth 2.1.
- Storing app-specific user data (e.g. base currency): it stays in each app.
