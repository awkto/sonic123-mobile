// SPDX-License-Identifier: MIT
// Headless Chrome checks of the level map (#10) of the S1/S2 web build.
// usage: MODE=overlay|standalone node tests/web-map-test.js <url> <outdir>
//   (tools/web-test.sh runs it with WEB_TEST=web-map-test.js and serves dist-web/ with the game data; the URL quick-starts a stage)
//   overlay     game page: frame rate before; run right; M opens the map (the game's frame counter stops), screenshots at
//               the start zoom, zoomed out and the whole act; the map view's frame rate while dragging; Esc returns (frames
//               resume, frame rate after); run on, the Map button opens it again and the player marker has moved; the
//               gamepad's Back button (a fake standard pad) opens it and B closes it; console errors
//   standalone  map.html: every act of the game (ACTS="0 5 ..." to pick), objects and stamps per act, a screenshot of each
// Env: START_WAIT (ms after Play before the checks, default 7000), MOVE_MS (how long to hold right, default 2500).
'use strict';
const fs = require('fs');
const puppeteer = require('puppeteer');
const [url, out] = process.argv.slice(2);
const MODE = process.env.MODE || 'overlay';
fs.mkdirSync(out, { recursive: true });
const errors = [], log = [], results = {};
setTimeout(() => { console.log('WATCHDOG: timed out'); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(3); }, 420 * 1000);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const check = (ok, what) => { console.log((ok ? 'PASS ' : 'FAIL ') + what); if (!ok) errors.push('[check] ' + what); };

