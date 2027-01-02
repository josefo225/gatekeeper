# Browser checks (e2e)

Small Playwright scripts that drive gatekeeper's pages and its OAuth2 login flow in a real
browser, against the app running locally. They are the "browser check" of the finishing steps
in `CLAUDE.md`; they don't replace unit tests (the "Integration tests" feature will add
automated ones).

| Script | What it checks |
|---|---|
| `block-check.mjs` | The browser can't reach any host but `localhost` (needs no gatekeeper). |
| `pages.mjs` | Signup, login and logout pages: errors, kept values, no user enumeration, mobile layout. |
| `flow.mjs` | Authorization code + PKCE with the local `postman` client: the "waiting for access" page without a grant, tokens and their claims after a grant, signatures against JWKS, `userinfo`, code reuse, wrong PKCE verifier, access revoked before the exchange, deactivated user, logout. |
| `passwords.mjs` | An admin's password reset through the API (400, 409, password never returned), then the forced change during login: old password refused, temporary one leads to the change page, its errors, no code until changed, back to the app with tokens afterwards, the temporary password no longer works, a reset forcing the change in an already open session; mobile layout. |
| `refresh.mjs` | Refresh tokens for public clients: issued at the code exchange (30 days), refresh with only the `client_id` (same claims, rotated token, CORS for the app origin), the old token refused, unknown client / made-up secret / introspection refused, revocation, and the access rule checked again on each refresh (revoked access, deactivated user, pending password change). |
| `login-protection.mjs` | Every failed login (wrong password, unknown email, inactive user) gets the same answer and takes about the same time (medians within 0.5–2× of a wrong password); the login counter on `/actuator/prometheus` (port 8091) counts failures and successes. |
| `role-requests.mjs` | Automatic access and role requests, with its own application (`e2e-tetrapod`) and client: the settings and their errors, the switch off (a request waits, approving is the only step) and on (enters at once, also with several tabs), the page for asking (signup from the app's link, errors, mobile layout), a changed link or form, tokens without `ADMIN`, rejecting and approving later, and removed or rejected users who never get in alone. |

## Running

Needs Node 22+, the Docker database (`docker compose up -d`) and gatekeeper running with the
`local` profile (`./gradlew bootRun`).

```bash
cd e2e
npm ci                          # once
npx playwright install chromium # once: Playwright's own Chromium
npm run all                     # or: npm run pages / flow / passwords / refresh / login-protection / role-requests / block-check
```

Each line prints `OK` or `FAIL`; the exit code is 1 if anything failed. Screenshots go to
`e2e/screenshots/` (ignored by git).

## Rules

- **Own browser only:** a fresh Playwright Chromium with no profile, never the owner's
  browser, cookies or sign-ins.
- **Nothing leaves the machine:** the browser starts with
  `--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost` (`launchBrowser()` in
  `common.mjs`), so redirects to an app's real callback (e.g. Postman's, carrying an
  authorization code) fail before anything is sent. Playwright's request interception does
  **not** apply to redirect hops: never rely on it to block them. The code is read from the
  `request` event, which still fires.
- **Test data cleans itself up:** test users' emails end with `e2e@example.com`; each script
  deletes them (with their role requests, grants and authorizations) before and after running.
  `role-requests.mjs` also deletes its own application and client, by their fixed codes.
- The scripts change the local database directly through `docker compose exec` (e.g. to add a
  grant until the admin API exists). Never point them at anything but the local database.
