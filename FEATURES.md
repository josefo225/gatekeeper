# Features

Work on one feature at a time, in the order listed. New features discovered during a session
go into Phase 2 (or into Phase 1 only if the goal can't be met without them).

Status: `[ ]` todo · `[~]` in progress · `[x]` done

## Phase 1 — login, users and access to applications

The goal: users log in to the owner's apps through gatekeeper, and an admin manages users and
their access to each application. **Phase 1 ends with gatekeeper deployed publicly**, so it
also holds everything required before exposing it (security and the deployment guide).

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
- [x] **Authorization server:** Spring Authorization Server with registered clients,
      authorizations and consents in the database, authorization code + PKCE, no consent
      screen (first-party apps), OIDC discovery, `userinfo` and RP-initiated logout
      (`/connect/logout` ends the gatekeeper session and returns to the app), JWKS. Access
      token JWT with `sub`, `aud` (the client's application code) and `roles` (only that
      application's; `[]` without a grant), TTL from `gatekeeper.token.access-ttl` (default
      10 minutes, set on each client when it is registered). ID token with `email` and `name`.
      Signing key from two PEM files (`gatekeeper.jwt.private-key` / `public-key`); the
      `local` profile generates one at startup. CORS for the OAuth2 endpoints from
      `gatekeeper.cors.allowed-origins`. A `TEMPORARY` public `postman` client registered at
      startup in the `local` profile until the admin API for clients exists.
- [x] **Access check:** a token is only issued (and refreshed) when the user is active and has
      a grant for the client's application; otherwise the "waiting for access" page (a
      Thymeleaf page, not an error). Revoking a grant or deactivating a user takes effect at
      the next refresh.
- [x] **First admin:** created by `sql/script.sql`, no startup code and no environment
      variables: an `INSERT` of the admin user (generic email `admin@gatekeeper.local`, bcrypt
      hash of a long random password generated for it, kept in the owner's password manager)
      and its `ADMIN` grant on `gatekeeper`. The script sets `password_change_required` to
      `true` for this admin ("Passwords" feature), so the hash in the repository is useless
      after the first login.
- [x] **Own API protection:** `/api/v1/**` as a resource server that accepts only tokens with
      `aud = gatekeeper`; `CurrentUser` from `sub` (also replaces the `system` auditor). 401
      without token, 403 without the needed role (Problem Details with codes).
- [x] **Admin API — users and grants:** for `ADMIN` on `gatekeeper`, the loop that approves
      new users: list users (paged; filters `name`, `email`, `active`, `hasAccess` to find
      users waiting for access), get, deactivate / reactivate (`PATCH /users/{id}/active`,
      soft delete); grant access to an application with roles, change the roles, revoke
      (`/users/{id}/access/{applicationCode}`). An admin can't deactivate themselves, nor
      remove their own `ADMIN` on `gatekeeper` if they are the last admin.
- [x] **Admin API — applications and clients:** CRUD of applications (code fixed after
      creation, soft delete) and of their OAuth2 clients (client id, redirect URIs, allowed
      scopes, public client with PKCE). The `gatekeeper` application can't be closed.
- [x] **Passwords:** a `password_change_required` column on `user_account`: a user with it
      must change their password at the next login before continuing (a "change password"
      page in the login flow). The script sets it to `true` for the first admin. For `ADMIN`
      on `gatekeeper`: **reset a user's password** (a new temporary password, and the user
      must change it; this is how forgotten passwords are handled in Phase 1). Temporary
      passwords are never returned or logged.
      Decided: the admin types the temporary password (same 12–128 policy; generating it would
      mean returning it) and it doesn't expire (it only works until the forced change). The
      change page asks for the temporary password again (an old session can't set a new
      password without it), and no tokens are issued while the change is pending.
