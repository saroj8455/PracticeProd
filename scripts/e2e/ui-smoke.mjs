// UI smoke test: drives the real app in Chrome (desktop + iPhone-size) and asserts the main flows.
// Run:  cd scripts/e2e && npm install && npm test        (stack must be up: docker compose up -d)
// Env:  BASE_URL (default http://localhost:4200), CHROME_PATH (default: Chrome on Windows), SHOTS_DIR (default ./shots)
import puppeteer from 'puppeteer-core';
import { mkdirSync } from 'node:fs';

const BASE = process.env.BASE_URL ?? 'http://localhost:4200';
const SHOTS = process.env.SHOTS_DIR ?? new URL('./shots', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1');
mkdirSync(SHOTS, { recursive: true });
const results = [];
const consoleErrors = [];
const ok = (name, cond, extra = '') => { results.push({ name, pass: !!cond, extra }); };
const sleep = ms => new Promise(r => setTimeout(r, ms));

const browser = await puppeteer.launch({
  executablePath: process.env.CHROME_PATH ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe',
  headless: true, args: ['--no-first-run'],
});

async function newPage(viewport) {
  const page = await browser.newPage();
  await page.setViewport(viewport);
  page.on('console', m => { if (m.type() === 'error') consoleErrors.push(m.text()); });
  page.on('pageerror', e => consoleErrors.push(String(e)));
  return page;
}
const texts = (page, sel) => page.$$eval(sel, els => els.map(e => e.textContent.trim()));
const waitRows = page => page.waitForSelector('tr.mat-mdc-row', { timeout: 20000 });
const noHScroll = page => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1);

// ---------------- desktop ----------------
const d = await newPage({ width: 1366, height: 900 });
await d.goto(`${BASE}/`, { waitUntil: 'networkidle0' });
ok('root redirects to /dashboard', d.url().endsWith('/dashboard'));
await d.waitForSelector('.kpi .value');
const kpis = await texts(d, '.kpi .value');
ok('dashboard KPIs rendered (orders 10,00,000)', kpis[0] === '10,00,000', kpis.join(' | '));
const tb = await d.$eval('header.topbar', e => e.getBoundingClientRect().height);
ok('top bar full height on desktop', tb >= 60, `${tb}px`);
await d.waitForFunction(() => document.querySelector('header.topbar')?.textContent.includes('API online'), { timeout: 15000 });
ok('top bar health pill shows API online', true);
const brand = await d.$eval('mat-sidenav app-brand-logo', e => e.textContent.replace(/\s+/g, ' ').trim());
ok('sidebar shows brand logo + wordmark', brand.startsWith('PracticeProd'), brand);
const toolCount = await d.$$eval('mat-sidenav a[target="_blank"]', a => a.length);
ok('sidebar links the 4 local tools', toolCount === 4, `${toolCount} links`);
const recentCount = await d.$$eval('a.recent', a => a.length);
ok('dashboard shows latest orders feed', recentCount === 6, `${recentCount} rows`);
for (const asset of ['/favicon.svg', '/favicon.ico', '/manifest.webmanifest', '/assets/brand/apple-touch-icon.png']) {
  const status = await d.evaluate(u => fetch(u).then(r => r.status), asset);
  ok(`brand asset served: ${asset}`, status === 200, String(status));
}
const iconLink = await d.$eval('link[rel="icon"][type="image/svg+xml"]', e => e.getAttribute('href'));
ok('page declares the SVG favicon', iconLink === 'favicon.svg');
await d.screenshot({ path: `${SHOTS}/1-desktop-dashboard.png` });

await d.click('a.status-row[href*="status=PAID"]');
await d.waitForFunction(() => location.search.includes('status=PAID'));
await waitRows(d);
let chips = await texts(d, 'tr.mat-mdc-row app-status-chip');
ok('dashboard status row -> orders filtered PAID', chips.length === 20 && chips.every(c => c === 'Paid'), `${chips.length} rows`);

const tbOrders = await d.$eval('header.topbar', e => e.getBoundingClientRect().height);
ok('top bar not squeezed on long page', tbOrders >= 60, `${tbOrders}px`);

// sort by total (header click -> asc)
await d.evaluate(() => [...document.querySelectorAll('th')].find(t => t.textContent.includes('Total')).querySelector('.mat-sort-header-container').click());
await d.waitForFunction(() => location.search.includes('sort=total'));
await sleep(1500); await waitRows(d);
const totals = (await texts(d, 'tr.mat-mdc-row td:last-child')).map(t => Number(t.replace(/[^\d.]/g, '')));
ok('sort by Total ascending', totals.every((v, i) => i === 0 || totals[i - 1] <= v), totals.slice(0, 3).join(', '));

// paginator next
await d.click('button.mat-mdc-paginator-navigation-next');
await d.waitForFunction(() => location.search.includes('page=1'));
await sleep(1500);
const range = await d.$eval('.mat-mdc-paginator-range-label', e => e.textContent.trim());
ok('paginator next -> page 2', range.startsWith('21'), range);

// status filter via chips
await d.evaluate(() => [...document.querySelectorAll('mat-chip-option')].find(o => o.textContent.trim() === 'Cancelled').querySelector('button').click());
await d.waitForFunction(() => location.search.includes('status=CANCELLED'));
await sleep(1500); await waitRows(d);
chips = await texts(d, 'tr.mat-mdc-row app-status-chip');
ok('status chip -> Cancelled only, back to page 1', chips.length > 0 && chips.every(c => c === 'Cancelled') && d.url().includes('page=0'), `${chips.length} rows`);
await d.screenshot({ path: `${SHOTS}/2-desktop-orders-cancelled.png` });
const listUrl = d.url();

