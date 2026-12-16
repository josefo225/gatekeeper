# gatekeeper — integration guide

How an app (backend and frontend) connects to gatekeeper, the identity service shared by all
the owner's apps. gatekeeper owns the users, their login and their access to each app; apps
never see passwords or user tables, they trust gatekeeper's signed tokens (OAuth 2.1 /
OpenID Connect).

This guide grows with each feature. Sections marked *(coming)* are not available yet.

## Basics

- **Issuer URL (local):** `http://localhost:8081`. Apps configure it as their issuer; it must be
  the exact URL apps and browsers use.
- **gatekeeper API:** `http://localhost:8081/api/v1/...` (JSON). The OAuth2/OIDC endpoints
  (`/oauth2/*`, `/.well-known/*`, `/userinfo`) keep their standard paths and error format.
- **Request id:** every response has an `X-Request-Id` header. A client may send its own
  (up to 64 characters of `A-Z a-z 0-9 . _ -`); otherwise gatekeeper generates a UUID. Show it
  with an error as a reference for support: it finds the request in the server logs.
- **Monitoring** runs on its own port (`8091` locally) and is never public.

## Accounts

- **Users sign up and log in on gatekeeper's own pages** (`/signup`, `/login`). Apps never
  show a login or signup form and never receive a password: they send the user to gatekeeper
  (see *Login flow*) and get tokens back.
- A new account has **no access to any app** until an admin grants it.
- The **user id** (a UUID) is what identifies a user in every app; it's the tokens' `sub`.
  Emails can change, so apps must never use the email as the user's key.
- **Forgotten passwords:** for now an admin sets a temporary password (see *Admin API —
  users and grants*) and gives it to the user. At the next login gatekeeper's **"change
  password" page** asks for it and for a new password before the user continues to the app.
  Apps do nothing for this: it happens inside the login flow.
- **Too many attempts:** login and signup attempts are limited per IP address (by the
  reverse proxy in front of gatekeeper); past the limit the page answers `429 Too Many
  Requests` for a while. There is no account lockout.
- The pages are English only and show no app branding.

## Registering an app

An admin registers each app through the admin API (see *Admin API — applications and
clients*), usually from Postman:

1. **Create the application** with a stable `code` (e.g. `mybudget`): it becomes the access
   token's `aud`, which your backend checks, and it can never change.
2. **Register one client per frontend** (e.g. `mybudget-web`, `mybudget-mobile`), with its exact
   redirect URIs and post-logout redirect URIs:
   - web: `https://...` (plain `http://` only on `localhost` / `127.0.0.1`, for development);
   - Capacitor / native: a private scheme in reverse domain form, e.g.
     `com.example.mybudget:/callback` (RFC 8252).
   Scopes: `openid` (required), `profile`, `email`. Clients are always public with PKCE.
3. **Ask for the web origins to be added** to `gatekeeper.cors.allowed-origins` (a deployment
   setting) so the browser can call the token endpoint.
4. **Grant users access** to the application with their roles (users admin API).

Closing an application (`active = false`) stops all its clients from getting or refreshing
tokens (`invalid_client`); grants are kept, so reopening it restores access.

## Login flow (React and Capacitor)

Standard **OAuth 2.1 authorization code + PKCE** with OpenID Connect. Use a certified
OIDC/OAuth library (e.g. `oidc-client-ts` for React; for Capacitor, a library that opens the
**system browser**, never an embedded WebView) instead of writing the flow by hand.

- **Discovery:** `{issuer}/.well-known/openid-configuration` lists every endpoint; libraries
  configure themselves from it. Locally the issuer is `http://localhost:8081`.
- **Client:** each app has a **public** client (no secret) registered in gatekeeper, with its
  exact redirect URIs and post-logout redirect URIs. PKCE (`S256`) is **required**. There is
  no consent screen (all apps are first-party). See *Registering an app*.
