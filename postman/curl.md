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
