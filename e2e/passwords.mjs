// Password reset by an admin and the forced change during login (feature "Passwords"). See README.md.
// The admin uses the admin API with a token from the postman client; the user's browser is a
// separate context. Redirects to Postman's callback are blocked inside the browser (common.mjs).
import { createHash, randomBytes } from 'node:crypto';
import { BASE, launchBrowser, sql, checker, deleteTestUsers, screenshotDir, TEST_EMAIL_SUFFIX } from './common.mjs';

const CALLBACK = 'https://oauth.pstmn.io/v1/callback';
const ADMIN_EMAIL = `pw-admin.${TEST_EMAIL_SUFFIX}`;
const USER_EMAIL = `pw-user.${TEST_EMAIL_SUFFIX}`;
const PASSWORD = 'a long password';
const TEMPORARY = 'temporary password 1';
const NEW_PASSWORD = 'my own new password';
const OUT = screenshotDir('passwords');
const { check, failed } = checker();
const b64url = buf => buf.toString('base64url');
deleteTestUsers();

const browser = await launchBrowser();
const external = [];

/** A browser context of its own (own session), with its last callback request recorded. */
async function newSession() {
	const page = await (await browser.newContext({ viewport: { width: 1000, height: 760 } })).newPage();
	const session = { page, callbackUrl: null };
	page.on('request', r => { if (r.url().startsWith(CALLBACK)) session.callbackUrl = new URL(r.url()); });
	page.on('requestfinished', r => { if (new URL(r.url()).hostname !== 'localhost') external.push(r.url()); });
	return session;
}
const go = (page, url) => page.goto(url).catch(e => {
	if (!/ERR_NAME_NOT_RESOLVED|interrupted by another navigation/.test(e.message)) throw e;
});
const text = page => page.locator('body').innerText();
const path = page => new URL(page.url()).pathname;
let n = 0;
const shot = (page, name) => page.screenshot({ path: `${OUT}/${String(++n).padStart(2, '0')}-${name}.png`, fullPage: true });

async function signup(page, email, name) {
	await page.goto(`${BASE}/signup`);
	await page.fill('#email', email);
	await page.fill('#name', name);
	await page.fill('#password', PASSWORD);
	await page.click('button[type=submit]');
	return sql(`select id from gatekeeper.user_account where email = '${email}'`);
}

/** Starts an authorization with PKCE; logs in with the given password if the login page appears. */
async function authorize(session, email, password) {
	const verifier = b64url(randomBytes(32));
	const challenge = b64url(createHash('sha256').update(verifier).digest());
	session.callbackUrl = null;
	await go(session.page, `${BASE}/oauth2/authorize?` + new URLSearchParams({ response_type: 'code', client_id: 'postman',
		redirect_uri: CALLBACK, scope: 'openid', state: 'x', code_challenge: challenge, code_challenge_method: 'S256' }));
	if (path(session.page) === '/login' && password) {
		await session.page.fill('#email', email);
		await session.page.fill('#password', password);
		await session.page.click('button[type=submit]');
	}
	await waitForCallbackOr(session, ['/login', '/change-password']);
	return verifier;
}

/** Waits until the callback is requested or the page shows one of the given paths. */
async function waitForCallbackOr(session, paths) {
	for (let i = 0; i < 100 && !session.callbackUrl; i++) {
		await session.page.waitForTimeout(100);
		if (paths.includes(path(session.page)) && session.page.url().includes('error')) break;
		if (path(session.page) === '/change-password') break;
	}
}

async function token(session, verifier) {
	const response = await fetch(`${BASE}/oauth2/token`, { method: 'POST',
		headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
		body: new URLSearchParams({ grant_type: 'authorization_code', client_id: 'postman', redirect_uri: CALLBACK,
			code: session.callbackUrl.searchParams.get('code'), code_verifier: verifier }) });
	return { status: response.status, body: await response.json() };
}

async function changeForm(page, current, newPassword, confirmation) {
	await page.fill('#currentPassword', current);
	await page.fill('#newPassword', newPassword);
	await page.fill('#confirmation', confirmation);
	await page.click('button[type=submit]');
	await page.waitForLoadState();
}
const passwordFieldsEmpty = async page => await page.inputValue('#currentPassword') === ''
	&& await page.inputValue('#newPassword') === '' && await page.inputValue('#confirmation') === '';

