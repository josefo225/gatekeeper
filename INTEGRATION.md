# gatekeeper — integration guide

How an app (backend and frontend) connects to gatekeeper, the identity service shared by all
the owner's apps. gatekeeper owns the users, their login and their access to each app; apps
never see passwords or user tables, they trust gatekeeper's signed tokens (OAuth 2.1 /
OpenID Connect).

It covers **web apps** (a React frontend with a Spring backend, e.g. mybudget). Mobile apps
(Capacitor) come later: their login differs (system browser, private-scheme redirect).

## Checklist for a new app

1. **gatekeeper (an admin, from Postman or the admin UI):** create the application, register
   its web client, and choose how users get access: by hand, or with a default role (see
   *Registering an app* and *How users get roles*). Ask for the web origin to be
   added to `gatekeeper.cors.allowed-origins` (a deployment setting).
2. **Backend:** an OAuth2 resource server with gatekeeper as issuer and your application code
   as audience; the user id is the token's `sub`, roles come from `roles` (see *Validating
   tokens in a Spring resource server*). No user table, no passwords. Its own CORS must allow
   the frontend's origin with the `Authorization` header.
3. **Frontend:** log in with `oidc-client-ts` (authorization code + PKCE), send the access token
   to your backend, refresh it with the refresh token, revoke it at logout (see *Login flow*).
4. **Errors:** translate gatekeeper's API errors by `code`; handle the OAuth2 errors of the
   token endpoint (see *OAuth2 errors in apps*).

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
- A new account has **no access to any app**. Each app gets its users in one of three ways (see
  *How users get roles*): an admin grants the access by hand, an admin approves the request that
  the first login creates, or the first login gives it at once.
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
2. **Register one client per frontend** (e.g. `mybudget-web`), with its exact redirect URIs
   and post-logout redirect URIs: `https://...` (plain `http://` only on `localhost` /
   `127.0.0.1`, for development). Scopes: `openid` (required), `profile`, `email`. Clients
   are always public with PKCE.
3. **Ask for the web origins to be added** to `gatekeeper.cors.allowed-origins` (a deployment
   setting) so the browser can call the token endpoint.
4. **Choose how users get roles** (see *How users get roles*), or grant each user access to the
   application by hand (users admin API).

Registrations are **data, not configuration**: each environment (local, production) gets its
own, with its own URLs, done through the admin API.

**Example: mybudget, locally** (Vite dev server on `http://localhost:5173`; Postman requests in
the *Applications*, *Clients* and *Users* folders, as an admin):

1. `POST /api/v1/applications`
   `{ "code": "mybudget", "name": "My Budget" }`
2. `POST /api/v1/applications/mybudget/clients`
   ```json
   { "clientId": "mybudget-web", "name": "My Budget (web)",
     "redirectUris": ["http://localhost:5173/callback"],
     "postLogoutRedirectUris": ["http://localhost:5173/"],
     "scopes": ["openid", "profile", "email"] }
   ```
3. `http://localhost:5173` is already in the local `gatekeeper.cors.allowed-origins`.
4. For each user who signed up and waits for access (`GET /api/v1/users?hasAccess=false`):
   `POST /api/v1/users/{id}/access` `{ "applicationCode": "mybudget", "roles": ["USER"] }`.
   mybudget decides what its role names mean.

**Example: tetrapod, locally** (Vite dev server on `http://localhost:5176`, already in the local
`gatekeeper.cors.allowed-origins`): players enter alone or wait for an admin, and ask to be organizers.

1. `POST /api/v1/applications` `{ "code": "tetrapod", "name": "Tetrapod" }`
2. `POST /api/v1/applications/tetrapod/clients`
   ```json
   { "clientId": "tetrapod-web", "name": "Tetrapod (web)",
     "redirectUris": ["http://localhost:5176/callback"],
     "postLogoutRedirectUris": ["http://localhost:5176/"],
     "scopes": ["openid", "profile", "email"] }
   ```
