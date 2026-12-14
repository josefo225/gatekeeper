// Proves the DNS block of launchBrowser(): a navigation to an external host fails before
// anything is sent, while the request event still shows the URL. Needs no gatekeeper.
import { launchBrowser, checker } from './common.mjs';

const { check, failed } = checker();
const browser = await launchBrowser();
const page = await browser.newPage();
const seen = [];
page.on('request', r => seen.push(r.url()));
let error = '';
try {
	await page.goto('https://oauth.pstmn.io/v1/callback?probe=1');
} catch (e) {
	error = e.message.split('\n')[0];
}
check('navigation to an external host is blocked', /ERR_NAME_NOT_RESOLVED/.test(error), error);
check('the request event still shows the URL', seen.some(url => url.startsWith('https://oauth.pstmn.io/')));
await browser.close();
process.exitCode = failed() ? 1 : 0;