- [x] **Refresh tokens for public clients:** browser and Capacitor clients (public, PKCE) get
      refresh tokens, rotated on every use, and can refresh and revoke them. Spring
      Authorization Server refuses this by default (its refresh token generator skips public
      clients, and its token endpoint only accepts public clients for the PKCE code exchange):
      extend it through its own extension points (a refresh token generator and a public
      client authentication for the refresh and revoke requests), no custom crypto or token
      format. Chosen over a backend-for-frontend, which would complicate every app, and over
      a longer access token lifetime (it would delay revocations and keep a stolen token
      valid longer). Needed by the first app's website, not only by Capacitor apps.
      Decided: 30 days, sliding (every refresh issues a new token valid 30 days from then);
      reuse detection left for Phase 2 ("Refresh token reuse detection").
- [x] **Login protection:** login attempts limited per IP by the reverse proxy (a deployment
      step; no lockout in gatekeeper: locking an email would let anyone lock the admin out),
      failed logins counted (Prometheus counter in `AuthenticationEventLogger`; they are
      already logged), and the same timing for every failed login: Spring checks "disabled"
      before the password, so an inactive user's answer skips the bcrypt time and reveals
      that the account exists (unknown emails are already covered by Spring). Required before
      exposing gatekeeper publicly.
      Done: inactive users are treated as unknown at login (Spring's dummy bcrypt runs for
      them too); counter `gatekeeper.login.attempts` (`result` = `success` / `failure`); the
      per-IP limit is in the deployment checklist.
- [~] **Integration guide and first app:** complete `INTEGRATION.md` (register an app and its
      clients, login flow for web apps (React), token claims, how a Spring resource server
      validates `iss`/`aud` and reads `sub` and `roles`, error codes). Register `mybudget` and
      its web client (the mobile app is the Phase 2 "Mobile app (Capacitor)"). (The mybudget side — resource server, `CurrentUser` from `sub` — is a
      mybudget feature.)
