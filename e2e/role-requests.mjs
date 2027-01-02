// Automatic access and role requests (feature 023). See README.md.
// Uses an application and a client of its own (never an existing one), created through the admin
// API and deleted at the end. Its callback is Postman's, which the browser can't reach (common.mjs).
import { createHash, randomBytes } from 'node:crypto';
import { BASE, launchBrowser, sql, checker, deleteTestUsers, screenshotDir, TEST_EMAIL_SUFFIX } from './common.mjs';

const CALLBACK = 'https://oauth.pstmn.io/v1/callback';
const PASSWORD = 'a long password';
const APP = 'e2e-tetrapod';
const CLIENT = 'e2e-tetrapod-web';
const ASK = `/request-role?application=${APP}&role=ORGANIZER`;
const OUT = screenshotDir('role-requests');
const { check, failed } = checker();
const b64url = buf => buf.toString('base64url');
const claims = jwt => JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url').toString());

/** Only the script's own application and client, by their fixed codes. */
function deleteTestApplication() {
	const app = `select id from gatekeeper.application where code = '${APP}'`;
	const client = `select id from gatekeeper.oauth2_registered_client where client_id = '${CLIENT}'`;
	sql(`delete from gatekeeper.role_request where application_id in (${app})`);
	sql(`delete from gatekeeper.user_access where application_id in (${app})`);
	sql(`delete from gatekeeper.oauth2_authorization where registered_client_id in (${client})`);
	sql(`delete from gatekeeper.application_client where registered_client_id in (${client})`);
	sql(`delete from gatekeeper.oauth2_registered_client where client_id = '${CLIENT}'`);
	sql(`delete from gatekeeper.application where code = '${APP}'`);
}
function cleanUp() {
	deleteTestApplication();
	deleteTestUsers();
}
cleanUp();

const browser = await launchBrowser();
const external = [];

/** A browser context of its own (own session), with its last callback request recorded. */
async function newSession(name) {
	const context = await browser.newContext({ viewport: { width: 1000, height: 760 } });
	const session = { context, page: await context.newPage(), name, email: `rr-${name}.${TEST_EMAIL_SUFFIX}`, callbackUrl: null };
	context.on('request', r => { if (r.url().startsWith(CALLBACK)) session.callbackUrl = new URL(r.url()); });
	context.on('requestfinished', r => { if (new URL(r.url()).hostname !== 'localhost') external.push(r.url()); });
	return session;
}
const go = (page, url) => page.goto(url).catch(e => {
	if (!/ERR_NAME_NOT_RESOLVED|interrupted by another navigation/.test(e.message)) throw e;
});
const open = (page, url) => page.goto(BASE + url);
const text = page => page.locator('body').innerText();
const path = page => new URL(page.url()).pathname;
let n = 0;
const shot = (page, name) => page.screenshot({ path: `${OUT}/${String(++n).padStart(2, '0')}-${name}.png`, fullPage: true });

/** On the login page: signs up with the page's own link, then logs in (back to where the user was going). */
async function signUpAndLogIn({ page, name, email }) {
	await page.click('a[href="/signup"]');
	await page.fill('#email', email);
	await page.fill('#name', `Role ${name}`);
	await page.fill('#password', PASSWORD);
	await page.click('button[type=submit]');
	await page.waitForURL('**/login?signup');
	await page.fill('#email', email);
	await page.fill('#password', PASSWORD);
	await page.click('button[type=submit]');
}

/**
 * Logs in to an app: the token answer, or null when the user ends on the "waiting for access" page.
 * In a tab of its own: the blocked callback leaves it on an error page that disturbs the next one.
 */
