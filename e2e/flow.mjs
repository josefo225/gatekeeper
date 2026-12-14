// Full OAuth2 / OIDC flow with the local `postman` client (feature "Authorization server").
// See README.md. The redirects to Postman's callback are blocked inside the browser: nothing
// leaves the machine; the code is read from the request event, which also fires for redirects.
import { createHash, randomBytes, createPublicKey, verify } from 'node:crypto';
import { BASE, launchBrowser, sql, checker, deleteTestUsers, screenshotDir, TEST_EMAIL_SUFFIX } from './common.mjs';

const CALLBACK = 'https://oauth.pstmn.io/v1/callback';
const EMAIL = `flow.${TEST_EMAIL_SUFFIX}`;
const PASSWORD = 'a long password';
const OUT = screenshotDir('flow');
const { check, failed } = checker();
const b64url = buf => buf.toString('base64url');
const decode = jwt => JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url').toString());
deleteTestUsers();
const jwks = await (await fetch(`${BASE}/oauth2/jwks`)).json();
function signatureValid(jwt) {
	const [h, p, s] = jwt.split('.');
	const header = JSON.parse(Buffer.from(h, 'base64url').toString());
	const jwk = jwks.keys.find(k => k.kid === header.kid);
	if (!jwk || header.alg !== 'RS256') return false;
	return verify('RSA-SHA256', Buffer.from(`${h}.${p}`), createPublicKey({ key: jwk, format: 'jwk' }), Buffer.from(s, 'base64url'));
}

const browser = await launchBrowser();
const page = await (await browser.newContext()).newPage();
let callbackUrl = null;
const external = [];
// Where each authorization ends, read from the requests (the page URL doesn't change when the
// blocked callback fails): the app's callback, or gatekeeper's waiting page.
let waitingPageRequested = false;
page.on('request', r => {
	if (r.url().startsWith(CALLBACK)) callbackUrl = new URL(r.url());
	if (r.url().startsWith(`${BASE}/access-pending`)) waitingPageRequested = true;
});
page.on('requestfinished', r => { if (new URL(r.url()).hostname !== 'localhost') external.push(r.url()); });
// Navigations that end at the (blocked) callback fail by design.
const go = url => page.goto(url).catch(e => { if (!/ERR_NAME_NOT_RESOLVED|interrupted by another navigation/.test(e.message)) throw e; });
/** Waits until the app's callback is reached (code or logout) or gatekeeper shows the waiting page. */
async function waitForCallback() {
	for (let i = 0; i < 100 && !callbackUrl && !waitingPageRequested; i++) await page.waitForTimeout(100);
}
let n = 0;
const shot = name => page.screenshot({ path: `${OUT}/${String(++n).padStart(2, '0')}-${name}.png`, fullPage: true });

/**
 * Starts an authorization with PKCE; logs in if the login page appears. Returns { code, verifier },
 * or { waiting: true } when gatekeeper shows the "waiting for access" page instead.
 */
async function authorize(scope, login) {
	const verifier = b64url(randomBytes(32));
	const challenge = b64url(createHash('sha256').update(verifier).digest());
	const state = b64url(randomBytes(8));
	callbackUrl = null;
	waitingPageRequested = false;
	await go(`${BASE}/oauth2/authorize?` + new URLSearchParams({
		response_type: 'code', client_id: 'postman', redirect_uri: CALLBACK, scope, state,
		code_challenge: challenge, code_challenge_method: 'S256' }));
	if (login) {
		check('authorize without a session shows the login page', page.url().startsWith(`${BASE}/login`), page.url());
		await shot('login-from-app');
		await page.fill('#email', EMAIL);
		await page.fill('#password', PASSWORD);
		await page.click('button[type=submit]');
	}
	await waitForCallback();
	if (waitingPageRequested) {
		await page.waitForLoadState();
		await shot('waiting-for-access');
		return { waiting: true, codeSent: callbackUrl !== null };
	}
	await shot('callback-blocked');
	check('state comes back unchanged', callbackUrl?.searchParams.get('state') === state);
	return { code: callbackUrl.searchParams.get('code'), verifier };
}

async function token(code, verifier) {
	const response = await fetch(`${BASE}/oauth2/token`, {
		method: 'POST',
		headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
		body: new URLSearchParams({ grant_type: 'authorization_code', client_id: 'postman', redirect_uri: CALLBACK, code, code_verifier: verifier }),
	});
	return { status: response.status, body: await response.json() };
}

