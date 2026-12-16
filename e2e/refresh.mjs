// Refresh tokens for public clients (feature "Refresh tokens for public clients"). See README.md.
// Logs in with the postman client (public, PKCE), then refreshes and revokes from Node with only
// the client_id, as a browser or Capacitor app would. Redirects to Postman's callback are
// blocked inside the browser (common.mjs).
import { createHash, randomBytes } from 'node:crypto';
import { BASE, launchBrowser, sql, checker, deleteTestUsers, TEST_EMAIL_SUFFIX } from './common.mjs';

const CALLBACK = 'https://oauth.pstmn.io/v1/callback';
const APP_ORIGIN = 'http://localhost:5173';
const EMAIL = `refresh.${TEST_EMAIL_SUFFIX}`;
const PASSWORD = 'a long password';
const { check, failed } = checker();
const b64url = buf => buf.toString('base64url');
deleteTestUsers();

const browser = await launchBrowser();
const page = await (await browser.newContext()).newPage();
const external = [];
let callbackUrl = null;
page.on('request', r => { if (r.url().startsWith(CALLBACK)) callbackUrl = new URL(r.url()); });
page.on('requestfinished', r => { if (new URL(r.url()).hostname !== 'localhost') external.push(r.url()); });

const form = params => ({ method: 'POST', body: new URLSearchParams(params),
	headers: { 'Content-Type': 'application/x-www-form-urlencoded', Origin: APP_ORIGIN } });
const call = async (path, params) => {
	const response = await fetch(`${BASE}${path}`, form(params));
	const text = await response.text();
	return { status: response.status, body: text ? JSON.parse(text) : {}, cors: response.headers.get('access-control-allow-origin') };
};
const refresh = token => call('/oauth2/token', { grant_type: 'refresh_token', refresh_token: token, client_id: 'postman' });
const claims = jwt => JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url'));

/** Logs in (the first time) and exchanges the code: the app's tokens. */
async function login() {
	const verifier = b64url(randomBytes(32));
	const challenge = b64url(createHash('sha256').update(verifier).digest());
	callbackUrl = null;
	await page.goto(`${BASE}/oauth2/authorize?` + new URLSearchParams({ response_type: 'code', client_id: 'postman',
		redirect_uri: CALLBACK, scope: 'openid profile', state: 'x', code_challenge: challenge, code_challenge_method: 'S256' }))
		.catch(e => { if (!/ERR_NAME_NOT_RESOLVED|interrupted by another navigation/.test(e.message)) throw e; });
	if (new URL(page.url()).pathname === '/login') {
		await page.fill('#email', EMAIL);
		await page.fill('#password', PASSWORD);
		await page.click('button[type=submit]');
	}
	for (let i = 0; i < 100 && !callbackUrl; i++) await page.waitForTimeout(100);
	return call('/oauth2/token', { grant_type: 'authorization_code', client_id: 'postman', redirect_uri: CALLBACK,
		code: callbackUrl.searchParams.get('code'), code_verifier: verifier });
}

