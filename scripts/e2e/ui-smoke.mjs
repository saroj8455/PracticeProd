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
await d.waitForSelector('[data-test="service-Elasticsearch"]', { timeout: 15000 });
const svc = await d.$$eval('[data-test^="service-"]', cs => cs.map(c => c.dataset.test.slice(8) + ':' + (c.textContent.includes('● UP') ? 'up' : 'down')));
ok('system page: Postgres, Redis and Kafka up, Elasticsearch shown', ['PostgreSQL:up', 'Redis:up', 'Kafka:up'].every(s => svc.includes(s))
  && svc.some(s => s.startsWith('Elasticsearch:')), svc.join(' '));
const sysBanner = await d.$eval('[data-test="system-banner"]', e => e.textContent);
ok('system page: banner says all systems operational', sysBanner.includes('All systems operational'), sysBanner.trim().slice(0, 60));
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

// Redis & Elasticsearch track (docs/reference/redis-es-*.{csv,md})
await d.goto(`${BASE}/redis-es`, { waitUntil: 'networkidle0' });
await waitRows(d);
const rRows = await texts(d, 'tr.mat-mdc-row td:first-child');
ok('Redis & ES tracker lists R01–R13 and E01–E14', rRows.length === 27 && rRows[0] === 'R01' && rRows.at(-1) === 'E14', `${rRows.length} rows`);
const rCats = await d.$$eval('button.cat', b => b.length);
ok('Redis & ES tracker shows its 3 categories', rCats === 3, `${rCats} categories`);
const rNav = await d.$eval('a.nav-item.active', a => a.textContent.trim());
ok('sidebar highlights Redis & ES tracker', rNav.includes('Redis & ES tracker'), rNav);
await d.screenshot({ path: `${SHOTS}/18-desktop-redis-es.png` });
await d.click('tr.mat-mdc-row');
await d.waitForFunction(() => location.pathname === '/redis-es/R01');
await d.waitForSelector('.pp-md pre');
const rTitle = await d.$eval('h1.title', e => e.textContent.replace(/\s+/g, ' ').trim());
const rCrumb = await d.$eval('header.topbar .crumbs', e => e.textContent.replace(/\s+/g, ' ').trim());
ok('R01 problem page with its breadcrumb', rTitle.startsWith('R01') && rCrumb.includes('Redis & ES') && rCrumb.includes('R01'), `${rTitle} | ${rCrumb}`);
await d.screenshot({ path: `${SHOTS}/19-desktop-redis-es-problem.png` });
await d.goto(`${BASE}/redis-es/R13`, { waitUntil: 'networkidle0' });
await d.waitForSelector('h1.title');
await d.click('a[aria-label="Next problem"]');
await d.waitForFunction(() => location.pathname === '/redis-es/E01' && document.querySelector('h1.title')?.textContent.includes('E01'));
ok('next after R13 -> E01 (same track)', true);
const backLink = await d.$eval('a.back', a => a.getAttribute('href'));
ok('back link goes to the Redis & ES tracker', backLink === '/redis-es', backLink);
await d.goto(`${BASE}/redis-es-guide#E10`, { waitUntil: 'networkidle0' });
await d.waitForSelector('article.problem');
const rArts = await d.$$eval('article.problem', a => a.length);
ok('Redis & ES guide renders 27 problems', rArts === 27, `${rArts} problems`);
await sleep(1200);
const rTop = await d.$eval('#E10', e => Math.round(e.getBoundingClientRect().top));
ok('Redis & ES guide #E10 deep link scrolls to the problem', rTop >= 0 && rTop < 200, `top ${rTop}px`);
const openHref = await d.$eval('#E10 a[href*="/redis-es/"]', a => a.getAttribute('href'));
ok('guide "Open" links to the Redis & ES problem page', openHref === '/redis-es/E10', openHref);
await d.screenshot({ path: `${SHOTS}/20-desktop-redis-es-guide.png` });
await d.goto(`${BASE}/practice`, { waitUntil: 'networkidle0' });
await waitRows(d);
pRows = await d.$$eval('tr.mat-mdc-row', r => r.length);
ok('200-problem tracker unchanged after visiting Redis & ES', pRows === 200, `${pRows} rows`);

