// Signup, login and logout pages (feature "Signup and login pages"). See README.md.
import { BASE, launchBrowser, checker, deleteTestUsers, screenshotDir, TEST_EMAIL_SUFFIX } from './common.mjs';

const EMAIL = `pages.${TEST_EMAIL_SUFFIX}`;
const PASSWORD = 'a long password';
const OUT = screenshotDir('pages');
const { check, failed } = checker();
deleteTestUsers();

const browser = await launchBrowser();
const page = await (await browser.newContext({ viewport: { width: 1000, height: 760 } })).newPage();
const problems = [];
page.on('console', m => { if (m.type() === 'error') problems.push(`console: ${m.text()}`); });
page.on('requestfailed', r => problems.push(`request failed: ${r.url()}`));

let n = 0;
const shot = name => page.screenshot({ path: `${OUT}/${String(++n).padStart(2, '0')}-${name}.png`, fullPage: true });
const path = () => new URL(page.url()).pathname + new URL(page.url()).search;
const text = () => page.locator('body').innerText();

try {
	// 1. A protected page sends an anonymous user to the login page.
	await page.goto(`${BASE}/`);
	check(`anonymous / goes to login (${path()})`, path() === '/login');
	// The primary button's purple (--color-primary, the admin UI's dark theme).
	check('stylesheet applied', await page.locator('button').evaluate(b => getComputedStyle(b).backgroundColor) === 'rgb(167, 139, 250)');
	await shot('login');

	// 2. Signup link, then an invalid form: errors next to the fields, values kept, password not.
	await page.click('text=Sign up');
	check(`signup link (${path()})`, path() === '/signup');
	await shot('signup');
	await page.fill('#email', 'not-an-email');
	await page.fill('#name', '');
	await page.fill('#password', 'too short');
	await page.click('button[type=submit]');
	check('invalid email error shown', (await text()).includes('Enter a valid email.'));
	check('missing name error shown', (await text()).includes('Enter your name.'));
	check('password length error shown', (await text()).includes('between 12 and 128 characters.'));
	check('email typed is kept', await page.inputValue('#email') === 'not-an-email');
	check('password is not filled back in', await page.inputValue('#password') === '');
	await shot('signup-errors');

	// 3. Valid signup (mixed case, non-ASCII name): back to login with "Account created".
	await page.fill('#email', 'Pages.E2E@Example.com');
	await page.fill('#name', 'José Núñez');
	await page.fill('#password', PASSWORD);
	await page.click('button[type=submit]');
	check(`signup goes to login (${path()})`, path() === '/login?signup');
	check('"Account created" shown', (await text()).includes('Account created. You can now log in.'));
	await shot('account-created');

	// 4. Wrong password: one generic error.
	await page.fill('#email', EMAIL);
	await page.fill('#password', 'a wrong password');
	await page.click('button[type=submit]');
	check(`wrong password back to login (${path()})`, path() === '/login?error');
	check('generic error shown', (await text()).includes('Invalid email or password.'));
	await shot('login-error');

	// 5. Right password (upper-case email): logged in.
	await page.fill('#email', EMAIL.toUpperCase());
	await page.fill('#password', PASSWORD);
	await page.click('button[type=submit]');
	check(`login lands on home (${path()})`, new URL(page.url()).pathname === '/' && (await text()).includes('You are logged in'));
	await shot('home');

	// 6. Logout: back to login with a message; the home page needs login again.
	await page.click('text=Log out');
	check(`logout goes to login (${path()})`, path() === '/login?logout');
	check('"logged out" shown', (await text()).includes('You have been logged out.'));
	await shot('logged-out');
	await page.goto(`${BASE}/`);
	check(`after logout / needs login again (${path()})`, path() === '/login');

	// 7. The signup page on a phone-sized screen.
	await page.setViewportSize({ width: 390, height: 844 });
	await page.goto(`${BASE}/signup`);
	await shot('signup-mobile');

	check(`no console errors or failed requests ${JSON.stringify(problems)}`, problems.length === 0);
} finally {
	await browser.close();
	deleteTestUsers();
}
process.exitCode = failed() ? 1 : 0;