3. `PUT /api/v1/applications/tetrapod/roles`
   `{ "defaultRole": "PLAYER", "automaticAccess": false, "requestableRoles": ["ORGANIZER"], "version": 0 }`.
   With `automaticAccess: true`, new players enter without waiting. Send the `version` you read.

Closing an application (`active = false`) stops all its clients from getting or refreshing
tokens (`invalid_client`); grants are kept, so reopening it restores access.

## How users get roles

Each application has three settings (`PUT /api/v1/applications/{code}/roles`, for an admin). All are
off in a new application, where an admin grants every access by hand:

| Setting | Meaning |
|---|---|
| `defaultRole` | The role of a new user who logs in to the app (e.g. `PLAYER`); `null`: none |
| `automaticAccess` | `true`: the new user gets the default role at the login and enters. `false`: the login creates a **request** for it and the user sees "waiting for access" until an admin approves it |
| `requestableRoles` | The roles a user may ask for on gatekeeper's page (e.g. `["ORGANIZER"]`) |

- **The switch can change at any time**, with no deployment. Turned on, the users who were waiting
  enter at their next login. Turned off, the users who already entered keep their access.
- **Only for users with nothing in the application.** If an admin gave roles by hand, gatekeeper
  adds nothing. A user an admin rejected or removed never gets in alone, with the switch on or off.
  One exception: a user who never had a request and is removed while the application has **no**
  default role is forgotten, and looks like a new user if you set a default role later. So set it
  before the first user and never clear it: to close the door, turn the switch off.
- The `gatekeeper` application refuses these settings: its roles are only granted by an admin.

**Asking for a role.** Your app only needs a link (open it in a new tab):

```
{issuer}/request-role?application=tetrapod&role=ORGANIZER
```

- A user who isn't logged in logs in or signs up first and comes back to the page. A new user also
  gets the default role there when the access is automatic.
- The user can write why they need it (optional, up to 300 characters) and sends the request. The
  page then says that an administrator has to approve it, also after a rejection: your app can't
  know the answer. There is one request per user and role. Nobody is notified: an admin looks at the list.
- **Approving adds the role** and keeps the ones the user had (a new user also gets the default role).
  It arrives in the next token: at most 10 minutes later, or at once with a new login.
- **The link can only ask, never give.** A role that isn't in `requestableRoles`, or an unknown or
  closed application, shows "This role can't be requested" (`404`), whatever the user writes in it.
- **Your backend must still check the role in every request** (`roles` in the access token).
  Hiding a button in the frontend protects nothing.

## Login flow (web apps)

Standard **OAuth 2.1 authorization code + PKCE** with OpenID Connect. Use a certified
OIDC/OAuth library (`oidc-client-ts` for React, see *React setup* below) instead of writing
the flow by hand.

- **Discovery:** `{issuer}/.well-known/openid-configuration` lists every endpoint; libraries
  configure themselves from it. Locally the issuer is `http://localhost:8081`.
- **Client:** each app has a **public** client (no secret) registered in gatekeeper, with its
  exact redirect URIs and post-logout redirect URIs. PKCE (`S256`) is **required**. There is
  no consent screen (all apps are first-party). See *Registering an app*.