// Redis & ES lab (redis-es-lab branch): broken vs fixed side by side
await d.goto(`${BASE}/redis-es-lab`, { waitUntil: 'networkidle0' });
await d.waitForFunction(() => document.querySelector('[data-test="redis-state"]')?.textContent.startsWith('Up'), { timeout: 15000 });
ok('lab: Redis shown as up', true);
const labCards = await d.$$eval('app-lab-run-card .pid', c => c.map(x => x.textContent.trim()).filter(t => t.startsWith('R')).length);
ok('lab: 13 Redis problem cards', labCards === 13, `${labCards} cards`);
const runBoth = async id => {
  const cards = await d.$$('app-lab-run-card');
  const ids = await d.$$eval('app-lab-run-card .pid', c => c.map(x => x.textContent.trim()));
  const card = cards[ids.indexOf(id)];
  await card.$eval('button.run-both', b => b.click());
  await d.waitForFunction(c => c.querySelectorAll('section.col.ok, section.col.bad').length === 2 && !c.querySelector('mat-progress-bar'),
    { timeout: 60000 }, card);
  return card.$$eval('section.col', cols => cols.map(c => c.classList.contains('ok') ? 'ok' : 'bad'));
};
for (const id of ['R02', 'R04', 'R05', 'R08', 'R11', 'R12']) {
  const v = await runBoth(id);
  ok(`lab: ${id} broken shows the problem, fixed solves it`, v[0] === 'bad' && v[1] === 'ok', v.join(','));
}
await d.screenshot({ path: `${SHOTS}/22-desktop-lab-redis.png` });
const esUp = await d.$eval('[data-test="es-state"]', e => e.textContent.startsWith('Up'));
const searchCards = await d.$$('app-lab-search');
if (esUp && searchCards.length) {
  const e02 = searchCards[1];
  await e02.$$eval('.presets button', bs => bs.filter(b => b.textContent.trim() === 'couch')[0].click());
  await d.waitForFunction(c => c.querySelectorAll('section.col .engine').length === 2 && !c.querySelector('mat-progress-bar'), { timeout: 30000 }, e02);
  const cols = await e02.$$eval('section.col', cs => cs.map(c => c.querySelectorAll('.hits li:not(.none)').length));
  ok('lab: E02 "couch" finds nothing broken, sofas fixed', cols[0] === 0 && cols[1] > 0, cols.join(' vs '));
  const ac = await d.$('app-lab-autocomplete');
  await ac.$eval('input', i => i.scrollIntoView());
  await (await ac.$('input')).type('zentro wire', { delay: 40 });
  await d.waitForFunction(c => [...c.querySelectorAll('section.col')].every(s => s.querySelectorAll('.suggestions li:not(.none)').length > 0), { timeout: 30000 }, ac);
  await sleep(1500);
  const req = await ac.$$eval('.stats span:first-child b', b => b.map(x => +x.textContent));
  ok('lab: E03 debounced version sends far fewer requests', req[1] >= 1 && req[1] < req[0], req.join(' vs '));
  await d.screenshot({ path: `${SHOTS}/23-desktop-lab-search.png` });
  const e05 = searchCards[3];
  await e05.$$eval('.presets button', bs => bs.filter(b => b.textContent.trim() === 'headphones')[0].click());
  await d.waitForFunction(c => c.querySelectorAll('section.col .note').length === 2 && !c.querySelector('mat-progress-bar'), { timeout: 30000 }, e05);
  const notes = await e05.$$eval('section.col .note', n => n.map(x => x.textContent));
  ok('lab: E05 best seller first only when sales are boosted', !notes[0].includes('position 1') && notes[1].includes('position 1'), notes.join(' | '));
  for (const id of ['E09', 'E14']) {
    const v = await runBoth(id);
    ok(`lab: ${id} broken shows the problem, fixed solves it`, v[0] === 'bad' && v[1] === 'ok', v.join(','));
  }
  await d.screenshot({ path: `${SHOTS}/25-desktop-lab-es-runs.png` });
} else {
  ok('lab: Elasticsearch steps shown when search is not ready', !!(await d.$('[data-test="setup"]')));
}
if (esUp) {
  // Elasticsearch in production: E10 / E13 need only Elasticsearch, E06-E08 the orders setup
  for (const id of ['E10', 'E13']) {
    const v = await runBoth(id);
    ok(`lab: ${id} broken shows the problem, fixed solves it`, v[0] === 'bad' && v[1] === 'ok', v.join(','));
  }
  if (await d.$('[data-test="orders-state"]')) {
    for (const id of ['E07', 'E08']) {
      const v = await runBoth(id);
      ok(`lab: ${id} broken shows the problem, fixed solves it`, v[0] === 'bad' && v[1] === 'ok', v.join(','));
    }
  } else {
    ok('lab: orders setup step shown before E06-E08', !!(await d.$('[data-test="orders-setup"]')));
  }
  await d.screenshot({ path: `${SHOTS}/26-desktop-lab-es-prod.png` });
}

const missing = await fetch(`${BASE}/reference/nope.md`).then(r => r.status);   // from Node: keeps the browser console clean
ok('missing reference file -> 404 (no SPA fallback)', missing === 404, String(missing));

// desktop: hide / show the sidebar with the menu button and the logo
await d.goto(`${BASE}/dashboard`, { waitUntil: 'networkidle0' });
const menu = () => d.evaluate(() => ({ open: document.querySelector('mat-sidenav').classList.contains('mat-drawer-opened'),
  left: Math.round(document.querySelector('mat-sidenav-content').getBoundingClientRect().left) }));
const states = [];
const step = async sel => { await d.click(sel); await sleep(700); const s = await menu(); states.push(`${s.open}@${s.left}`); };
await step('button.menu-btn');                       // hide
await d.screenshot({ path: `${SHOTS}/15-desktop-menu-hidden.png` });
await d.reload({ waitUntil: 'networkidle0' });
const kept = await menu();
await step('header.topbar .logo-btn');               // logo shows it again
await step('mat-sidenav .logo-btn');                 // logo hides it
await step('button.menu-btn');                       // show
ok('desktop: menu button and logo hide/show the sidebar', states.join(' ') === 'false@0 true@264 false@0 true@264', states.join(' '));
ok('desktop: hidden sidebar is remembered after reload', kept.open === false && kept.left === 0);