- **Access:** a user gets tokens for your app only while their account is active and an
  admin has granted them access to your application. A logged-in user without access sees
  gatekeeper's **"waiting for access" page** and is **not** sent back to your app (new users
  have no access until an admin grants it). If access is revoked between the login and the
  code exchange, the token request fails with `invalid_grant`: start the login again.
- **Temporary password:** a user whose password an admin has reset sees the "change
  password" page after logging in and only comes back to your app (with a code) once they've
  chosen a new password. Until then they get no tokens: a token request (or refresh) fails
  with `invalid_grant`, also for a session that was open before the reset.
- **Scopes:** `openid` always; add `profile` for `name` and `email` for `email` in the ID
  token and `userinfo`.
- **The flow:** the app sends the browser to `/oauth2/authorize`; gatekeeper shows its login
  page if there's no gatekeeper session yet (one session serves every app), then redirects
  back to the app's redirect URI with a `code` and the `state`. The app exchanges the code
  at `/oauth2/token` with its `code_verifier`. A code works **once** and for a few minutes;
  using it twice also **revokes the tokens issued from it**.
- **Access token lifetime:** 10 minutes. Refresh it before it expires (OIDC libraries do it
  for you, e.g. `automaticSilentRenew` with refresh tokens in `oidc-client-ts`).