- **Access:** a user gets tokens for your app only while their account is active and they have
  access to your application. A logged-in user without access sees
  gatekeeper's **"waiting for access" page** and is **not** sent back to your app (a new user
  sees it unless your app has automatic access, see *How users get roles*). If access is revoked between the login and the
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
- **Refresh tokens:** the code exchange also returns a `refresh_token` (web apps
  are public clients: no secret needed). To refresh:
  `POST /oauth2/token` with `grant_type=refresh_token`, `refresh_token` and `client_id`
  (form encoded, from the app's origin). The answer has a new access token, a new ID token
  (with `openid`) and a **new refresh token**: store it and drop the old one, which no
  longer works (`invalid_grant`). A refresh token lasts **30 days from its last use**, so an
  app used at least once a month keeps its login. Every refresh checks the user's access
  again: if they were deactivated, lost access, have a pending password reset or the
  refresh token expired, it fails with `invalid_grant` — start the login flow again. Keep
  the tokens out of reach of other code: in memory if you can, never in `localStorage`.
- **Logout:** first **revoke the refresh token** (`POST /oauth2/revoke` with `token`,
  `token_type_hint=refresh_token` and `client_id`; it also ends the access token), then send
  the browser to `end_session_endpoint` (`/connect/logout`) with `id_token_hint` (the ID
  token) and a registered `post_logout_redirect_uri`. That ends the gatekeeper session (the
  user must log in again in every app) and returns to the app. Ending the session alone does
  **not** invalidate refresh tokens: an app that skips the revocation stays logged in.
- **CORS:** the token exchange happens from the app's origin. gatekeeper only accepts origins
  in its `gatekeeper.cors.allowed-origins` setting (locally `http://localhost:5173`, mybudget's
  web app, `http://localhost:5174`, gatekeeper's admin UI, `http://localhost:5175`,
  myhealth's web app, and `http://localhost:5176`, tetrapod's web app): ask for each app's origins to be added. The same origins may call
  gatekeeper's API (see *Calling gatekeeper's API*).
- Errors from these endpoints use the standard OAuth2 format (`{"error": "invalid_grant"}`),
  not the Problem Details of gatekeeper's API (see *OAuth2 errors in apps*).

### React setup

`oidc-client-ts` (directly, or through `react-oidc-context`, which wraps it) does the PKCE
code flow, the refresh and the logout. One `UserManager` for the whole app:

```ts
import { InMemoryWebStorage, UserManager, WebStorageStateStore } from 'oidc-client-ts';

export const userManager = new UserManager({
  authority: 'http://localhost:8081',               // gatekeeper's issuer, per environment
  client_id: 'mybudget-web',
  redirect_uri: 'http://localhost:5173/callback',   // exactly as registered
  post_logout_redirect_uri: 'http://localhost:5173/',
  response_type: 'code',                            // PKCE is added automatically
  scope: 'openid profile email',
  automaticSilentRenew: true,                       // refreshes with the refresh token before expiry
  revokeTokensOnSignout: true,                      // revokes the refresh token at logout
  userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
});
```

- **Log in:** `userManager.signinRedirect({ state: location.pathname })` sends the browser to
  gatekeeper.
- **Callback route** (`/callback`): `const user = await userManager.signinRedirectCallback()`,
  then navigate to `user.state` (where the user was). Show a spinner meanwhile.
- **Calling your API:** `Authorization: Bearer ${user.access_token}`. On a `401` from your
  backend, try `userManager.signinSilent()` once (a refresh), then `signinRedirect()`.
- **Renewal failed** (`userManager.events.addSilentRenewError`): the refresh token is no
  longer valid (expired, revoked, access lost): clear the user and show "Log in".