try {
	// 0. A user with access to gatekeeper (signup page, grant by SQL to set up the test).
	await page.goto(`${BASE}/signup`);
	await page.fill('#email', EMAIL);
	await page.fill('#name', 'Refresh Tester');
	await page.fill('#password', PASSWORD);
	await page.click('button[type=submit]');
	const userId = sql(`select id from gatekeeper.user_account where email = '${EMAIL}'`);
	const grant = () => sql(`insert into gatekeeper.user_access (user_id, application_id, roles, created_at, updated_at, updated_by) select '${userId}', id, '{USER}', now(), now(), 'system' from gatekeeper.application where code = 'gatekeeper'`);
	grant();

	// 1. The code exchange gives a public client a refresh token, valid for 30 days.
	const first = await login();
	check('code exchange: refresh token issued', first.status === 200 && !!first.body.refresh_token, `status=${first.status}`);
	const days = Number(sql(`select round(extract(epoch from refresh_token_expires_at - refresh_token_issued_at) / 86400) from gatekeeper.oauth2_authorization where principal_name = '${userId}'`));
	check(`refresh token lifetime is 30 days (${days})`, days === 30);

	// 2. A refresh with only the client_id: new tokens, same claims, a new refresh token.
	const second = await refresh(first.body.refresh_token);
	check('refresh: 200 with new tokens', second.status === 200 && !!second.body.access_token && !!second.body.refresh_token,
		`status=${second.status} ${second.body.error ?? ''}`);
	check('refresh token rotated', second.body.refresh_token !== first.body.refresh_token);
	const before = claims(first.body.access_token), after = claims(second.body.access_token);
	check('same sub, aud and roles after the refresh', after.sub === userId && after.aud === before.aud
		&& JSON.stringify(after.roles) === JSON.stringify(before.roles), JSON.stringify({ aud: after.aud, roles: after.roles }));
	check('CORS: the app origin may call the token endpoint', second.cors === APP_ORIGIN, `allow-origin=${second.cors}`);
	const userinfo = await fetch(`${BASE}/userinfo`, { headers: { Authorization: `Bearer ${second.body.access_token}` } });
	check('the refreshed access token works on userinfo', userinfo.status === 200);

	// 3. The old refresh token can't be used again; other clients and credentials are refused.
	let r = await refresh(first.body.refresh_token);
	check('old refresh token: invalid_grant', r.status === 400 && r.body.error === 'invalid_grant', `status=${r.status}`);
	r = await call('/oauth2/token', { grant_type: 'refresh_token', refresh_token: second.body.refresh_token, client_id: 'nobody' });
	check('unknown client: invalid_client', r.status === 401 && r.body.error === 'invalid_client', `status=${r.status}`);
	r = await call('/oauth2/token', { grant_type: 'refresh_token', refresh_token: second.body.refresh_token, client_id: 'postman', client_secret: 'guess' });
	check('a made-up client secret: invalid_client', r.status === 401 && r.body.error === 'invalid_client', `status=${r.status}`);
	r = await call('/oauth2/introspect', { token: second.body.refresh_token, client_id: 'postman' });
	check('introspection is not open to public clients', r.status === 401, `status=${r.status}`);

	// 4. The app revokes its refresh token (e.g. at logout): it can't refresh any more.
	r = await call('/oauth2/revoke', { token: second.body.refresh_token, token_type_hint: 'refresh_token', client_id: 'postman' });
	check('revoke: 200', r.status === 200, `status=${r.status}`);
	r = await refresh(second.body.refresh_token);
	check('revoked refresh token: invalid_grant', r.status === 400 && r.body.error === 'invalid_grant', `status=${r.status}`);

	// 5. Every refresh checks the access rule again: revoked access, a deactivated user and a
	//    pending password change stop it (each case with a fresh login, then restored).
	const cases = [
		['access revoked', `delete from gatekeeper.user_access where user_id = '${userId}'`, grant],
		['user deactivated', `update gatekeeper.user_account set active = false where id = '${userId}'`,
			() => sql(`update gatekeeper.user_account set active = true where id = '${userId}'`)],
		['password reset pending', `update gatekeeper.user_account set password_change_required = true where id = '${userId}'`,
			() => sql(`update gatekeeper.user_account set password_change_required = false where id = '${userId}'`)],
	];
	for (const [name, change, restore] of cases) {
		const tokens = await login();
		sql(change);
		r = await refresh(tokens.body.refresh_token);
		check(`${name}: the next refresh fails (invalid_grant)`, r.status === 400 && r.body.error === 'invalid_grant', `status=${r.status}`);
		restore();
	}

	check('nothing left the machine', external.length === 0, external.join(', '));
} catch (e) {
	check('script ran without errors', false, e.stack);
} finally {
	deleteTestUsers();
	await browser.close();
}
process.exit(failed() ? 1 : 0);
