// SPDX-License-Identifier: MIT
// Headless Chrome test of the S3&K level map (#10) in the A.I.R. web build.
//
//   AIR_TEST=tests/air-map-test.mjs AIR_FAKEPAD=1 tools/air/web-serve-test.sh "?stage=aiz1&char=sonic"
//   (node tests/air-map-test.mjs <url> <shot-dir> [chrome-path]; MAP_TAG names the screenshots, default from ?stage / ?char)
//
// In a quick-started level: game speed with the map closed, M opens the map (the game pauses: timer stops), overlay
// screenshot at the player, zoomed-out viewer screenshots, Esc closes (game speed again), run right, reopen with the page's
// Map button (player marker moved right), close with gamepad B, open with gamepad Select, close with M. Prints timings
// (open, info, stamps, chunk renders per mip level, draw rate with the map open) and writes <shot-dir>/<tag>-map.json.
// Fails on console errors or failed checks.
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';

const [url, shots, chromeArg] = process.argv.slice(2);
const chrome = chromeArg || process.env.CHROME;
const params = new URL(url).searchParams;
const TAG = process.env.MAP_TAG || `${params.get('stage') || 'game'}-${params.get('char') || 'default'}`;
fs.mkdirSync(shots, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
setTimeout(() => { console.log('WATCHDOG: timeout'); process.exit(2); }, 12 * 60 * 1000);

const browser = await puppeteer.launch({
  executablePath: chrome,
  headless: 'new',
  args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
         '--autoplay-policy=no-user-gesture-required', '--window-size=1280,720'],
  defaultViewport: { width: 1280, height: 720 },
  protocolTimeout: 10 * 60 * 1000,
});
const page = await browser.newPage();
if (process.env.AIR_FAKEPAD) {
  await page.evaluateOnNewDocument(() => {
    const pad = { id: 'Fake Pad (STANDARD GAMEPAD Vendor: 045e Product: 028e)', index: 0, connected: true, mapping: 'standard',
      timestamp: 1, axes: [0, 0, 0, 0], buttons: Array.from({ length: 17 }, () => ({ pressed: false, touched: false, value: 0 })) };
    window.__fakePad = pad;
    navigator.getGamepads = () => [pad, null, null, null];
    window.addEventListener('load', () => { const e = new Event('gamepadconnected'); e.gamepad = pad; window.dispatchEvent(e); });
  });
}
const errors = [], failures = [], result = { tag: TAG, url };
page.on('console', (m) => {
  const t = m.text();
  if (m.type() === 'error') errors.push(t);
  if (process.env.MAP_VERBOSE || /sonic123|map/i.test(t) || m.type() === 'error') console.log(`[${m.type()}] ${t.slice(0, 240)}`);
});
page.on('pageerror', (e) => errors.push('pageerror: ' + e.message));
const check = (name, ok, detail) => { console.log(`check ${name}: ${ok ? 'OK' : 'FAIL'}${detail !== undefined ? ' (' + detail + ')' : ''}`); if (!ok) failures.push(name); };
const shot = async (name) => { await page.screenshot({ path: `${shots}/${TAG}-${name}.png` }); console.log('shot', `${TAG}-${name}`); };
const engine = (fn, args = []) => page.evaluate((fn, args) => {
  const f = window.Module && Module['_sonic123_' + fn];
  return (typeof f === 'function') ? f(...args) : null;
}, fn, args);
const timer = () => engine('debugInfo', [0]);		// game timer (frames), stops while paused
const frames = () => engine('debugInfo', [9]);	// simulation frame number
// simulated frames per second (60 = full speed)
const rate = async (ms) => { const t0 = Date.now(), a = await frames(); await sleep(ms); return Math.round((await frames() - a) / ((Date.now() - t0) / 1000)); };
const pad = (i, v) => page.evaluate((i, v) => { const p = window.__fakePad; p.buttons[i] = { pressed: !!v, touched: !!v, value: v }; p.timestamp++; }, i, v);
const press = async (k) => { await page.keyboard.down(k); await sleep(120); await page.keyboard.up(k); };
const mapOpen = () => page.evaluate(() => !!(window.sonic123MapView && window.sonic123MapView.info && window.sonic123MapView.perf.ready));
const waitMap = async (open, ms = 20000) => {
  const t0 = Date.now();
  while (Date.now() - t0 < ms) {
    const o = open ? await mapOpen() : await page.evaluate(() => !window.sonic123MapView);
    if (o) return Date.now() - t0;
    await sleep(50);
  }
  return -1;
};
// Wait until every visible chunk is drawn at the wanted mip level (two frames in a row)
const settle = async () => {
  let ok = 0;
  for (let i = 0; i < 200 && ok < 2; i++) {
    await sleep(100);
    const missing = await page.evaluate(() => { const v = window.sonic123MapView; if (!v) return 0; v.scheduleDraw(); return v.missing; });
    ok = (missing === 0) ? ok + 1 : 0;
  }
};
const view = (fn, ...args) => page.evaluate((fn, args) => { const v = window.sonic123MapView; return v ? v[fn](...args) : null; }, fn, args);
const setCam = (z, cx, cy) => page.evaluate((z, cx, cy) => {
  const v = window.sonic123MapView;
  v.cam.z = z;
  v.cam.x = cx - innerWidth / 2 / z;
  v.cam.y = cy - innerHeight / 2 / z;
  v.scheduleDraw();
}, z, cx, cy);
const mapInfo = () => page.evaluate(() => {
  const v = window.sonic123MapView, inf = v.info, groups = {};
  for (const o of v.objects) if (o.state !== 2) groups[o.group] = (groups[o.group] || 0) + 1;
  return {
    name: v.titleEl.textContent, zone: inf.zone, act: inf.act, w: inf.w, h: inf.h, key: inf.key, player: inf.player, water: inf.water,
    rings: inf.rings.length, ringsTotal: inf.ringsTotal, ringsTaken: inf.ringsTaken, objects: v.objects.length,
    objectsLoaded: v.objects.filter((o) => o.state === 1).length, objectsWithStamp: v.objects.filter((o) => o.stamp >= 0).length,
    stamps: inf.stamps.length, groups, status: v.statusEl.textContent, perf: v.perf,
  };
});