async function enter(session, { client = CLIENT, signUp = false } = {}) {
	const page = await session.context.newPage();
	const verifier = b64url(randomBytes(32));
	const challenge = b64url(createHash('sha256').update(verifier).digest());
	session.callbackUrl = null;
	await go(page, `${BASE}/oauth2/authorize?` + new URLSearchParams({ response_type: 'code', client_id: client,
		redirect_uri: CALLBACK, scope: 'openid', state: 'x', code_challenge: challenge, code_challenge_method: 'S256' }));
	if (signUp) await signUpAndLogIn({ ...session, page });
	for (let i = 0; i < 100 && !session.callbackUrl && path(page) !== '/access-pending'; i++) await page.waitForTimeout(50);
	const waiting = !session.callbackUrl && path(page) === '/access-pending';
	await page.close();
	if (waiting) return null;
	return token({ grant_type: 'authorization_code', client_id: client, redirect_uri: CALLBACK,
		code: session.callbackUrl.searchParams.get('code'), code_verifier: verifier });
}
async function token(parameters) {
	const response = await fetch(`${BASE}/oauth2/token`, { method: 'POST',
		headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams(parameters) });
	return response.json();
}
const rolesOf = answer => answer?.access_token ? claims(answer.access_token).roles.join() : `none (${answer?.error ?? 'waiting'})`;
const userId = ({ email }) => sql(`select id from gatekeeper.user_account where email = '${email}'`);
const rolesInDatabase = session => sql(`select array_to_string(ua.roles, ',') from gatekeeper.user_access ua join gatekeeper.application a on a.id = ua.application_id where a.code = '${APP}' and ua.user_id = '${userId(session)}'`);