- **Tokens in memory** are lost on a page reload: call `signinRedirect()` again; gatekeeper's
  session (a cookie on gatekeeper's own domain) brings the user back at once, without the
  password. (`sessionStorage` would survive reloads but is readable by any script on the
  page; prefer memory.)
- **Waiting for access:** a user without a grant stays on gatekeeper's "waiting for access"
  page and never comes back to your callback. Your app just keeps showing "Log in"; once an
  admin grants access, logging in returns straight to the app.
- **Log out:** `userManager.signoutRedirect()`. With `revokeTokensOnSignout` it first revokes
  the tokens, then goes to gatekeeper's `end_session_endpoint` with the ID token and the
  `post_logout_redirect_uri`, and gatekeeper sends the browser back to your app.
- **User's name and email:** from `user.profile` (the ID token: `name`, `email`). For your
  backend, only the access token's `sub`.

## OAuth2 errors in apps

The token endpoint (`/oauth2/token`) answers errors as `{"error": "..."}` (maybe with an
`error_description`, never meant for users). What to do:

| `error` | Status | When | What the app does |
|---|---|---|---|
| `invalid_grant` | 400 | The code was already used, expired or doesn't match the PKCE verifier; the refresh token was already used, revoked or expired; the user was deactivated, lost access to your application or must change a temporary password | Clear the tokens and start the login again (`signinRedirect`) |
| `invalid_client` | 401 | Unknown `client_id`, or your application was closed by an admin | Configuration problem or app closed: show "not available", don't loop on login |
| `invalid_request` | 400 | A parameter is missing or repeated | A bug in the app |
| `invalid_scope` | 400 | A scope the client isn't registered for | A bug in the app's configuration |

On the **authorization endpoint** (`/oauth2/authorize`), an unknown `client_id` or a
`redirect_uri` that isn't registered exactly shows an error on gatekeeper's side (it never
redirects to an unknown address). Other errors come back to your redirect URI as
`?error=...&state=...` (e.g. `invalid_request` without PKCE); `signinRedirectCallback()`
throws them.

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

With `spring-boot-starter-security-oauth2-resource-server`, the API's filter chain (the
roles become `ROLE_*` authorities, so `hasRole("USER")` works):

```java
@Configuration
public class SecurityConfig {

	@Bean
	SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
		http
				.securityMatcher("/api/**")
				.authorizeHttpRequests(auth -> auth.anyRequest().hasRole("USER"))
				.oauth2ResourceServer(resourceServer -> resourceServer
						.jwt(jwt -> jwt.jwtAuthenticationConverter(rolesConverter())))
				// Tokens travel in a header, never automatically: no session, no CSRF.
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.csrf(csrf -> csrf.disable());
		return http.build();
	}

	/** gatekeeper's "roles" claim (e.g. ["USER"]) as ROLE_USER, ... */
	static JwtAuthenticationConverter rolesConverter() {
		JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
		roles.setAuthoritiesClaimName("roles");
		roles.setAuthorityPrefix("ROLE_");
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(roles);
		return converter;
	}
}
```

The user id, for services and auditing:

```java
@Component
public class CurrentUser {

	/** The token's sub: the user id, the same in every app. */
	public UUID id() {
		if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token) {
			return UUID.fromString(token.getToken().getSubject());
		}
		throw new IllegalStateException("No authenticated user");
	}
}
```

- The user id is the token's `sub` (a UUID string); store it as the user's id in your data.
  There is no user table to join: for the user's name or email, the frontend has them (ID
  token); a backend that really needs them can call `userinfo` with the user's token.