try {
	// 0. A user signs up on gatekeeper (no access yet).
	await page.goto(`${BASE}/signup`);
	await page.fill('#email', EMAIL);
	await page.fill('#name', 'Flow Tester');
	await page.fill('#password', PASSWORD);
	await page.click('button[type=submit]');
	const userId = sql(`select id from gatekeeper.user_account where email = '${EMAIL}'`);
	check('test user created', /^[0-9a-f-]{36}$/.test(userId), userId);

	// 1. Without a grant: login works, but gatekeeper shows the waiting page and sends no code.
	const pending = await authorize('openid profile email', true);
	check('without a grant: the "waiting for access" page, no code', pending.waiting === true && !pending.codeSent);
	check('the waiting page explains it', (await page.locator('body').innerText()).includes('An administrator has to grant it.'));

	// 2. An admin grants access (SQL until the grants API); the session is still alive: no login.
	const grant = () => sql(`insert into gatekeeper.user_access (user_id, application_id, roles, created_at, updated_at, updated_by) select '${userId}', id, '{ADMIN}', now(), now(), 'system' from gatekeeper.application where code = 'gatekeeper'`);
	const revoke = () => sql(`delete from gatekeeper.user_access where user_id = '${userId}'`);
	grant();
	const first = await authorize('openid profile email', false);
	check('with a grant: authorization code received', !!first.code);

	// 3. Token exchange.
	const t1 = await token(first.code, first.verifier);
	check('token exchange 200', t1.status === 200, JSON.stringify(t1.body.error ?? ''));
	check('Bearer access token, expires in 10 minutes', t1.body.token_type === 'Bearer' && Math.abs(t1.body.expires_in - 600) <= 1, `expires_in=${t1.body.expires_in}`);
	check('no refresh token for a public client (feature "Refresh tokens for public clients")', t1.body.refresh_token === undefined);
	check('access token signature valid against JWKS', signatureValid(t1.body.access_token));
	check('ID token signature valid against JWKS', signatureValid(t1.body.id_token));
	const access = decode(t1.body.access_token);
	console.log('     access token claims:', JSON.stringify(access));
	check('access token sub = user id', access.sub === userId);
	check('access token iss = issuer', access.iss === BASE);
	check('access token aud = gatekeeper (application code; one audience may be a plain string)', JSON.stringify([].concat(access.aud)) === '["gatekeeper"]');
	check('access token roles = the grant\'s roles', JSON.stringify(access.roles) === '["ADMIN"]', JSON.stringify(access.roles));
	check('access token lives 10 minutes', access.exp - access.iat === 600);
	check('no email or name in the access token', access.email === undefined && access.name === undefined);
	const id = decode(t1.body.id_token);
	console.log('     ID token claims:', JSON.stringify(id));
	check('ID token aud = client id, email and name present', JSON.stringify([].concat(id.aud)) === '["postman"]' && id.email === EMAIL && id.name === 'Flow Tester');

	// 4. userinfo with the access token.
	const userinfo = await fetch(`${BASE}/userinfo`, { headers: { Authorization: `Bearer ${t1.body.access_token}` } });
	const info = await userinfo.json();
	check('userinfo returns sub, email and name', userinfo.status === 200 && info.sub === userId && info.email === EMAIL && info.name === 'Flow Tester', JSON.stringify(info));

	// 5. The same code can't be used twice, and reusing it revokes the tokens it gave (OAuth spec).
	const reused = await token(first.code, first.verifier);
	check('a used code is refused', reused.status === 400 && reused.body.error === 'invalid_grant', JSON.stringify(reused.body));
	const afterReuse = await fetch(`${BASE}/userinfo`, { headers: { Authorization: `Bearer ${t1.body.access_token}` } });
	check('reusing a code revokes the tokens issued from it', afterReuse.status === 401, `status=${afterReuse.status}`);

	// 6. A wrong PKCE verifier is refused.
	const second = await authorize('openid', false);
	const wrongVerifier = await token(second.code, b64url(randomBytes(32)));
	check('a wrong PKCE verifier is refused', wrongVerifier.status === 400, JSON.stringify(wrongVerifier.body));

	// 7. Access revoked between login and token exchange: the token endpoint refuses.
	const beforeRevoke = await authorize('openid', false);
	revoke();
	const afterRevoke = await token(beforeRevoke.code, beforeRevoke.verifier);
	check('access revoked before the exchange: invalid_grant, no token', afterRevoke.status === 400 && afterRevoke.body.error === 'invalid_grant' && !afterRevoke.body.access_token, JSON.stringify(afterRevoke.body));

	// 8. A deactivated user (still logged in, grant kept) gets the waiting page too.
	grant();
	sql(`update gatekeeper.user_account set active = false where id = '${userId}'`);
	const inactive = await authorize('openid', false);
	check('deactivated user: the waiting page, no code', inactive.waiting === true && !inactive.codeSent);
	sql(`update gatekeeper.user_account set active = true where id = '${userId}'`);
	const third = await authorize('openid', false);
	const t3 = await token(third.code, third.verifier);
	check('reactivated: tokens again', t3.status === 200, JSON.stringify(t3.body.error ?? ''));

	// 9. RP-initiated logout ends the gatekeeper session and goes back to the app.
	callbackUrl = null;
	await go(`${BASE}/connect/logout?` + new URLSearchParams({ id_token_hint: t3.body.id_token, post_logout_redirect_uri: CALLBACK, state: 'bye' }));
	await waitForCallback();
	check('logout goes back to the app', callbackUrl?.searchParams.get('state') === 'bye', callbackUrl?.toString());
	callbackUrl = null;
	await go(`${BASE}/oauth2/authorize?` + new URLSearchParams({ response_type: 'code', client_id: 'postman', redirect_uri: CALLBACK, scope: 'openid', code_challenge: 'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM', code_challenge_method: 'S256' }));
	await page.waitForTimeout(500);
	check('after logout, authorize asks to log in again', page.url().startsWith(`${BASE}/login`) && callbackUrl === null, `url=${page.url()} callback=${callbackUrl}`);
	await shot('login-after-logout');

	check(`no request left the machine ${JSON.stringify(external)}`, external.length === 0);
} finally {
	await browser.close();
	deleteTestUsers();
}
process.exitCode = failed() ? 1 : 0;