// ---- start: quick-started level -----------------------------------------------------------------------------------------
const t0 = Date.now();
await page.goto(url, { waitUntil: 'load' });
await page.waitForFunction(() => {
  const c = document.getElementById('canvas');
  return c && c.width > 0 && document.getElementById('status').offsetParent === null;
}, { timeout: 8 * 60 * 1000, polling: 1000 });
console.log(`page started after ${((Date.now() - t0) / 1000).toFixed(1)} s`);
{
  const t1 = Date.now();
  let st = 0;
  while (Date.now() - t1 < 180000) { st = await engine('getState'); if (st !== null && (st & 4)) break; await sleep(500); }
  check('map available in the level', (st & 4) !== 0, `state ${st}`);
}
await sleep(6000);	// title card
await page.focus('#canvas');
result.rateBefore = await rate(5000);
console.log(`game speed, map closed: ${result.rateBefore} frames/s`);

// run right a bit so the player is not at the start position
await page.keyboard.down('ArrowRight'); await sleep(1500); await page.keyboard.up('ArrowRight'); await sleep(500);

// ---- open with M --------------------------------------------------------------------------------------------------------
await press('m');
result.openMs = await waitMap(true);
check('M opens the map', result.openMs >= 0, `${result.openMs} ms`);
if (result.openMs < 0) { await shot('map-failed'); await finish(); }
const info1 = await mapInfo();
console.log('map info:', JSON.stringify(info1));
result.info = info1;
check('engine state says open', ((await engine('getState')) & 8) !== 0);
{
  const a = await timer(); await sleep(1500); const b = await timer();
  check('game paused while the map is open', a === b, `${a} -> ${b}`);
}
check('act has a size', info1.w > 1000 && info1.h >= 512, `${info1.w}x${info1.h}`);
check('player inside the act', info1.player.ok && info1.player.x > 0 && info1.player.x < info1.w && info1.player.y < info1.h + 256,
  `${info1.player.x},${info1.player.y}`);
check('player sprite (or an invisible frame)', info1.player.stamp >= 0 || info1.player.sprite === 0, `stamp ${info1.player.stamp}, frame ${info1.player.sprite}`);
check('rings found', info1.ringsTotal > 0, `${info1.rings} of ${info1.ringsTotal}`);
check('objects found', info1.objects > 20, info1.objects);
check('loaded objects drawn', info1.objectsWithStamp > 0, info1.objectsWithStamp);
await settle(); await sleep(800);
await shot('map-1-overlay');