- Validate every request; never trust the frontend's copy of the claims. Spring checks the
  signature (keys from gatekeeper's JWKS, refreshed when a new `kid` appears), `iss`, `aud`,
  `exp` and `nbf`, with 60 seconds of clock skew.
- The issuer must be reachable from your backend at exactly the configured URL: Spring reads
  gatekeeper's discovery document and keys from it (on first use).
- A missing, invalid, expired or other app's token is a `401` with a
  `WWW-Authenticate: Bearer ...` header; a valid token without the role is a `403`. Map them
  to your own Problem Details (an `AuthenticationEntryPoint` and an `AccessDeniedHandler`)
  if your API uses them.
- **Tests** without gatekeeper: `spring-security-test`'s `jwt()` post-processor skips the
  decoder and the converter, so give it the authorities yourself:

  ```java
  mockMvc.perform(get("/api/v1/accounts").with(jwt()
  			.jwt(token -> token.subject("3f1c2a9e-7b4d-4c1e-9a2f-5d6e8b0c1a23").claim("roles", List.of("USER")))
  			.authorities(new SimpleGrantedAuthority("ROLE_USER"))))
  		.andExpect(status().isOk());
  ```

## Calling gatekeeper's API

gatekeeper's own API (`/api/v1/...`) is protected exactly like an app's API: send an access
token issued for the **`gatekeeper` application** (`aud = gatekeeper`, i.e. from a client
registered under the `gatekeeper` application, such as the admin UI's) as
`Authorization: Bearer <token>`. Tokens issued for other apps (e.g. `aud = mybudget`) are
refused, even if the user is an admin. The login session cookie is not accepted: always a token.

- `/api/v1/me/...` (the user's own data): any valid token.
- Every other endpoint is administration: the token's `roles` must include `ADMIN`.
- No CSRF token is needed (the token travels in a header, never automatically).
- **From a browser (CORS):** only the origins in `gatekeeper.cors.allowed-origins`, with `GET`,
  `POST`, `PUT`, `PATCH` and `DELETE` and the request headers `Authorization`, `Content-Type`
  and `X-Request-Id`. Don't send credentials (cookies): the browser would block the response.
  The `X-Request-Id` response header can't be read from another origin: use the error body's
  `requestId`, or the id you sent.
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
| `GET` | `/users` | — | Page of users. Filters: `name`, `email` (part of the value, ignoring case and accents), `active`, `hasAccess` (`false` = waiting for access; `true` also includes removed users whose grant has `roles: []`). `page`, `size` (default 20, max 100), `sort` (default `name`) |
| `GET` | `/users/{id}` | — | One user |
| `POST` | `/users` | `{ "email": "ana@example.com", "name": "Ana", "temporaryPassword": "..." }` | Create a user → `201` with the user (never the password) |
| `PUT` | `/users/{id}` | `{ "email": "ana@example.com", "name": "Ana", "version": 3 }` | Change the email and name; returns the user |
| `PATCH` | `/users/{id}/active` | `{ "active": false, "version": 3 }` | Deactivate / reactivate (soft delete); returns the user |
| `PUT` | `/users/{id}/password` | `{ "temporaryPassword": "...", "version": 3 }` | Reset the password; returns the user (never the password) |
| `POST` | `/users/{id}/access` | `{ "applicationCode": "mybudget", "roles": ["USER"] }` | Grant access → `201` with the grant |
| `PUT` | `/users/{id}/access/{applicationCode}` | `{ "roles": ["USER", "OWNER"], "version": 0 }` | Replace the roles; returns the grant |
| `DELETE` | `/users/{id}/access/{applicationCode}` | — | Revoke → `204` (see *Revoking*) |

A user (a page is `{ "content": [...], "page": { "size", "number", "totalElements", "totalPages" } }`):

```json
{ "id": "3f1c2a9e-...", "email": "ana@example.com", "name": "Ana", "active": true, "passwordChangeRequired": false,
  "version": 3, "createdAt": "2026-12-15T10:00:00Z", "updatedAt": "...", "updatedBy": "<user id or system>",
  "access": [ { "application": { "code": "mybudget", "name": "My Budget" }, "roles": ["USER"],
                "version": 0, "createdAt": "...", "updatedAt": "...", "updatedBy": "..." } ] }
```

- **`version`:** send back the `version` you read (the user's for the user itself, `/active` and `/password`, the grant's for
  roles). If someone changed it in between: `409 conflict.version`; reload and retry.
- **Creating a user:** for people who don't sign up themselves. The admin chooses a temporary
  password and gives it to the user (as in a password reset, below): they must change it at
  the first login. They have no access to any application until it is granted.
- **Email and name:** email up to 254 characters, name up to 100; both required, surrounding
  spaces removed. The email is stored lower case and is unique ignoring case
  (`422 user.emailTaken`, also for an inactive user's email). A new email is the login name at
  once (the old one stops working); the user's id, password, sessions and access don't
  change. Apps see the new email and name in the next ID token or `userinfo` call.
- **Roles:** 1–20 names, each 1–50 characters, free text (each app decides what they mean).
  Surrounding spaces and duplicates are removed; the order is kept.
- **Rules:** an admin can't deactivate themselves (`user.selfDeactivation`); the last active
  admin can't lose `ADMIN` on `gatekeeper` (`access.lastAdmin`): grant it to someone else first.
- **Revoking** deletes the grant. In an application with a `defaultRole` it stays with `roles: []`:
  the user has no access and doesn't get it back alone. Give it back with `PUT` (not `POST`, which
  answers `access.exists`). These users don't appear in `hasAccess=false`.
- **Giving roles by hand** closes the user's requests for those roles (`APPROVED`).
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
| `PUT` | `/applications/{code}/roles` | `{ "defaultRole": "PLAYER", "automaticAccess": false, "requestableRoles": ["ORGANIZER"], "version": 1 }` | Replace how users get roles |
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

An application: `code`, `name`, `active`, `defaultRole` (or `null`), `automaticAccess`,
`requestableRoles`, `version`, `createdAt`, `updatedAt`, `updatedBy`. A
client: the fields above (lists sorted) plus `application: { code, name }` and `createdAt`.

- **Application `code`:** 2–50 characters, lower case letters, digits and `-`, starting with a
  letter. Fixed after creation. The `gatekeeper` application can't be closed.
- **Roles of the application** (see *How users get roles*): `defaultRole` up to 50 characters, `null` or
  blank for none; `automaticAccess` needs a `defaultRole`; `requestableRoles` 0–20 names, each 1–50
  characters, `[]` for none. They have their own request, so renaming never changes them.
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

## Admin API — role requests

For the admin UI; every endpoint needs `ADMIN`. The roles users ask for, and the default role of the
users who wait because the access isn't automatic (see *How users get roles*).

| Method | Path | Body | Result |
|---|---|---|---|
| `GET` | `/role-requests` | — | Page of requests. Filters: `status` (`PENDING`, `APPROVED`, `REJECTED`), `application` (its code). Default sort `status`, `createdAt`: the ones waiting first, the oldest first |
| `PATCH` | `/role-requests/{id}/approved` | `{ "approved": true, "version": 0 }` | Approve (`true`) or reject (`false`); returns the request |

```json
{ "id": 12, "user": { "id": "3f1c2a9e-...", "email": "ana@example.com", "name": "Ana" },
  "application": { "code": "tetrapod", "name": "Tetrapod" }, "role": "ORGANIZER",
  "reason": "I run the shop's tournaments", "status": "PENDING",
  "version": 0, "createdAt": "...", "updatedAt": "...", "updatedBy": "<user id or system>" }
```

- **`reason`** is the user's own text, or `null`. Show it as plain text, never as HTML.
- **A rejected request can be approved later;** an approved one is final (`roleRequest.approved`): change
  the user's roles instead.
- **A user whose access was removed** can't be approved (`roleRequest.accessRemoved`): give the access
  back first.
- **How many wait:** `page.totalElements` of `GET /role-requests?status=PENDING&size=1`.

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
| `user.emailTaken` | 422 | `email` | Another user already has that email |
| `user.selfDeactivation` | 422 | — | Admins can't deactivate their own account |
| `application.codeTaken` | 422 | `code` | An application with that code already exists |
| `application.gatekeeperRequired` | 422 | — | The `gatekeeper` application can't be closed |
| `application.inactive` | 422 | `applicationCode` | The application is closed: no new clients |
| `application.gatekeeperRoles` | 422 | — | The `gatekeeper` application can't have a default role or roles to ask for |
| `application.defaultRoleRequired` | 422 | — | Automatic access needs a default role |
| `roleRequest.notFound` | 404 | `id` | Unknown role request |
| `roleRequest.approved` | 422 | — | The request is already approved; change the user's roles instead |
| `roleRequest.accessRemoved` | 422 | `applicationCode` | The user's access to that application was removed; give it back first |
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
| `Email` | `regexp`, `flags` (ignore them) | Not a valid email address |
| `Pattern` | `regexp` | Text with the wrong format (e.g. a code with spaces or capitals) |
| `Size` | `min`, `max` | Text length between `min` and `max` |