- **Refresh tokens:** the code exchange also returns a `refresh_token` (web and Capacitor
  apps alike; no secret needed). To refresh:
  `POST /oauth2/token` with `grant_type=refresh_token`, `refresh_token` and `client_id`
  (form encoded, from the app's origin). The answer has a new access token, a new ID token
  (with `openid`) and a **new refresh token**: store it and drop the old one, which no
  longer works (`invalid_grant`). A refresh token lasts **30 days from its last use**, so an
  app used at least once a month keeps its login. Every refresh checks the user's access
  again: if they were deactivated, lost access, have a pending password reset or the
  refresh token expired, it fails with `invalid_grant` — start the login flow again. Keep
  the refresh token out of reach of other code (e.g. in memory or the platform's secure
  storage on Capacitor; avoid `localStorage` if you can).
- **Logout:** first **revoke the refresh token** (`POST /oauth2/revoke` with `token`,
  `token_type_hint=refresh_token` and `client_id`; it also ends the access token), then send
  the browser to `end_session_endpoint` (`/connect/logout`) with `id_token_hint` (the ID
  token) and a registered `post_logout_redirect_uri`. That ends the gatekeeper session (the
  user must log in again in every app) and returns to the app. Ending the session alone does
  **not** invalidate refresh tokens: an app that skips the revocation stays logged in.
- **CORS:** the token exchange happens from the app's origin. gatekeeper only accepts origins
  in its `gatekeeper.cors.allowed-origins` setting (locally `http://localhost:5173`): ask for
  each app's origins to be added.
- Errors from these endpoints use the standard OAuth2 format (`{"error": "invalid_grant"}`),
  not the Problem Details of gatekeeper's API.

## Tokens and claims

All tokens are JWTs signed with RS256. The public keys are at `/oauth2/jwks`; each token's
header `kid` names the key that signed it.

**Access token** (send it to your API as `Authorization: Bearer <token>`):

| Claim | Value |
|---|---|
| `sub` | The **user id** (UUID). The only key to identify the user in your data. |
| `aud` | Your **application code**, e.g. `mybudget`. A single value can be a plain string or a one-item array (both are valid JWT); libraries accept both. |
| `roles` | The user's role names **in your application only**, e.g. `["USER"]`. A user without access gets no token at all. |
| `scope` | The granted scopes, e.g. `["openid","profile","email"]`. |
| `iss` | The issuer, e.g. `http://localhost:8081`. |
| `iat`, `nbf`, `exp`, `jti` | Standard. `exp` is 10 minutes after `iat`. |

No personal data in the access token. **ID token** (for the frontend only, never sent to APIs):
`sub`, `aud` = the client id, `email` (scope `email`), `name` (scope `profile`), `sid`,
`auth_time`. `userinfo` returns the same `sub`, `email` and `name`.

## Validating tokens in a Spring resource server

```properties
# The issuer: Spring reads discovery and the JWKS from it, and checks iss, signature, exp.
spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:8081
# Your application code: tokens for other apps are rejected.
spring.security.oauth2.resourceserver.jwt.audiences=mybudget
```

- The user id is `jwt.getSubject()` (a UUID string); store it as the user's id in your data.
- Roles come from the `roles` claim. To use them with `hasRole(...)`, map them, e.g.
  `JwtGrantedAuthoritiesConverter` with `setAuthoritiesClaimName("roles")` and
  `setAuthorityPrefix("ROLE_")`.
- Validate every request; never trust the frontend's copy of the claims.

## Calling gatekeeper's API

gatekeeper's own API (`/api/v1/...`) is protected exactly like an app's API: send an access
token issued for the **`gatekeeper` application** (`aud = gatekeeper`, i.e. from a client
registered under the `gatekeeper` application, such as the admin UI's) as
`Authorization: Bearer <token>`. Tokens issued for other apps (e.g. `aud = mybudget`) are
refused, even if the user is an admin. The login session cookie is not accepted: always a token.

- `/api/v1/me/...` (the user's own data): any valid token.
- Every other endpoint is administration: the token's `roles` must include `ADMIN`.
- No CSRF token is needed (the token travels in a header, never automatically).
- **401** `auth.unauthenticated`: no token, or a malformed, expired, wrongly signed or other
  app's token (the response doesn't say which). Start the login again to get a new token.
  The `WWW-Authenticate: Bearer ...` header is also set, as the standard asks.
- **403** `auth.forbidden`: a valid token without the role the endpoint needs.
- A user's roles are read from the token: a change in their grant applies to the next token
  (at most 10 minutes later).

## Admin API — users and grants

For the admin UI (a client of the `gatekeeper` application); every endpoint needs `ADMIN`.
The admin approves new users by granting them access to an application. Base path
`/api/v1/users`. Locally, the OpenAPI description is at `/v3/api-docs` and Swagger UI at
`/swagger-ui.html` (not published in production).

| Method | Path | Body | Result |
|---|---|---|---|
| `GET` | `/users` | — | Page of users. Filters: `name`, `email` (part of the value, ignoring case and accents), `active`, `hasAccess` (`false` = waiting for access). `page`, `size` (default 20, max 100), `sort` (default `name`) |
| `GET` | `/users/{id}` | — | One user |
| `PATCH` | `/users/{id}/active` | `{ "active": false, "version": 3 }` | Deactivate / reactivate (soft delete); returns the user |
| `PUT` | `/users/{id}/password` | `{ "temporaryPassword": "...", "version": 3 }` | Reset the password; returns the user (never the password) |
| `POST` | `/users/{id}/access` | `{ "applicationCode": "mybudget", "roles": ["USER"] }` | Grant access → `201` with the grant |
| `PUT` | `/users/{id}/access/{applicationCode}` | `{ "roles": ["USER", "OWNER"], "version": 0 }` | Replace the roles; returns the grant |
| `DELETE` | `/users/{id}/access/{applicationCode}` | — | Revoke → `204` |

A user (a page is `{ "content": [...], "page": { "size", "number", "totalElements", "totalPages" } }`):

```json
{ "id": "3f1c2a9e-...", "email": "ana@example.com", "name": "Ana", "active": true, "passwordChangeRequired": false,
  "version": 3, "createdAt": "2026-12-15T10:00:00Z", "updatedAt": "...", "updatedBy": "<user id or system>",
  "access": [ { "application": { "code": "mybudget", "name": "My Budget" }, "roles": ["USER"],
                "version": 0, "createdAt": "...", "updatedAt": "...", "updatedBy": "..." } ] }
```

- **`version`:** send back the `version` you read (the user's for `/active` and `/password`, the grant's for
  roles). If someone changed it in between: `409 conflict.version`; reload and retry.
- **Roles:** 1–20 names, each 1–50 characters, free text (each app decides what they mean).
  Surrounding spaces and duplicates are removed; the order is kept.
- **Rules:** an admin can't deactivate themselves (`user.selfDeactivation`); the last active
  admin can't lose `ADMIN` on `gatekeeper` (`access.lastAdmin`): grant it to someone else first.
- **When it applies:** deactivating a user, revoking access or changing roles applies to the
  user's next token (login or refresh), at most 10 minutes later. A deactivated user can't log
  in; their id stays valid in the apps' data.
- **Password reset** (how forgotten passwords are handled for now): the admin chooses a
  temporary password (12–128 characters, no other rules; field errors `NotNull`, `Size`) and
  gives it to the user through a safe channel. gatekeeper never generates, returns or logs
  it. The user's old password stops working at once, `passwordChangeRequired` becomes `true`
  and the user gets no tokens until they choose a new password at their next login (the
  temporary password doesn't expire). Their open sessions are sent to the change page too.
- Responses never contain passwords or password hashes.

## Admin API — applications and clients

For the admin UI; every endpoint needs `ADMIN`. Applications are identified by their `code`,
clients by their `clientId`. Base path `/api/v1/applications`.

| Method | Path | Body | Result |
|---|---|---|---|
| `GET` | `/applications` | — | Page of applications. Filters: `name` (part of the code or name, ignoring case and accents), `active`. Default sort `code` |
| `GET` | `/applications/{code}` | — | One application |
| `POST` | `/applications` | `{ "code": "mybudget", "name": "My Budget" }` | Create → `201` |
| `PUT` | `/applications/{code}` | `{ "name": "My Budget", "version": 0 }` | Rename (the code never changes) |
| `PATCH` | `/applications/{code}/active` | `{ "active": false, "version": 1 }` | Close / reopen (soft delete) |
| `GET` | `/applications/{code}/clients` | — | The application's clients: a plain array, sorted by `clientId` |
| `GET` | `/applications/{code}/clients/{clientId}` | — | One client |
| `POST` | `/applications/{code}/clients` | see below | Register → `201` |
| `PUT` | `/applications/{code}/clients/{clientId}` | same, without `clientId` | Replace name, URIs and scopes |
| `DELETE` | `/applications/{code}/clients/{clientId}` | — | Delete → `204` |

```json
{ "clientId": "mybudget-web", "name": "My Budget (web)",
  "redirectUris": ["https://budget.example.com/callback"],
  "postLogoutRedirectUris": ["https://budget.example.com/"],
  "scopes": ["openid", "profile", "email"] }
```

An application: `code`, `name`, `active`, `version`, `createdAt`, `updatedAt`, `updatedBy`. A
client: the fields above (lists sorted) plus `application: { code, name }` and `createdAt`.

- **Application `code`:** 2–50 characters, lower case letters, digits and `-`, starting with a
  letter. Fixed after creation. The `gatekeeper` application can't be closed.
- **`clientId`:** 2–100 characters, lower case letters, digits and `-`. Fixed after creation.
- **Redirect URIs:** 1–5 (post-logout: 0–5), up to 190 characters each, absolute, without
  `#fragment` or commas; `https`, `http` only for `localhost` / `127.0.0.1` / `[::1]`, or a
  private scheme with a dot (`com.example.app:/callback`). Matched exactly at login.
- **Scopes:** `openid` (required), `profile`, `email`.
- Clients are always public (no secret), PKCE required, no consent screen; their access token
  lifetime is gatekeeper's setting when they are registered. They have **no `version`** (the
  last change wins), and **deleting is final**: the client's tokens stop working at
  `userinfo` and refresh at once (access tokens already issued stay valid until they expire,
  at most 10 minutes).
- A client can't move to another application, and applications are never deleted.
- **Bootstrap:** every installation starts with the `postman` client of the `gatekeeper`
  application (from `sql/script.sql`), so the admin API can be used from Postman. It can be
  deleted like any client once it is no longer needed.

## Error codes and translation

gatekeeper's API only writes English. **Clients translate every message shown to the user**,
using the `code` of the error (never by parsing the English text). Errors follow RFC 9457
Problem Details (`application/problem+json`):

```json
{ "status": 404, "title": "Not Found", "detail": "User with id 3f1c... was not found",
  "code": "user.notFound", "args": { "id": "3f1c..." },
  "requestId": "3f1c2a9e-7b4d-4c1e-9a2f-5d6e8b0c1a23" }
```

- `code` — stable key to look up in the client's language files.
- `args` — values to insert in the translated message (only when the message has them).
- `detail` — English text; use it only as a fallback for a code the client doesn't know yet
  (and log that code).
- `requestId` — the request's id, also in the `X-Request-Id` header. Not translated.

Validation errors (`request.validation`) list each invalid field with the rule that failed
and its limits, to show next to the field:

```json
{ "status": 400, "code": "request.validation",
  "errors": {
    "name":     { "code": "NotBlank", "message": "must not be blank" },
    "password": { "code": "Size", "message": "size must be between 12 and 128",
                  "args": { "min": 12, "max": 128 } } } }
```

**Error codes**

| Code | Status | `args` | Meaning |
|---|---|---|---|
| `request.validation` | 400 | — | Invalid body; see `errors` |
| `request.invalidSort` | 400 | `property` | Unknown `sort` property |
| `auth.unauthenticated` | 401 | — | No valid access token for gatekeeper's API (missing, expired, invalid or for another app); log in again |
| `auth.forbidden` | 403 | — | The token lacks the role the endpoint needs |
| `request.invalid` | 4xx | — | Any other invalid request (malformed JSON, unknown enum value, wrong parameter type, method not allowed, unknown path) |
| `user.notFound` | 404 | `id` | Unknown user |
| `application.notFound` | 404 | `id` (the application code) | Unknown application |
| `access.notFound` | 404 | `id` (the application code) | The user has no access to that application |
| `access.exists` | 422 | `applicationCode` | The user already has access to that application; change its roles instead |
| `access.lastAdmin` | 422 | — | The last active admin can't lose `ADMIN` on `gatekeeper` |
| `user.selfDeactivation` | 422 | — | Admins can't deactivate their own account |
| `application.codeTaken` | 422 | `code` | An application with that code already exists |
| `application.gatekeeperRequired` | 422 | — | The `gatekeeper` application can't be closed |
| `application.inactive` | 422 | `applicationCode` | The application is closed: no new clients |
| `client.notFound` | 404 | `id` (the client id) | Unknown client, or not one of that application's |
| `client.clientIdTaken` | 422 | `clientId` | A client with that id already exists |
| `client.invalidRedirectUri` | 422 | `uri` | The redirect URI breaks the rules (see the admin API) |
| `client.invalidScope` | 422 | `scope` | Unknown scope, or `openid` missing |
| `conflict.version` | 409 | — | Changed by someone else; reload and retry |
| `conflict.data` | 409 | — | Conflicts with existing data; reload and retry |
| `server.error` | 500 | — | Unexpected error |

Not-found codes always follow `<resource>.notFound` with `args.id`.

**Field rule codes** (in `errors`)

| Code | `args` | Meaning |
|---|---|---|
| `NotBlank` | — | Required text, can't be empty |
| `NotNull` | — | Required value |
| `NotEmpty` | — | Required list, can't be empty |
| `Pattern` | `regexp` | Text with the wrong format (e.g. a code with spaces or capitals) |
| `Size` | `min`, `max` | Text length between `min` and `max` |