// draw rate with the map open (the page's animation loop; the game is paused)
result.mapFps = await page.evaluate(() => new Promise((res) => {
  let n = 0; const t = performance.now();
  const f = () => { n++; if (performance.now() - t < 2000) requestAnimationFrame(f); else res(Math.round(n / ((performance.now() - t) / 1000))); };
  requestAnimationFrame(f);
}));
console.log(`page frames/s with the map open: ${result.mapFps}`);

// viewer: zoomed out around the player, then the whole act
await setCam(0.5, info1.player.x, info1.player.y); await settle(); await sleep(1500);
await shot('map-2-zoom-0.5');
const fitZ = await page.evaluate(() => { const v = window.sonic123MapView; return Math.min(innerWidth / v.info.w, (innerHeight - 60) / v.info.h); });
await setCam(fitZ, info1.w / 2, info1.h / 2); await settle(); await sleep(3000);
await shot('map-3-whole-act');
await setCam(1, info1.player.x + 400, info1.player.y); await settle(); await sleep(1200);
await shot('map-4-ahead');
// keyboard pan / zoom inside the map must not reach the game
await press('ArrowLeft'); await press('-'); await sleep(300);
const perf1 = (await mapInfo()).perf;
result.chunkMs = Object.fromEntries(Object.entries(perf1.chunks || {}).map(([L, e]) => [L, { n: e.n, avgMs: +(e.ms / e.n).toFixed(2) }]));
console.log('chunk renders:', JSON.stringify(result.chunkMs), 'open:', JSON.stringify({ open: perf1.open, info: perf1.info, ready: perf1.ready }));

// ---- close with Esc ----------------------------------------------------------------------------------------------------
await press('Escape');
check('Esc closes the map', (await waitMap(false)) >= 0);
await sleep(300);
check('engine state says closed', ((await engine('getState')) & 8) === 0);
await page.focus('#canvas');
result.rateAfter = await rate(5000);
console.log(`game speed after closing: ${result.rateAfter} frames/s`);
check('game runs at full speed after closing', result.rateAfter >= 55, result.rateAfter);

// ---- run right, reopen with the page's button: the marker moved -----------------------------------------------------------
await page.keyboard.down('ArrowRight'); await sleep(2500); await page.keyboard.up('ArrowRight'); await sleep(300);
await page.evaluate(() => document.getElementById('s123map').click());
check('Map button opens the map', (await waitMap(true)) >= 0);
if (!(await mapOpen())) { await shot('map-failed-reopen'); await finish(); }
const info2 = await mapInfo();
result.player = [info1.player, info2.player];
check('player marker moved', info2.player.x !== info1.player.x || info2.player.y !== info1.player.y,
  `${info1.player.x},${info1.player.y} -> ${info2.player.x},${info2.player.y}`);
console.log(`chunk cache: ${info2.key === info1.key ? 'kept (same act layout)' : 'rebuilt (layout changed)'}`);
await settle(); await sleep(800);
await shot('map-5-reopened');

if (process.env.AIR_FAKEPAD) {
  await pad(1, 1); await sleep(200); await pad(1, 0);
  check('gamepad B closes the map', (await waitMap(false)) >= 0);
  await sleep(500);
  await pad(8, 1); await sleep(200); await pad(8, 0);
  check('gamepad Select opens the map', (await waitMap(true)) >= 0);
  await sleep(500);
  await press('m');
  check('M closes the map', (await waitMap(false)) >= 0);
  await sleep(500);
}
await finish();

async function finish() {
  result.errors = errors;
  result.failures = failures;
  fs.writeFileSync(`${shots}/${TAG}-map.json`, JSON.stringify(result, null, 1));
  console.log(`console errors: ${errors.length}`);
  for (const e of errors) console.log('  ' + e.slice(0, 300));
  console.log(`failed checks: ${failures.length}` + (failures.length ? ' (' + failures.join(', ') + ')' : ''));
  await browser.close();
  process.exit((errors.length || failures.length) ? 1 : 0);
}
