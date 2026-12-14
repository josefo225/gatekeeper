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
- The pages are English only and show no app branding.

## Registering an app *(coming)*

## Login flow (React and Capacitor) *(coming)*

## Tokens and claims *(coming)*

## Validating tokens in a Spring resource server *(coming)*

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
| `request.invalid` | 4xx | — | Any other invalid request (malformed JSON, unknown enum value, wrong parameter type, method not allowed, unknown path) |
| `conflict.version` | 409 | — | Changed by someone else; reload and retry |
| `conflict.data` | 409 | — | Conflicts with existing data; reload and retry |
| `server.error` | 500 | — | Unexpected error |

Not-found codes always follow `<resource>.notFound` with `args.id`.

**Field rule codes** (in `errors`)

| Code | `args` | Meaning |
|---|---|---|
| `NotBlank` | — | Required text, can't be empty |
| `NotNull` | — | Required value |
| `Size` | `min`, `max` | Text length between `min` and `max` |