try {
	// 0. An admin (grant by SQL to set up the test), and the application with its client.
	const admin = await newSession('admin');
	await open(admin.page, '/login');
	await signUpAndLogIn(admin);
	sql(`insert into gatekeeper.user_access (user_id, application_id, roles, created_at, updated_at, updated_by) select '${userId(admin)}', id, '{ADMIN}', now(), now(), 'system' from gatekeeper.application where code = 'gatekeeper'`);
	const adminToken = (await enter(admin, { client: 'postman' })).access_token;
	const call = async (method, url, body, bearer = adminToken) => {
		const response = await fetch(`${BASE}/api/v1${url}`, { method, body: body && JSON.stringify(body),
			headers: { ...(bearer && { Authorization: `Bearer ${bearer}` }), 'Content-Type': 'application/json' } });
		const content = await response.text();
		return { status: response.status, body: content ? JSON.parse(content) : null };
	};
	const is = (answer, status, code) => answer.status === status && (!code || answer.body.code === code);
	await call('POST', '/applications', { code: APP, name: 'Tetrapod <e2e>' });
	await call('POST', `/applications/${APP}/clients`, { clientId: CLIENT, name: 'e2e', redirectUris: [CALLBACK],
		postLogoutRedirectUris: [], scopes: ['openid'] });
	const settings = async (defaultRole, automaticAccess, requestableRoles = ['ORGANIZER']) => call('PUT', `/applications/${APP}/roles`,
		{ defaultRole, automaticAccess, requestableRoles, version: (await call('GET', `/applications/${APP}`)).body.version });
	const requests = async query => (await call('GET', `/role-requests?application=${APP}${query ?? ''}`)).body.content;
	const requestOf = async (session, role) => (await requests()).find(r => r.user.email === session.email && r.role === role);
	const answer = (request, approved, version = request.version) => call('PATCH', `/role-requests/${request.id}/approved`, { approved, version });

	// 1. The application's settings.
	const fresh = (await call('GET', `/applications/${APP}`)).body;
	check('a new application has everything off', fresh.defaultRole === null && fresh.automaticAccess === false && fresh.requestableRoles.length === 0);
	const gatekeeperVersion = (await call('GET', '/applications/gatekeeper')).body.version;
	check('gatekeeper refuses an automatic ADMIN: 422', is(await call('PUT', '/applications/gatekeeper/roles',
		{ defaultRole: 'ADMIN', automaticAccess: true, requestableRoles: ['ADMIN'], version: gatekeeperVersion }), 422, 'application.gatekeeperRoles'));
	check('automatic access without a default role: 422', is(await settings(null, true), 422, 'application.defaultRoleRequired'));
	check('missing fields: 400', is(await call('PUT', `/applications/${APP}/roles`, {}), 400, 'request.validation'));
	check('stale version: 409', is(await call('PUT', `/applications/${APP}/roles`,
		{ defaultRole: 'PLAYER', automaticAccess: true, requestableRoles: [], version: 99 }), 409, 'conflict.version'));

	// 2. No default role: as always, the user waits and nothing is created.
	const waiting = await newSession('waiting');
	check('no default role: waits', await enter(waiting, { signUp: true }) === null);
	check('no default role: no request', (await requests()).length === 0);

	// 3. Switch off: a new user waits with a request, and approving it is the only step.
	check('switch off: 200', is(await settings('PLAYER', false), 200));
	const renamed = await call('PUT', `/applications/${APP}`, { name: 'Tetrapod <b>', version: (await call('GET', `/applications/${APP}`)).body.version });
	check('a rename keeps the roles', renamed.body.defaultRole === 'PLAYER' && renamed.body.requestableRoles.join() === 'ORGANIZER');
	const player = await newSession('player');
	check('switch off: a new user from the app waits', await enter(player, { signUp: true }) === null);
	await enter(player);
	let request = await requestOf(player, 'PLAYER');
	check('switch off: one request for PLAYER waits', request?.status === 'PENDING' && (await requests()).length === 1);
	check('approve with a stale version: 409', is(await answer(request, true, 99), 409, 'conflict.version'));
	check('approve: 200', is(await answer(request, true), 200));
	check('approved: enters as PLAYER', rolesOf(await enter(player)) === 'PLAYER');
	request = await requestOf(player, 'PLAYER');
	check('an approved request is final: 422', is(await answer(request, false), 422, 'roleRequest.approved'));

	// 4. A rejected user stays out, also when the switch is turned on; a waiting one enters.
	const rejected = await newSession('rejected');
	await enter(rejected, { signUp: true });
	await answer(await requestOf(rejected, 'PLAYER'), false);
	// Rejected only as an organizer, and then nobody can ask for that role: still a new player.
	await open(waiting.page, ASK);
	await waiting.page.click('button:has-text("Send request")');
	await answer(await requestOf(waiting, 'ORGANIZER'), false);
	await settings('PLAYER', false, []);
	await enter(waiting);
	check('rejected only as ORGANIZER: still waits to be PLAYER', (await requestOf(waiting, 'PLAYER'))?.status === 'PENDING');
	check('switch on: 200', is(await settings('PLAYER', true), 200));
	check('rejected: stays out with the switch on', await enter(rejected) === null);
	await settings('MEMBER', true, ['PLAYER', 'ORGANIZER']);
	check('rejected: stays out also if the default role changes and users can ask for the old one', await enter(rejected) === null);
	await settings('PLAYER', true);
	check('waiting: enters with the switch on', rolesOf(await enter(waiting)) === 'PLAYER');
	check('...and their request closes', (await requestOf(waiting, 'PLAYER')).status === 'APPROVED');

	// A new user with several tabs at the same moment: the access is given once, and every tab enters.
	const tabs = await newSession('tabs');
	await open(tabs.page, '/login');
	await signUpAndLogIn(tabs);
	await tabs.page.waitForURL(BASE + '/**');
	const answers = await Promise.all(Array.from({ length: 5 }, () => tabs.context.request.get(`${BASE}/oauth2/authorize?` + new URLSearchParams({
		response_type: 'code', client_id: CLIENT, redirect_uri: CALLBACK, scope: 'openid', state: 'x',
		code_challenge: b64url(createHash('sha256').update('x').digest()), code_challenge_method: 'S256' }), { maxRedirects: 0, headers: { Accept: 'text/html' } })));
	check('five tabs at once: all enter', answers.every(a => a.headers().location?.startsWith(`${CALLBACK}?code=`)), rolesInDatabase(tabs));

	// 5. Switch on: a new organizer signs up from the app's link, in one visit.
	const organizer = await newSession('organizer');
	await open(organizer.page, ASK);
	check('the link asks for the login first', path(organizer.page) === '/login');
	await signUpAndLogIn(organizer);
	await organizer.page.waitForURL('**/request-role**');
	check('after the signup, back on the page with the form', await organizer.page.locator('#reason').isVisible());
	check('the names are shown as text, never as HTML', (await text(organizer.page)).includes('Tetrapod <b> · ORGANIZER'));
	await shot(organizer.page, 'ask');
	await organizer.page.setViewportSize({ width: 390, height: 844 });
	check('mobile: no horizontal scroll', await organizer.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
	await shot(organizer.page, 'ask-mobile');
	await organizer.page.setViewportSize({ width: 1000, height: 760 });
	check('opening the page gives PLAYER and asks for nothing', rolesInDatabase(organizer) === 'PLAYER' && !await requestOf(organizer, 'ORGANIZER'));
	const reason = 'I run a shop: José\n<script>alert(1)</script>';
	await organizer.page.evaluate(() => document.querySelector('#reason').removeAttribute('maxlength'));
	await organizer.page.fill('#reason', 'a'.repeat(301));
	await organizer.page.click('button:has-text("Send request")');
	check('a reason over 300 characters: error', (await text(organizer.page)).includes('Write 300 characters or less.'));
	await shot(organizer.page, 'ask-error');
	await organizer.page.fill('#reason', reason);
	await organizer.page.click('button:has-text("Send request")');
	const asked = await text(organizer.page);
	check('sent: waits for an administrator', asked.includes('You already asked for this role. An administrator has to approve it.'));
	await shot(organizer.page, 'asked');
	request = await requestOf(organizer, 'ORGANIZER');
	check('the admin sees who asks and why', request?.status === 'PENDING' && request.reason === reason && request.user.name === 'Role organizer');
	check('asking gives nothing', rolesOf(await enter(organizer)) === 'PLAYER');

	// 6. The user changes the link or the form: nothing is created, whatever they write.
	const status = async url => (await open(organizer.page, url)).status();
	check('link to ADMIN: 404', await status(`/request-role?application=${APP}&role=ADMIN`) === 404);
	check('...with a message', (await text(organizer.page)).includes("This role can't be requested."));
	await shot(organizer.page, 'not-available');
	check('link to gatekeeper: 404', await status('/request-role?application=gatekeeper&role=ADMIN') === 404);
	check('link to an app without requests: 404', await status('/request-role?application=mybudget&role=USER') === 404);
	check('link without anything: 404', await status('/request-role') === 404);
	await open(player.page, ASK);
	await player.page.evaluate(() => { document.querySelector('input[name=role]').value = 'ADMIN'; });
	await player.page.click('button:has-text("Send request")');
	check('form changed to ADMIN: refused', (await text(player.page)).includes("This role can't be requested."));
	await open(player.page, ASK);
	await player.page.evaluate(() => { document.querySelector('input[name=application]').value = 'gatekeeper'; document.querySelector('input[name=role]').value = 'ADMIN'; });
	await player.page.click('button:has-text("Send request")');
	check('form changed to gatekeeper: refused', (await text(player.page)).includes("This role can't be requested."));
	check('no request for ADMIN anywhere', sql(`select count(*) from gatekeeper.role_request where role = 'ADMIN' and user_id = '${userId(player)}'`) === '0');
	const noCsrf = await player.page.request.post(BASE + '/request-role', { form: { application: APP, role: 'ORGANIZER' } });
	check('form without the CSRF token: 403', noCsrf.status() === 403);
	const playerToken = (await enter(player)).access_token;
	check("the app's token can't approve: 401", is(await call('GET', '/role-requests', undefined, playerToken), 401, 'auth.unauthenticated'));
	check('no token: 401', is(await call('PATCH', `/role-requests/${request.id}/approved`, { approved: true, version: 0 }, null), 401));
	sql(`insert into gatekeeper.user_access (user_id, application_id, roles, created_at, updated_at, updated_by) select '${userId(player)}', id, '{USER}', now(), now(), 'system' from gatekeeper.application where code = 'gatekeeper'`);
	const notAdmin = (await enter(player, { client: 'postman' })).access_token;
	check('a gatekeeper token without ADMIN: 403', is(await call('PATCH', `/role-requests/${request.id}/approved`, { approved: true, version: 0 }, notAdmin), 403, 'auth.forbidden'));

	// 7. Rejected, the page says the same; approved later, the role is added.
	await answer(request, false);
	await open(organizer.page, ASK);
	check('rejected: the same text as waiting', await text(organizer.page) === asked);
	request = await requestOf(organizer, 'ORGANIZER');
	check('rejected', request.status === 'REJECTED');
	check('approve after a rejection: 200', is(await answer(request, true), 200));
	const tokens = await enter(organizer);
	check('the role is added to the ones they had', rolesOf(tokens) === 'PLAYER,ORGANIZER', rolesOf(tokens));
	await open(organizer.page, ASK);
	check('the page says they have it', (await text(organizer.page)).includes('You have this role.'));
	await shot(organizer.page, 'granted');

	// 8. The admin's list.
	const all = await requests();
	check('the list shows the waiting ones first', all.map(r => r.status).join() === [...all.map(r => r.status)].sort((a, b) =>
		['PENDING', 'APPROVED', 'REJECTED'].indexOf(a) - ['PENDING', 'APPROVED', 'REJECTED'].indexOf(b)).join());
	check('filter by status', (await requests('&status=REJECTED')).every(r => r.status === 'REJECTED') && (await requests('&status=REJECTED')).length === 2);
	check('unknown status: 400', is(await call('GET', '/role-requests?status=WAITING'), 400, 'request.invalid'));
	check('unknown sort: 400', is(await call('GET', '/role-requests?sort=nothing'), 400, 'request.invalidSort'));
	check('unknown request: 404', is(await call('PATCH', '/role-requests/0/approved', { approved: true, version: 0 }), 404, 'roleRequest.notFound'));
	check('no body fields: 400', is(await call('PATCH', `/role-requests/${request.id}/approved`, {}), 400, 'request.validation'));

	// 9. Removed access doesn't come back alone: not with a login, a refresh, the link or an old request.
	await open(player.page, ASK);
	await player.page.click('button:has-text("Send request")');
	const playerTokens = await enter(player);
	check('remove access: 204', is(await call('DELETE', `/users/${userId(player)}/access/${APP}`), 204));
	check('removed: the login waits with the switch on', await enter(player) === null);
	check('removed: a refresh gives nothing', (await token({ grant_type: 'refresh_token', client_id: CLIENT, refresh_token: playerTokens.refresh_token })).error === 'invalid_grant');
	await open(player.page, ASK);
	check('removed: the link goes to the waiting page', path(player.page) === '/access-pending');
	check('removed: approving the old request is refused: 422', is(await answer(await requestOf(player, 'ORGANIZER'), true), 422, 'roleRequest.accessRemoved'));
	const grant = (await call('GET', `/users/${userId(player)}`)).body.access.find(a => a.application.code === APP);
	check('the admin sees them without roles', grant.roles.length === 0);
	check('the admin gives the access back: 200', is(await call('PUT', `/users/${userId(player)}/access/${APP}`, { roles: ['PLAYER'], version: grant.version }), 200));
	check('...and they enter', rolesOf(await enter(player)) === 'PLAYER');

	// 10. Switch off, a new organizer: approving gives the access with both roles.
	await settings('PLAYER', false);
	const late = await newSession('late');
	await open(late.page, ASK);
	await signUpAndLogIn(late);
	await late.page.click('button:has-text("Send request")');
	check('switch off: a new organizer can ask and has no access', !!await requestOf(late, 'ORGANIZER') && await enter(late) === null);
	await answer(await requestOf(late, 'ORGANIZER'), true);
	check('approved: enters with both roles', rolesOf(await enter(late)) === 'PLAYER,ORGANIZER');
	check('...and the request for PLAYER closes', (await requestOf(late, 'PLAYER')).status === 'APPROVED');

	check('nothing left the machine', external.length === 0, external.join(', '));
} catch (e) {
	check('script ran without errors', false, e.stack);
} finally {
	cleanUp();
	await browser.close();
}
process.exit(failed() ? 1 : 0);
