# gatekeeper — curl requests

The same requests as `gatekeeper.postman_collection.json`. Run them from a terminal, or paste
one into Postman (Import > Raw text). Base URL: `http://localhost:8081/api/v1`.

API requests need an access token from the login flow (authorization code + PKCE), which is
easiest to get in Postman. Then add `-H "Authorization: Bearer <token>"` to the requests below.
Never paste real tokens into shared files or tickets.

Every response has an `X-Request-Id` header (and errors a `requestId`) to find the request
in the server logs. To choose it yourself, add e.g. `-H 'X-Request-Id: my-test-1'` (up to 64
characters of `A-Z a-z 0-9 . _ -`). Add `-i` to curl to see the response headers.

On Windows (Git Bash), `-d '...'` sends accented text (e.g. `José`) in the Windows code page,
not UTF-8, and the API answers `400`. Put such bodies in a UTF-8 file and send it with
`--data-binary @body.json`.

## OAuth2 / OIDC

Spring Authorization Server's standard endpoints, under the issuer URL `http://localhost:8081`
(not under `/api/v1`). Their errors use the OAuth2 format (`{"error": "invalid_grant"}`).

A user gets tokens only with access to the client's application (`postman` belongs to
`gatekeeper`); without it the login ends on the "waiting for access" page. Until the grants API
exists, grant your local test user access with SQL:

```bash
docker compose exec postgres psql -U gatekeeper -d gatekeeper -c "insert into gatekeeper.user_access (user_id, application_id, roles, created_at, updated_at, updated_by) select u.id, a.id, '{ADMIN}', now(), now(), 'system' from gatekeeper.user_account u, gatekeeper.application a where u.email = 'you@example.com' and a.code = 'gatekeeper'"
```

```bash
# Discovery: issuer and every endpoint URL
curl http://localhost:8081/.well-known/openid-configuration

# Public signing keys
curl http://localhost:8081/oauth2/jwks
```

Getting a token by hand (Postman does all of this with "Get New Access Token"). With the
`local` profile the public client `postman` exists:

1. Make a PKCE pair: a random `code_verifier` (43–128 characters of `A-Z a-z 0-9 - . _ ~`) and
   `code_challenge` = base64url(SHA-256(verifier)) without padding.
2. Open in a browser (log in on gatekeeper's page):
   `http://localhost:8081/oauth2/authorize?response_type=code&client_id=postman&redirect_uri=https://oauth.pstmn.io/v1/callback&scope=openid%20profile%20email&state=xyz&code_challenge=<challenge>&code_challenge_method=S256`
3. The browser ends at `https://oauth.pstmn.io/v1/callback?code=<code>&state=xyz`. Copy the
   code (it works once, for a few minutes) and exchange it:

```bash
curl -X POST http://localhost:8081/oauth2/token \
  -d grant_type=authorization_code -d client_id=postman \
  -d redirect_uri=https://oauth.pstmn.io/v1/callback \
  -d code=<code> -d code_verifier=<verifier>

# The logged-in user (sub, email, name)
curl http://localhost:8081/userinfo -H "Authorization: Bearer <access token>"
```

Logout (in the browser): `http://localhost:8081/connect/logout?id_token_hint=<id token>&post_logout_redirect_uri=https://oauth.pstmn.io/v1/callback`

## Monitoring

Monitoring runs on its own port (`8091`), without a token. Never expose it publicly.

```bash
# Health (details only with the local profile)
curl http://localhost:8091/actuator/health

# Build info
curl http://localhost:8091/actuator/info

# Prometheus metrics
curl http://localhost:8091/actuator/prometheus
```