- [ ] **README and deployment guide:** a `README.md` with what the project is, how to
      run it locally, and **every step and setting needed to deploy it**, so no property or
      configuration is forgotten. Every feature that adds something a deployment needs adds
      it to this checklist. So far:
      - Runtime: Java 25; build with `./gradlew bootJar`.
      - Database: own PostgreSQL database `gatekeeper`; run `sql/script.sql` once on the
        empty database (creates the schema, the `unaccent` extension, initial data); later
        schema changes are the one-off SQL commands listed in each PR. `DB_URL` **must**
        end in `?currentSchema=gatekeeper`; `DB_USERNAME`, `DB_PASSWORD`.
      - Issuer: `spring.security.oauth2.authorizationserver.issuer` = the exact public HTTPS
        URL. Behind a reverse proxy, check that redirects keep `https`
        (`server.forward-headers-strategy`).
      - Signing key: create the two PEM files with OpenSSL
        (`openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out private.pem`,
        `openssl pkey -in private.pem -pubout -out public.pem`), private key readable only
        by gatekeeper and never in the repository, **backed up** (losing it invalidates every
        token); set `gatekeeper.jwt.public-key` / `gatekeeper.jwt.private-key` (`file:...`).
      - CORS: `gatekeeper.cors.allowed-origins` = the apps' browser origins.
      - Optional: `gatekeeper.token.access-ttl` (default 10 minutes),
        `gatekeeper.token.refresh-ttl` (default 30 days, sliding). Both are copied to each
        client when it is registered: changing them later doesn't change existing clients.
      - First admin: created by the script; its generated password goes to the owner's
        password manager and must be changed at the first login (`password_change_required`
        is `true` in the script): log in once right after deploying and choose the admin's
        real password, also kept in the password manager.
      - Clients: the script registers the public `postman` client (callback
        `https://oauth.pstmn.io/v1/callback`) to reach the admin API; register the apps' clients
        through the API, then delete `postman` once the Admin UI replaces it (or keep it for
        the admin's own use). Add each web client's origin to `gatekeeper.cors.allowed-origins`.
      - mybudget: as in INTEGRATION.md's example, with the production URL: the `mybudget`
        application, the `mybudget-web` client (redirect `https://<mybudget web>/callback`,
        post-logout `https://<mybudget web>/`), that origin in
        `gatekeeper.cors.allowed-origins`, and the users' `USER` grants. mybudget's backend sets
        gatekeeper's public URL as its `issuer-uri`.
      - Reverse proxy: limit `POST /login` and `POST /signup` per client IP ("Login
        protection"; gatekeeper has no lockout), e.g. about 10 a minute with a small burst,
        answering 429; only `POST`, so the pages themselves still load. With nginx, for example
        (an empty key is not limited):
        `map $request_method $login_key { POST $binary_remote_addr; default ""; }`,
        `limit_req_zone $login_key zone=login:10m rate=10r/m;`, `limit_req_status 429;` and,
        in `location = /login` and `location = /signup`, `limit_req zone=login burst=5 nodelay;`.
        gatekeeper must see the real client IP in its logs (`server.forward-headers-strategy`,
        above).
      - Monitoring: alert on a rise of `gatekeeper_login_attempts_total{result="failure"}`
        (someone guessing passwords).
      - Management port `8091` never public; never activate the `local` profile.
      - JSON logs: `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`.
      - Don't expose gatekeeper publicly before every Phase 1 feature is done.
      To decide: how settings are provided (an external `application.properties`, Spring's
      environment variables, …), together with the deployment target.
- [ ] **Admin UI:** a small web app in its own repository (a client of the `gatekeeper`
        application, logging in through gatekeeper's login page) for the admin API: users,
        grants and roles, password resets, applications and clients. Until then the admin
        API is used from Postman with the authorization code flow.

## Phase 2 — extras

Not needed for the goal; done after gatekeeper is live, in any order the owner chooses.

- [ ] **Admin API — create and edit users:** for `ADMIN` on `gatekeeper`: create a user
      (email, name and a temporary password, with `password_change_required`; no access until
      granted) and edit a user's name and email (with version; email unique, stored lower
      case). In Phase 1 users create their own accounts on the signup page.
- [ ] **"Me" endpoints:** `GET /me`, `PUT /me` (name, with version), `PUT /me/password`
      (current + new password), for any user with a valid token.
- [ ] **Password reset by email:** "forgot password" by email with a single-use, short-lived
      link (self-service; in Phase 1 an admin resets the password). Needs an email sender
      (to decide: SMTP provider).
- [ ] **Mobile app (Capacitor):** the first frontend is web; the mobile app is discussed once
      Phase 1 is done. Register `mybudget-mobile` with a private-scheme redirect (reverse
      domain, e.g. `com.example.mybudget:/callback`, fixed once the app is published), add the
      WebView origins to `gatekeeper.cors.allowed-origins` (`capacitor://localhost`,
      `https://localhost`), and document in `INTEGRATION.md` the login in the system browser,
      catching the redirect (`appUrlOpen`, Android intent filter, iOS URL scheme), storing the
      refresh token in secure storage, and local development on a device (the issuer URL
      must be reachable as is, e.g. `adb reverse tcp:8081 tcp:8081`).
- [ ] **Email verification:** a new user confirms their email before an admin can grant access.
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
- [ ] **Cleanup of expired authorizations:** Spring Authorization Server never deletes rows
      from `oauth2_authorization`; delete the ones whose tokens and codes have all expired, on
      a schedule.
- [ ] **Refresh token reuse detection:** when a refresh token that was already rotated is
      used again (a sign that it was stolen), revoke the whole authorization, since gatekeeper
      can't tell whether the attacker or the app presented it (OAuth security BCP). Spring only
      refuses the old token, so whoever refreshed first keeps working. Needs gatekeeper's own
      table of previous refresh token hashes (Spring's tables get no new columns).
- [ ] **Signing key rotation:** publish a new key next to the old one in `/oauth2/jwks`, sign
      with the new one, remove the old one once every token it signed has expired.

## Not planned

- Social login (Google, Apple, …): the owner chose simple email + password login.
- Password grant (username and password sent to a token endpoint): removed in OAuth 2.1.
- Storing app-specific user data (e.g. base currency): it stays in each app.