// load tests page: fixed metrics, so the checks don't depend on which tests were run on this machine
const at = Math.floor(Date.now() / 1000) - 3600;
const series = (id, t, name, p95, n) => [['k6_http_reqs_total', n], ['k6_http_req_duration_p50', p95 / 2], ['k6_http_req_duration_p95', p95]]
  .map(([m, v]) => ({ metric: { __name__: m, testid: id, name, status: '200', expected_response: 'true' }, values: [[t, String(v)]] }));
const fake = { status: 'success', data: { result: [
  ...series('p001-before', at, '/api/problems/p001/export', 4, 100), ...series('p001-after', at + 600, '/api/problems/p001/export', 0.4, 900),
  ...series('smoke', at + 900, '/api/ping', 0.01, 50),
  ...['p001-before', 'p001-after', 'smoke'].map((testid, i) => ({ metric: { __name__: 'k6_vus', testid }, values: [[at + [0, 600, 900][i], '5']] })) ] } };
const mockMetrics = async page => {
  await page.setRequestInterception(true);
  page.on('request', r => r.url().includes('/prometheus/api/v1/query')
    ? r.respond({ contentType: 'application/json', body: JSON.stringify(fake) }) : r.continue());
};
const real = await fetch(`${BASE}/prometheus/api/v1/query?query=up`).then(r => r.json());
ok('Prometheus query endpoint reachable through Nginx', real.status === 'success');
const blocked = await fetch(`${BASE}/prometheus/api/v1/status/config`).then(r => r.status);
ok('rest of the Prometheus API is not exposed', blocked === 404, String(blocked));
const l = await newPage({ width: 1366, height: 900 });
await l.goto(`${BASE}/load-tests`, { waitUntil: 'networkidle0' });
ok('load tests page works with the real Prometheus', (await l.$('.runs')) !== null || (await l.evaluate(() => document.body.textContent.includes('No load tests yet'))));
await l.screenshot({ path: `${SHOTS}/16-desktop-load-tests.png` });
await mockMetrics(l);
await l.reload({ waitUntil: 'networkidle0' });
const cmp = (await texts(l, '.compare tr.mat-mdc-row td')).join(' | ');
ok('load tests: picks before/after of a problem and compares p95', cmp.includes('4.00 s → 400 ms') && cmp.includes('90% lower'), cmp);
ok('load tests: lists every run, newest first', (await texts(l, '.runs tr.mat-mdc-row td:first-child')).join() === 'smoke,p001-after,p001-before');
await l.click('.pickers mat-form-field:last-child mat-select');
await l.waitForSelector('mat-option');
await l.evaluate(() => [...document.querySelectorAll('mat-option')].find(o => o.textContent.trim() === 'smoke').click());
await l.waitForFunction(() => location.search === '?before=p001-before&after=smoke');
ok('load tests: chosen comparison is kept in the URL', true);
await l.close();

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
await m.goto(`${BASE}/redis-es`, { waitUntil: 'networkidle0' });
await waitRows(m);
ok('mobile: no horizontal overflow (Redis & ES tracker)', await noHScroll(m));
await m.goto(`${BASE}/redis-es/E01`, { waitUntil: 'networkidle0' });
await m.waitForSelector('.pp-md pre');
ok('mobile: no horizontal overflow (Redis & ES problem)', await noHScroll(m));
await m.screenshot({ path: `${SHOTS}/21-mobile-redis-es-problem.png` });

await m.goto(`${BASE}/redis-es-lab`, { waitUntil: 'networkidle0' });
await m.waitForSelector('app-lab-run-card');
ok('mobile: no horizontal overflow (Redis & ES lab)', await noHScroll(m));
await m.screenshot({ path: `${SHOTS}/24-mobile-lab.png` });

await mockMetrics(m);
await m.goto(`${BASE}/load-tests`, { waitUntil: 'networkidle0' });
await m.waitForSelector('.compare tr.mat-mdc-row');
ok('mobile: no horizontal overflow (load tests)', await noHScroll(m));
const verdictRight = await m.$eval('.verdict', e => Math.round(e.getBoundingClientRect().right));
ok('mobile: comparison result fully visible', verdictRight <= 374, `ends at ${verdictRight}px`);
await m.screenshot({ path: `${SHOTS}/17-mobile-load-tests.png` });

ok('no unexpected browser console errors', consoleErrors.length === 0, consoleErrors.slice(0, 3).join(' || '));

await browser.close();
for (const r of results) console.log(`${r.pass ? 'PASS' : 'FAIL'}  ${r.name}${r.extra ? '  [' + r.extra + ']' : ''}`);
const failed = results.filter(r => !r.pass).length;
console.log(`\n${results.length - failed}/${results.length} passed`);
process.exit(failed ? 1 : 0);
