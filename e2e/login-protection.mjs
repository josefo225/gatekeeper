// Login protection (feature "Login protection"). See README.md.
// Every failed login takes about the same time (a wrong password, an unknown email and an
// inactive user all run one bcrypt check), so the timing doesn't reveal which accounts exist;
// and the logins are counted for Prometheus. The form is posted from Node (its own session and
// CSRF token each time) to time only gatekeeper's answer, not a browser's rendering.
import { BASE, sql, checker, deleteTestUsers, TEST_EMAIL_SUFFIX } from './common.mjs';

const MANAGEMENT = 'http://localhost:8091/actuator';
const ACTIVE = `login-active.${TEST_EMAIL_SUFFIX}`;
const INACTIVE = `login-inactive.${TEST_EMAIL_SUFFIX}`;
const UNKNOWN = `login-unknown.${TEST_EMAIL_SUFFIX}`;
const PASSWORD = 'a long password';
const TRIES = 9;
const { check, failed } = checker();
deleteTestUsers();

/** A fresh session: its cookie and the login form's CSRF token. */
async function loginForm() {
	const response = await fetch(`${BASE}/login`);
	const cookie = response.headers.getSetCookie().map(c => c.split(';')[0]).join('; ');
	const csrf = (await response.text()).match(/name="_csrf"\s+value="([^"]+)"/)[1];
	return { cookie, csrf };
}

async function post(path, cookie, fields) {
	return fetch(`${BASE}${path}`, { method: 'POST', redirect: 'manual', body: new URLSearchParams(fields),
		headers: { 'Content-Type': 'application/x-www-form-urlencoded', Cookie: cookie } });
}

/** Posts the login form; returns where it redirects and how long gatekeeper took. */
async function login(email, password) {
	const { cookie, csrf } = await loginForm();
	const start = performance.now();
	const response = await post('/login', cookie, { email, password, _csrf: csrf });
	return { ms: performance.now() - start, location: response.headers.get('location') };
}

async function signup(email) {
	const { cookie, csrf } = await loginForm();
	await post('/signup', cookie, { email, name: 'Login Protection', password: PASSWORD, _csrf: csrf });
}

async function attempts(result) {
	const text = await (await fetch(`${MANAGEMENT}/prometheus`)).text();
	const line = text.split('\n').find(l => l.startsWith('gatekeeper_login_attempts_total{') && l.includes(`result="${result}"`));
	return line ? Number(line.split(' ').at(-1)) : NaN;
}

const median = values => [...values].sort((a, b) => a - b)[Math.floor(values.length / 2)];

try {
	// 0. An active and an inactive user (deactivated by SQL to set up the test).
	await signup(ACTIVE);
	await signup(INACTIVE);
	sql(`update gatekeeper.user_account set active = false where email = '${INACTIVE}'`);
	check('test users created', sql(`select count(*) from gatekeeper.user_account where email in ('${ACTIVE}', '${INACTIVE}')`) === '2');
	const failuresBefore = await attempts('failure');
	const successesBefore = await attempts('success');
	check('the login counter is published on /actuator/prometheus', !Number.isNaN(failuresBefore) && !Number.isNaN(successesBefore));

	// 1. Warm up (first requests are slower), then time each kind of failed login, interleaved.
	await login(UNKNOWN, PASSWORD);
	const times = { 'wrong password': [], 'unknown email': [], 'inactive user': [] };
	const locations = new Set();
	for (let i = 0; i < TRIES; i++) {
		for (const [kind, email, password] of [['wrong password', ACTIVE, 'a wrong password'],
			['unknown email', UNKNOWN, PASSWORD], ['inactive user', INACTIVE, PASSWORD]]) {
			const result = await login(email, password);
			times[kind].push(result.ms);
			locations.add(result.location);
		}
	}
	check('every failed login gets the same answer', locations.size === 1 && [...locations][0].endsWith('/login?error'),
		[...locations].join(', '));
	const medians = Object.fromEntries(Object.entries(times).map(([kind, ms]) => [kind, Math.round(median(ms))]));
	const reference = medians['wrong password'];
	for (const kind of ['unknown email', 'inactive user']) {
		// Without the bcrypt check an answer takes a small fraction of the time.
		check(`${kind} takes about as long as a wrong password (${medians[kind]} ms vs ${reference} ms)`,
			medians[kind] >= reference * 0.5 && medians[kind] <= reference * 2);
	}

	// 2. A good login still works; the counter saw every attempt.
	const good = await login(ACTIVE, PASSWORD);
	check(`the right password still logs in (${good.location})`, !good.location.includes('error'));
	const failures = await attempts('failure') - failuresBefore;
	const successes = await attempts('success') - successesBefore;
	check(`failed logins counted (${failures})`, failures === TRIES * 3 + 1);
	check(`successful logins counted (${successes})`, successes === 1);
} catch (e) {
	check('script ran without errors', false, e.stack);
} finally {
	deleteTestUsers();
}
process.exit(failed() ? 1 : 0);
