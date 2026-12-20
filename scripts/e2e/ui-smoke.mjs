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
// the sort query has no index on purpose (naive base schema), so wait for the sorted page, not a fixed sleep
await d.waitForFunction(() => {
  const v = [...document.querySelectorAll('tr.mat-mdc-row td:last-child')].map(td => Number(td.textContent.replace(/[^\d.]/g, '')));
  return v.length > 1 && v.every((x, i) => i === 0 || v[i - 1] <= x);
}, { timeout: 20000 }).catch(() => {});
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
const active = await d.$eval('mat-sidenav .nav-item.active', e => [getComputedStyle(e.querySelector('[matListItemTitle]')).color, getComputedStyle(e.querySelector('mat-icon')).color].join(' / '));
ok('selected menu item is white on the dark sidebar', active === 'rgb(255, 255, 255) / rgb(165, 180, 252)', active);
await d.setViewport({ width: 1366, height: 700 }); await sleep(300);   // short window: the menu has to scroll
const bar = await d.$eval('mat-sidenav nav', e => [e.scrollHeight > e.clientHeight, getComputedStyle(e).scrollbarColor, getComputedStyle(e).scrollbarWidth].join(' '));
ok('sidebar scrollbar is slim and dark', bar.startsWith('true rgb(51, 61, 94)') && bar.endsWith('thin'), bar);
await d.screenshot({ path: `${SHOTS}/14-desktop-short-window.png` });
const clipped = [];
for (const width of [1100, 1366, 1440, 1920]) {
  await d.setViewport({ width, height: 900 }); await sleep(300);
  clipped.push(...await d.$$eval('.tools mat-icon', (i, w) => i.filter(e => e.clientWidth < e.scrollWidth || e.getBoundingClientRect().width < 22)
    .map(e => `${w}px:${e.textContent}`), width));
}
ok('local tools icons are never clipped (1100-1920px)', clipped.length === 0, clipped.join(', '));
await d.setViewport({ width: 1366, height: 900 });
const tip = async sel => {   // hover, read the Material tooltip ('' if none opens), move away
  await d.hover(sel); await sleep(400);
  const t = await d.$$eval('.mat-mdc-tooltip', e => e.map(x => x.textContent.trim()).join('|'));
  await d.mouse.move(700, 5); await sleep(400);
  return t;
};
const toolTip = await tip('.tools a');
ok('tool card shows its full description in a tooltip', toolTip === 'Dashboards: latency, JVM, pools', toolTip);
await d.screenshot({ path: `${SHOTS}/13-desktop-system.png` });

// practice tracker (docs/reference/practice-tracker.csv)
await d.goto(`${BASE}/practice`, { waitUntil: 'networkidle0' });
await waitRows(d);
let pRows = await d.$$eval('tr.mat-mdc-row', r => r.length);
ok('practice tracker lists all 200 problems', pRows === 200, `${pRows} rows`);
const catCount = await d.$$eval('button.cat', b => b.length);
ok('practice tracker shows progress per category', catCount === 12, `${catCount} categories`);
const crumb = await d.$eval('header.topbar .crumbs', e => e.textContent.replace(/\s+/g, ' ').trim());
ok('breadcrumb shows Practice section', crumb.includes('Practice') && crumb.includes('Tracker'), crumb);
await d.type('input[aria-label="Search problems"]', 'N+1');
await d.waitForFunction(() => location.search.includes('q=N%2B1'));
const found = await texts(d, 'tr.mat-mdc-row td:first-child');
ok('practice search filters and is kept in the URL', found.includes('P061') && found.length < 20, found.join(','));
await d.goto(`${BASE}/practice`, { waitUntil: 'networkidle0' });
await waitRows(d);
await d.evaluate(() => [...document.querySelectorAll('button.cat')].find(b => b.textContent.includes('Kafka')).click());
await d.waitForFunction(() => location.search.includes('category='));
pRows = await d.$$eval('tr.mat-mdc-row', r => r.length);
ok('category card filters the list', pRows === 15, `${pRows} rows`);
await d.screenshot({ path: `${SHOTS}/8-desktop-practice.png` });