(async () => {
  const browser = await puppeteer.launch({
    headless: 'new',
    args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--window-size=1100,900',
           '--autoplay-policy=no-user-gesture-required'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1100, height: 900 });
  // a fake standard gamepad (navigator.getGamepads + gamepadconnected) for the Back / B buttons
  await page.evaluateOnNewDocument(() => {
    const pad = { id: 'Fake Pad (STANDARD GAMEPAD Vendor: 045e Product: 028e)', index: 0, connected: true, mapping: 'standard',
      timestamp: 1, axes: [0, 0, 0, 0], buttons: Array.from({ length: 17 }, () => ({ pressed: false, touched: false, value: 0 })) };
    window.__fakePad = pad;
    navigator.getGamepads = () => [pad, null, null, null];
    window.addEventListener('load', () => { const e = new Event('gamepadconnected'); e.gamepad = pad; window.dispatchEvent(e); });
  });
  page.on('console', (m) => {
    log.push('[' + m.type() + '] ' + m.text());
    if (m.type() === 'error') errors.push('[console] ' + m.text());
  });
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  const padButton = (i, v) => page.evaluate((i, v) => { const p = window.__fakePad; p.buttons[i] = { pressed: !!v, touched: !!v, value: v }; p.timestamp++; }, i, v);
  const waitFor = async (fn, ms, step = 100) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { if (await fn()) return Date.now() - t0; await sleep(step); } return -1; };
  const shotPage = (name) => page.screenshot({ path: `${out}/${name}.png` });
  // the map view's frames per second while something moves it
  const viewFps = async (ms, mover) => {
    const f0 = await page.evaluate(() => { const v = window.__s123Map || window.__map; return { f: v.perf.frames, d: v.perf.drawMs || 0 }; });
    const t0 = Date.now();
    await mover(ms);
    const f1 = await page.evaluate(() => { const v = window.__s123Map || window.__map; return { f: v.perf.frames, d: v.perf.drawMs || 0 }; });
    const dt = Date.now() - t0, n = f1.f - f0.f;
    return { fps: +(n * 1000 / dt).toFixed(1), drawMsAvg: +((f1.d - f0.d) / Math.max(1, n)).toFixed(2) };
  };
  const drag = async (ms) => {
    const t0 = Date.now();
    let k = 0;
    await page.mouse.move(700, 450);
    await page.mouse.down();
    while (Date.now() - t0 < ms) { k++; await page.mouse.move(700 + 250 * Math.sin(k / 6), 450 + 120 * Math.cos(k / 9)); await sleep(16); }
    await page.mouse.up();
  };

  if (MODE === 'overlay') {
    await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
    await page.waitForFunction('window.__s123Ready === true', { timeout: 90000 });
    await page.click('#play');
    const info = (n) => page.evaluate((n) => Module._s123_info(n), n); // 1 shown frames, 12 / 13 player x / y
    const gameFps = async (ms) => { const f0 = await info(1); await sleep(ms); return +(((await info(1)) - f0) * 1000 / ms).toFixed(1); };
    await sleep(+(process.env.START_WAIT || 7000));
    check(await page.evaluate(() => Module._s123_map_in_stage()) === 1, 'in a zone: the map is available');
    results.gameFpsBefore = await gameFps(3000);
    console.log('game fps before: ' + results.gameFpsBefore);
    await page.keyboard.down('ArrowRight'); await sleep(+(process.env.MOVE_MS || 2500)); await page.keyboard.up('ArrowRight');
    await sleep(300);
    const x0 = await info(12);

    // M opens it
    await page.focus('#canvas');
    let t0 = Date.now();
    await page.keyboard.press('m');
    const opened = await waitFor(() => page.evaluate(() => !!(window.__s123Map && window.__s123Map.info)), 5000, 20);
    results.openMs = Date.now() - t0;
    check(opened >= 0, 'M opens the map');
    await waitFor(() => page.evaluate(() => window.__s123Map.perf.capture !== undefined), 20000);
    const p = await page.evaluate(() => { const v = window.__s123Map; return { info: { zone: v.info.zone, act: v.info.act, player: v.info.player, sidekick: v.info.sidekick, water: v.info.water, objects: v.info.objects.length, layers: v.info.layers }, perf: v.perf, title: v.titleEl.textContent, status: v.statusEl.textContent }; });
    results.first = p;
    console.log('map: ' + JSON.stringify(p));
    check(Math.abs(p.info.player.x - x0) <= 8, `the player marker is where the game has him (${p.info.player.x} vs ${x0})`);
    check(p.info.objects > 20 && p.perf.stamps > 5, `objects listed (${p.info.objects}) and drawn by their scripts (${p.perf.stamps} stamps)`);
    await sleep(800);
    await shotPage('map-open');
    const fr0 = await info(1); await sleep(1000);
    check(await info(1) === fr0, 'the game is paused while the map is open (frame counter stops)');
    // the view redraws every animation frame while the player marker pulses: its frame rate with nothing else going on, with
    // and without the backdrop (the biggest image it scales each frame)
    results.viewFpsIdle = await viewFps(2000, sleep);
    await page.evaluate(() => { window.__s123Map.show.backdrop = false; window.__s123Map.drawBackdrop(); });
    results.viewFpsIdleNoBackdrop = await viewFps(2000, sleep);
    await page.evaluate(() => { window.__s123Map.show.backdrop = true; window.__s123Map.drawBackdrop(); });
    console.log('map view idle: ' + JSON.stringify(results.viewFpsIdle) + ', without the backdrop: ' + JSON.stringify(results.viewFpsIdleNoBackdrop));
    results.viewFpsDrag = await viewFps(3000, drag);
    console.log('map view while dragging: ' + JSON.stringify(results.viewFpsDrag));
    await page.keyboard.press('c'); await sleep(300);
    for (let i = 0; i < 6; i++) { await page.mouse.move(550, 450); await page.mouse.wheel({ deltaY: 300 }); await sleep(150); }
    await sleep(1500);
    await shotPage('map-zoomed-out');
    for (let i = 0; i < 8; i++) { await page.mouse.wheel({ deltaY: 400 }); await sleep(120); }
    await sleep(2500);
    results.viewFpsZoomedOut = await viewFps(3000, drag);
    console.log('map view zoomed out while dragging: ' + JSON.stringify(results.viewFpsZoomedOut));
    await sleep(1500);
    await shotPage('map-whole-act');
    // toggles: enemies off
    await page.click('.s1m .bar button.icon');
    await sleep(300);
    await shotPage('map-menu');
    await page.click('.s1m .menu button[data-key="enemies"]');
    await page.click('.s1m .bar button.icon');

    // Esc returns, the game runs on
    t0 = Date.now();
    await page.keyboard.press('Escape');
    await waitFor(() => page.evaluate(() => !window.__s123Map), 3000, 20);
    check(await page.evaluate(() => !document.querySelector('.s1m')), 'Esc closes the map');
    await sleep(500);
    results.gameFpsAfter = await gameFps(3000);
    console.log('game fps after: ' + results.gameFpsAfter);
    check(results.gameFpsAfter >= results.gameFpsBefore - 3, `the game runs at the same speed after the map (${results.gameFpsBefore} -> ${results.gameFpsAfter})`);

    // run on, the page button opens it again: the marker moved
    await page.focus('#canvas');
    await page.keyboard.down('ArrowRight'); await sleep(+(process.env.MOVE_MS || 2500)); await page.keyboard.up('ArrowRight');
    await sleep(300);
    const x1 = await info(12);
    await page.click('#mapbtn');
    check(await waitFor(() => page.evaluate(() => !!(window.__s123Map && window.__s123Map.info)), 5000, 20) >= 0, 'the Map button opens the map');
    const p2 = await page.evaluate(() => window.__s123Map.info.player);
    console.log(`player before ${p.info.player.x},${p.info.player.y} now ${p2.x},${p2.y} (game ${x1})`);
    check(p2.x !== p.info.player.x || p2.y !== p.info.player.y, 'the player marker moves with the player');
    check(Math.abs(p2.x - x1) <= 8, `... to where the game has him now (${p2.x} vs ${x1})`);
    await sleep(2500);
    await shotPage('map-reopened');
    await page.click('#s1m-close');
    await waitFor(() => page.evaluate(() => !window.__s123Map), 3000, 20);

    // gamepad: Back opens, B closes
    await sleep(500);
    await padButton(8, 1); await sleep(150); await padButton(8, 0);
    const padOpen = await waitFor(() => page.evaluate(() => !!window.__s123Map), 3000, 20);
    check(padOpen >= 0, 'the gamepad Back button opens the map');
    if (padOpen >= 0) {
      await sleep(800);
      await padButton(1, 1); await sleep(150); await padButton(1, 0);
      check(await waitFor(() => page.evaluate(() => !window.__s123Map), 3000, 20) >= 0, 'gamepad B closes it');
    }
    results.resumedFrames = await gameFps(1000);
    check(results.resumedFrames > 30, 'the game runs after the gamepad close');
  }

  if (MODE === 'standalone') {
    await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
    await page.waitForFunction('window.__map && window.__map.perf && window.__map.perf.capture !== undefined', { timeout: 120000 });
    const acts = await page.evaluate(() => window.__mapActs());
    const pick = process.env.ACTS ? process.env.ACTS.split(/\s+/).filter(Boolean).map(Number) : acts.map((a) => a.pos);
    results.acts = [];
    for (const pos of pick) {
      const a = acts.find((x) => x.pos === pos);
      if (!a) continue;
      if (pos !== acts[0].pos || results.acts.length) {
        await page.evaluate((p) => window.__mapShow(p), pos);
      }
      const ok = await waitFor(() => page.evaluate((p) => window.__map && window.__map.info && window.__map.info.pos === p && window.__map.perf.capture !== undefined, pos), 60000, 100);
      // whole act in view
      await page.evaluate(() => { const v = window.__map; const f = v.fg; v.cam.z = Math.min(innerWidth / f.w, (innerHeight - 60) / f.h); v.cam.x = 0; v.cam.y = -60 / v.cam.z; v.scheduleDraw(); });
      await sleep(2500);
      const r = await page.evaluate(() => { const v = window.__map; return { title: v.titleEl.textContent, w: v.fg.w, h: v.fg.h, objects: v.info.objects.length, shown: v.objects.length, stamps: v.perf.stamps, load: Math.round(v.perf.load), capture: Math.round(v.perf.capture), water: v.info.water }; });
      r.pos = pos;
      results.acts.push(r);
      console.log(`act ${pos} ${ok >= 0 ? 'ok' : 'TIMEOUT'}: ${JSON.stringify(r)}`);
      check(ok >= 0 && r.stamps > 3, `${r.title}: loaded, objects drawn`);
      await shotPage(`act-${String(pos).padStart(2, '0')}`);
    }
  }

  fs.writeFileSync(`${out}/results.json`, JSON.stringify(results, null, 1));
  fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n');
  const real = errors.filter((e) => !/favicon/.test(e));
  console.log(real.length ? 'ERRORS:\n' + real.join('\n') : 'no console errors');
  await browser.close();
  process.exit(real.length ? 1 : 0);
})().catch((e) => { console.error(e); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(2); });