// row click -> detail
const firstId = (await texts(d, 'tr.mat-mdc-row td:first-child'))[0].replace('#', '');
await d.click('tr.mat-mdc-row td:nth-child(3)');
await d.waitForFunction(id => location.pathname === `/orders/${id}`, {}, firstId);
await d.waitForSelector('dl.kv');
const title = await d.$eval('h1', e => e.textContent.trim());
const steps = await d.$$eval('ol.steps li', l => l.length).catch(() => 0);
const banner = await d.$('.banner');
ok('detail shows progress tracker or cancelled banner', steps === 4 || !!banner, steps ? `${steps} steps` : 'cancelled banner');
ok('row click -> order detail', title === `Order #${firstId}`, title);
const itemRows = await d.$$eval('tr.mat-mdc-row', r => r.length);
ok('detail shows items', itemRows >= 1, `${itemRows} items`);
await d.screenshot({ path: `${SHOTS}/3-desktop-detail.png`, fullPage: true });

// browser back keeps filters
await d.goBack({ waitUntil: 'networkidle0' });
ok('back button restores list with same filters', d.url() === listUrl, d.url());

// deep link reload
await d.goto(`${BASE}/orders/1`, { waitUntil: 'networkidle0' });
await d.reload({ waitUntil: 'networkidle0' });
await d.waitForSelector('dl.kv');
ok('deep link /orders/1 survives reload', (await d.$eval('h1', e => e.textContent.trim())) === 'Order #1');

// error path: unknown order -> error card + snackbar, app keeps working
const errsBefore = consoleErrors.length;
await d.goto(`${BASE}/orders/999999999`, { waitUntil: 'networkidle0' });
await d.waitForFunction(() => document.body.textContent.includes('Order 999999999 not found'));
const errText = await d.$eval('main', e => e.textContent);
const snack = await d.$('.snack-error');
ok('unknown order -> friendly error + snackbar', errText.includes('Order 999999999 not found') && !!snack);
consoleErrors.splice(errsBefore); // the 404 network error is expected here

// bad query string is sanitised, not broken
await d.goto(`${BASE}/orders?size=99999&sort=hack&page=-5&status=NOPE`, { waitUntil: 'networkidle0' });
await waitRows(d);
ok('garbage query params fall back to defaults', (await d.$$eval('tr.mat-mdc-row', r => r.length)) === 20);

// system page
await d.goto(`${BASE}/system`, { waitUntil: 'networkidle0' });
await d.waitForFunction(() => document.body.textContent.includes('Asia/Kolkata') && document.body.textContent.includes('Round trip'));
ok('system page: backend UP in Asia/Kolkata', true);

// ---------------- mobile (iPhone 12-ish) ----------------
const m = await newPage({ width: 390, height: 844, deviceScaleFactor: 2, isMobile: true, hasTouch: true });
await m.goto(`${BASE}/dashboard`, { waitUntil: 'networkidle0' });
await m.waitForSelector('.kpi .value');
ok('mobile: no horizontal overflow (dashboard)', await noHScroll(m));
const navVisible = await m.$eval('mat-sidenav', e => e.classList.contains('mat-drawer-opened'));
ok('mobile: sidenav hidden by default', !navVisible);
await m.screenshot({ path: `${SHOTS}/4-mobile-dashboard.png` });

await m.click('button[aria-label="Open menu"]');
await m.waitForSelector('mat-sidenav.mat-drawer-opened');
await sleep(500);
await m.screenshot({ path: `${SHOTS}/5-mobile-menu.png` });
await m.evaluate(() => [...document.querySelectorAll('mat-sidenav a')].find(a => a.textContent.includes('Orders')).click());
await m.waitForFunction(() => location.pathname === '/orders');
await waitRows(m); await sleep(800);
ok('mobile: menu navigates and closes', !(await m.$eval('mat-sidenav', e => e.classList.contains('mat-drawer-opened'))));
const mCols = await m.$$eval('tr.mat-mdc-header-row th', t => t.length);
ok('mobile: compact table (3 columns)', mCols === 3, `${mCols} cols`);
const lastRight = await m.$$eval('tr.mat-mdc-header-row th', t => Math.round(t[t.length - 1].getBoundingClientRect().right));
ok('mobile: every column visible (Total not cut off)', lastRight <= 390, `last column ends at ${lastRight}px`);
const subName = await m.$eval('tr.mat-mdc-row td:first-child .muted', e => e.textContent.trim()).catch(() => '');
ok('mobile: customer name shown under order #', subName.length > 0, subName);
ok('mobile: no horizontal overflow (orders)', await noHScroll(m));
await m.screenshot({ path: `${SHOTS}/6-mobile-orders.png` });

await m.goto(`${BASE}/orders/1`, { waitUntil: 'networkidle0' });
await m.waitForSelector('dl.kv');
ok('mobile: no horizontal overflow (detail)', await noHScroll(m));
await m.screenshot({ path: `${SHOTS}/7-mobile-detail.png`, fullPage: true });

ok('no unexpected browser console errors', consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' || '));

await browser.close();
for (const r of results) console.log(`${r.pass ? 'PASS' : 'FAIL'}  ${r.name}${r.extra ? '  [' + r.extra + ']' : ''}`);
const failed = results.filter(r => !r.pass).length;
console.log(`\n${results.length - failed}/${results.length} passed`);
process.exit(failed ? 1 : 0);