// one problem page
await d.goto(`${BASE}/practice?q=P061`, { waitUntil: 'networkidle0' });
await waitRows(d);
await d.click('tr.mat-mdc-row');
await d.waitForFunction(() => location.pathname === '/practice/P061');
await d.waitForSelector('.pp-md pre');
const pTitle = await d.$eval('h1.title', e => e.textContent.replace(/\s+/g, ' ').trim());
ok('row click -> problem page with title', pTitle.startsWith('P061') && pTitle.includes('N+1'), pTitle);
const mdText = await d.$eval('.problem-body .pp-md', e => e.textContent);
ok('problem markdown rendered (sections + code)', ['Symptom:', 'Root cause:', 'Verify:', 'Practice:'].every(s => mdText.includes(s)));
await d.screenshot({ path: `${SHOTS}/9-desktop-problem.png` });
await d.click('a[aria-label="Next problem"]');
await d.waitForFunction(() => location.pathname === '/practice/P062' && document.querySelector('h1.title')?.textContent.includes('P062'));
ok('next button -> P062', true);
await d.goto(`${BASE}/practice/p001`, { waitUntil: 'networkidle0' });
await d.waitForSelector('h1.title');
const prevDisabled = await d.$eval('a[aria-label="Previous problem"]', a => a.getAttribute('aria-disabled') === 'true' || a.classList.contains('mat-mdc-button-disabled'));
ok('deep link /practice/p001 (any case) works, Prev disabled', prevDisabled);
await d.goto(`${BASE}/practice/P999`, { waitUntil: 'networkidle0' });
await d.waitForFunction(() => document.body.textContent.includes('Problem P999 not found'));
ok('unknown problem -> friendly not found', true);

// full guide, deep-linked to one problem
await d.goto(`${BASE}/guide#P061`, { waitUntil: 'networkidle0' });
await d.waitForSelector('article.problem');
const arts = await d.$$eval('article.problem', a => a.length);
ok('guide renders all 200 problems', arts === 200, `${arts} problems`);
const tocLinks = await d.$$eval('aside.toc a.toc-item', a => a.length);
ok('guide table of contents lists 200 problems', tocLinks === 200, `${tocLinks} links`);
await sleep(1200);
const top = await d.$eval('#P061', e => Math.round(e.getBoundingClientRect().top));
ok('guide #P061 deep link scrolls to the problem', top >= 0 && top < 200, `top ${top}px`);
await d.screenshot({ path: `${SHOTS}/10-desktop-guide.png` });
const longTip = await tip('aside.toc a.toc-item[href$="#P062"]');
ok('truncated guide entry shows the full title in a tooltip', longTip.startsWith('JOIN FETCH + pagination'), longTip);
const shortTip = await tip('aside.toc a.toc-item[href$="#P061"]');
ok('guide entry that fits has no tooltip', shortTip === '', shortTip);
const missing = await fetch(`${BASE}/reference/nope.md`).then(r => r.status);   // from Node: keeps the browser console clean
ok('missing reference file -> 404 (no SPA fallback)', missing === 404, String(missing));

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

await m.goto(`${BASE}/practice`, { waitUntil: 'networkidle0' });
await waitRows(m);
const pmCols = await m.$$eval('tr.mat-mdc-header-row th', t => t.length);
ok('mobile: practice table compact (3 columns)', pmCols === 3, `${pmCols} cols`);
ok('mobile: no horizontal overflow (practice)', await noHScroll(m));
await m.screenshot({ path: `${SHOTS}/11-mobile-practice.png` });
await m.goto(`${BASE}/practice/P061`, { waitUntil: 'networkidle0' });
await m.waitForSelector('.pp-md pre');
ok('mobile: no horizontal overflow (problem, code blocks scroll)', await noHScroll(m));
await m.screenshot({ path: `${SHOTS}/12-mobile-problem.png` });
await m.goto(`${BASE}/guide`, { waitUntil: 'networkidle0' });
await m.waitForSelector('article.problem');
ok('mobile: guide has jump-to menu instead of sidebar', !!(await m.$('mat-select[aria-label="Jump to a section"]')) && !(await m.$('aside.toc')));
ok('mobile: no horizontal overflow (guide)', await noHScroll(m));

ok('no unexpected browser console errors', consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' || '));

await browser.close();
for (const r of results) console.log(`${r.pass ? 'PASS' : 'FAIL'}  ${r.name}${r.extra ? '  [' + r.extra + ']' : ''}`);
const failed = results.filter(r => !r.pass).length;
console.log(`\n${results.length - failed}/${results.length} passed`);
process.exit(failed ? 1 : 0);
