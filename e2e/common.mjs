// Shared helpers for the browser checks. See README.md.
import { chromium } from 'playwright';
import { execSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { mkdirSync } from 'node:fs';
import path from 'node:path';

export const BASE = 'http://localhost:8081';
const PROJECT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

/**
 * A fresh Chromium with no profile, where every host except localhost resolves to "not found":
 * redirects to external callbacks (e.g. Postman's, with an authorization code) fail before a
 * single byte is sent. Playwright's request interception does NOT apply to redirect hops, so
 * this DNS rule is the only reliable block (proven by block-check.mjs).
 */
export function launchBrowser() {
	return chromium.launch({ args: ['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost'] });
}

/** Runs one SQL statement in the local Docker database and returns its output (unaligned). */
export function sql(statement) {
	return execSync(`docker compose exec -T postgres psql -U gatekeeper -d gatekeeper -tAc "${statement}"`, { cwd: PROJECT })
		.toString().trim();
}

/** Every test user's email ends with this, so they can always be found and deleted. */
export const TEST_EMAIL_SUFFIX = 'e2e@example.com';

/** Deletes the test users and everything that points to them (role requests, grants, authorizations). */
export function deleteTestUsers() {
	const users = `select id from gatekeeper.user_account where email like '%${TEST_EMAIL_SUFFIX}'`;
	sql(`delete from gatekeeper.role_request where user_id in (${users})`);
	sql(`delete from gatekeeper.user_access where user_id in (${users})`);
	sql(`delete from gatekeeper.oauth2_authorization where principal_name in (select id::text from (${users}) u)`);
	sql(`delete from gatekeeper.user_account where email like '%${TEST_EMAIL_SUFFIX}'`);
}

/** Prints one check and remembers failures for the exit code. */
export function checker() {
	let failed = false;
	return {
		check(label, ok, detail = '') {
			console.log(`${ok ? 'OK  ' : 'FAIL'} ${label}${detail ? ` (${detail})` : ''}`);
			if (!ok) failed = true;
		},
		failed: () => failed,
	};
}

/** Screenshot folder (ignored by git), cleared by the caller's numbering. */
export function screenshotDir(name) {
	const dir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), 'screenshots', name);
	mkdirSync(dir, { recursive: true });
	return dir;
}