try {
	// 0. An admin and a user with access to gatekeeper (grants by SQL to set up the test).
	const admin = await newSession();
	const user = await newSession();
	const adminId = await signup(admin.page, ADMIN_EMAIL, 'Password Admin');
	const userId = await signup(user.page, USER_EMAIL, 'Password User');
	sql(`insert into gatekeeper.user_access (user_id, application_id, roles, created_at, updated_at, updated_by) select '${adminId}', id, '{ADMIN}', now(), now(), 'system' from gatekeeper.application where code = 'gatekeeper'`);
	sql(`insert into gatekeeper.user_access (user_id, application_id, roles, created_at, updated_at, updated_by) select '${userId}', id, '{USER}', now(), now(), 'system' from gatekeeper.application where code = 'gatekeeper'`);
	const adminTokens = await token(admin, await authorize(admin, ADMIN_EMAIL, PASSWORD));
	const api = (method, url, body) => fetch(`${BASE}/api/v1${url}`, { method,
		headers: { Authorization: `Bearer ${adminTokens.body.access_token}`, 'Content-Type': 'application/json' },
		body: body && JSON.stringify(body) });

	// 1. The admin resets the user's password through the API.
	const version = (await (await api('GET', `/users/${userId}`)).json()).version;
	let r = await api('PUT', `/users/00000000-0000-0000-0000-000000000000/password`, { temporaryPassword: TEMPORARY, version: 0 });
	check('reset of an unknown user: 404', r.status === 404);
	r = await fetch(`${BASE}/api/v1/users/${userId}/password`, { method: 'PUT', headers: { 'Content-Type': 'application/json' },
		body: JSON.stringify({ temporaryPassword: TEMPORARY, version }) });
	check('reset without a token: 401', r.status === 401);
	r = await api('PUT', `/users/${userId}/password`, { temporaryPassword: 'short', version });
	check('reset with a short password: 400', r.status === 400);
	r = await api('PUT', `/users/${userId}/password`, { temporaryPassword: TEMPORARY, version: version + 5 });
	check('reset with a stale version: 409', r.status === 409);
	r = await api('PUT', `/users/${userId}/password`, { temporaryPassword: TEMPORARY, version });
	const reset = await r.json();
	check('reset: 200, passwordChangeRequired, the password is not returned', r.status === 200
		&& reset.passwordChangeRequired === true && !JSON.stringify(reset).includes(TEMPORARY), `status=${r.status}`);

	// 2. The user logs in from an app: the old password no longer works, the temporary one leads
	//    to the change page instead of back to the app.
	await authorize(user, USER_EMAIL, PASSWORD);
	check('the old password no longer works', path(user.page) === '/login' && (await text(user.page)).includes('Invalid email or password.'));
	await authorize(user, USER_EMAIL, TEMPORARY);
	check(`the temporary password leads to the change page (${path(user.page)})`, path(user.page) === '/change-password');
	check('no code sent to the app yet', user.callbackUrl === null);
	await shot(user.page, 'change-password');

	// 3. Errors on the change page; passwords are never filled back in.
	await changeForm(user.page, 'not the temporary one', NEW_PASSWORD, NEW_PASSWORD);
	check('wrong current password: error', (await text(user.page)).includes('The current password is not correct.'));
	check('password fields are empty after an error', await passwordFieldsEmpty(user.page));
	await shot(user.page, 'change-password-error');
	await changeForm(user.page, TEMPORARY, NEW_PASSWORD, 'something else entirely');
	check('confirmation mismatch: error', (await text(user.page)).includes("The passwords don't match."));
	await changeForm(user.page, TEMPORARY, TEMPORARY, TEMPORARY);
	check('same password: error', (await text(user.page)).includes('must be different from the current one'));
	await changeForm(user.page, TEMPORARY, 'too short', 'too short');
	check('short password: error', (await text(user.page)).includes('between 12 and 128 characters.'));

	// 4. Other pages (and the app) stay out of reach until the password is changed.
	await user.page.goto(`${BASE}/`);
	check('home page sends back to the change page', path(user.page) === '/change-password');

	// 5. A valid change goes back to the app with a code; tokens are issued.
	await user.page.setViewportSize({ width: 390, height: 844 });
	await shot(user.page, 'change-password-mobile');
	await user.page.setViewportSize({ width: 1000, height: 760 });
	const verifier = await authorize(user, USER_EMAIL, null);
	// Headless Chromium never asks for the icons, real browsers do: they must not replace the
	// saved authorization request (checked by the return to the app below).
	const icon = await user.page.evaluate(async () => {
		await fetch('/favicon.ico');
		const response = await fetch('/favicon.svg');
		return `${response.status} ${response.headers.get('content-type')}`;
	});
	check('the icon loads on the change page', icon === '200 image/svg+xml', icon);
	user.callbackUrl = null;
	await changeForm(user.page, TEMPORARY, NEW_PASSWORD, NEW_PASSWORD);
	await waitForCallbackOr(user, []);
	check('after the change, back to the app with a code', !!user.callbackUrl?.searchParams.get('code'), user.page.url());
	const userTokens = await token(user, verifier);
	check('tokens issued after the change', userTokens.status === 200, JSON.stringify(userTokens.body.error ?? ''));
	check('flag cleared in the database', sql(`select password_change_required from gatekeeper.user_account where id = '${userId}'`) === 'f');

	// 6. A new session: the temporary password is gone, the new one works.
	const later = await newSession();
	await authorize(later, USER_EMAIL, TEMPORARY);
	check('the temporary password no longer works', path(later.page) === '/login' && later.callbackUrl === null);
	await authorize(later, USER_EMAIL, NEW_PASSWORD);
	check('the new password works and goes straight back to the app', !!later.callbackUrl?.searchParams.get('code'));

	// 7. A reset applies to a session that is already open: the change is forced again.
	const now = (await (await api('GET', `/users/${userId}`)).json()).version;
	r = await api('PUT', `/users/${userId}/password`, { temporaryPassword: TEMPORARY, version: now });
	check('second reset: 200', r.status === 200);
	await authorize(later, USER_EMAIL, null);
	check('an open session is sent to the change page after a reset', path(later.page) === '/change-password' && later.callbackUrl === null);
	await changeForm(later.page, NEW_PASSWORD, 'another new password', 'another new password');
	check('...and needs the temporary password, not the old one', (await text(later.page)).includes('The current password is not correct.'));

	check('nothing left the machine', external.length === 0, external.join(', '));
} catch (e) {
	check('script ran without errors', false, e.stack);
} finally {
	deleteTestUsers();
	await browser.close();
}
process.exit(failed() ? 1 : 0);
