// SPDX-License-Identifier: MIT
// Headless Chrome checks of the gameplay features of the S1/S2 web build (#6 fast-forward, #7 zoom out, #8 skip the act end).
// usage: FEATURE=ff|zoom|skip|actend node tests/web-features-test.js <url> <outdir>
//   (tools/web-test.sh runs it with WEB_TEST=web-features-test.js and serves dist-web/ with the game data)
//   ff      quick-started stage: engine steps per shown frame at normal speed, Tab held, F toggle, the page's hold button, 4x
//   zoom    screen size, object activation range and screenshots at zoom 0 / 1 / 2 (V key and the page's select), pause while
//           zoomed. Objects beyond the unzoomed range are only checked where the zoomed range reaches some: start it in a
//           stage that has objects there (stage=GHZ2 for S1, CPZ1 for S2; GHZ 1's start has none, #25)
//   skip    the URL warps the player to an act end (arg=s123warp=...); presses Start (SKIP_KEY) once it is reached (or
//           waits for the automatic skip); reports how long the act end took and score / lives / continues before / after
//   actend  same as skip without pressing anything (baseline with skip=0: the score must match the skipped run)
// The engine's probe Module._s123_info(n) (S123Features.cpp) reports steps, frames, score, lives, stage, zoom, ...
'use strict';
const fs = require('fs');
const puppeteer = require('puppeteer');
const [url, out] = process.argv.slice(2);
const FEATURE = process.env.FEATURE || 'ff';
fs.mkdirSync(out, { recursive: true });
const errors = [], log = [], results = {};
setTimeout(() => { console.log('WATCHDOG: timed out'); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(3); }, 240 * 1000);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const INFO = { steps: 0, shown: 1, score: 2, lives: 3, list: 4, pos: 5, skipping: 6, zoom: 7, w: 8, h: 9, continues: 10,
               stageMode: 11, x: 12, y: 13, active: 14, gameMode: 15, beyond: 16, inBand: 17, borderX2: 18, borderY2: 19 };

(async () => {
  const browser = await puppeteer.launch({
    headless: 'new',
    args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--window-size=1100,900',
           '--autoplay-policy=no-user-gesture-required'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1100, height: 900 });
  page.on('console', (m) => { log.push('[' + m.type() + '] ' + m.text()); if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForFunction('window.__s123Ready === true', { timeout: 90000 });
  await page.click('#play');
  const canvas = await page.$('#canvas');
  const info = (k) => page.evaluate((n) => Module._s123_info(n), INFO[k]);
  const infos = async () => { const o = {}; for (const k of Object.keys(INFO)) o[k] = await info(k); return o; };
  const shot = (name) => canvas.screenshot({ path: `${out}/${name}.png` });
  const check = (ok, what) => { console.log((ok ? 'PASS ' : 'FAIL ') + what); if (!ok) errors.push('[check] ' + what); };
  const tap = async (key, ms = 120) => { await page.keyboard.down(key); await sleep(ms); await page.keyboard.up(key); };
  // engine steps per shown frame over `ms` (the window is not frame-aligned: allow a frame of slack in the checks)
  const rate = async (ms) => {
    const s0 = await info('steps'), f0 = await info('shown');
    await sleep(ms);
    const s1 = await info('steps'), f1 = await info('shown');
    return { ratio: +((s1 - s0) / Math.max(1, f1 - f0)).toFixed(2), fps: +((f1 - f0) * 1000 / ms).toFixed(1) };
  };
  const waitFor = async (fn, ms, step = 100) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { if (await fn()) return Date.now() - t0; await sleep(step); } return -1; };

  // quick start: in the stage, title card over (START_WAIT ms after Play)
  await sleep(+(process.env.START_WAIT || 7000));

  if (FEATURE === 'ff') {
    const r1 = await rate(2000);
    console.log('normal: ' + JSON.stringify(r1));
    check(r1.ratio < 1.1, 'normal speed runs 1 step per frame');
    await page.keyboard.down('Tab');
    await sleep(300);
    const r2 = await rate(2000);
    await shot('ff-held');
    await page.keyboard.up('Tab');
    console.log('Tab held (3x): ' + JSON.stringify(r2));
    check(r2.ratio > 2.8 && r2.ratio < 3.1, 'Tab held runs 3 steps per frame');
    await sleep(300);
    const r3 = await rate(1000);
    check(r3.ratio < 1.1, 'Tab released: back to 1');
    await tap('f');
    await sleep(300);
    const r4 = await rate(2000);
    const st = await page.evaluate(() => Module._s123_state());
    const cls = await page.$eval('#ff-hold', (b) => b.className);
    console.log('F toggle: ' + JSON.stringify(r4) + ' state ' + st + ' button ' + cls);
    check(r4.ratio > 2.8 && (st & 2) && /toggled/.test(cls), 'F toggles fast-forward on (the hold button shows it)');
    await tap('f');
    await sleep(300);
    const r5 = await rate(1000);
    check(r5.ratio < 1.1, 'F again turns it off');
    check(!(await page.$('#ff-toggle')), 'no page toggle button (#34: the page button only holds)');
    await page.select('#ff-speed', '4');
    const btn = await page.$('#ff-hold');
    const box = await btn.boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await sleep(300);
    const r6 = await rate(2000);
    await page.mouse.up();
    console.log('page hold button at 4x: ' + JSON.stringify(r6));
    check(r6.ratio > 3.7 && r6.ratio < 4.1, 'the page hold button at 4x runs 4 steps per frame');
    await sleep(300);
    check((await rate(1000)).ratio < 1.1, 'hold button released: back to 1');
    results.ff = { normal: r1, tab3x: r2, toggle3x: r4, hold4x: r6 };
  }

  if (FEATURE === 'zoom') {
    const z = {};
    for (let lvl = 0; lvl < 3; lvl++) {
      if (lvl) { await tap('v'); await sleep(600); }
      const i = await infos();
      z[lvl] = { zoom: i.zoom, w: i.w, h: i.h, active: i.active, beyond: i.beyond, inBand: i.inBand, borderX2: i.borderX2,
                 borderY2: i.borderY2, select: await page.$eval('#zoom', (s) => s.value) };
      await shot(`zoom-${lvl}`);
      console.log(`zoom ${lvl}: ` + JSON.stringify(z[lvl]));
    }
    check(z[0].h === 240 && z[1].h === 300 && z[2].h === 360, 'V cycles the screen height 240 -> 300 -> 360');
    check(z[2].w === Math.round(z[0].w * 1.5 / 2) * 2, 'the width grows by the same factor');
    check(z[1].select === '1' && z[2].select === '2', 'the page select follows the V key');
    check([0, 1, 2].every((l) => z[l].borderX2 === z[l].w + 0x80 && z[l].borderY2 === z[l].h + 0x100),
          'the object activation range follows the screen (' + [0, 1, 2].map((l) => z[l].borderX2 + 'x' + z[l].borderY2).join(' -> ') + ')');
    // inBand: objects (active or not) between the unzoomed and the zoomed range; they must all be active. The two values
    // are read one after the other, an object may cross the edge in between: allow one.
    if (z[2].inBand > 0)
      check(z[2].beyond > z[0].beyond && z[2].beyond >= z[2].inBand - 1,
            'zoomed out, objects beyond the normal activation range are active (' + z[0].beyond + ' -> ' + z[2].beyond + ' of ' + z[2].inBand + ')');
    else
      console.log('SKIP zoomed out, objects beyond the normal activation range are active: no objects in that band here (S1: stage=GHZ2, S2: stage=CPZ1)');
    await tap('Enter');
    await sleep(1500);
    await shot('zoom-2-paused');
    const paused = await infos();
    check(paused.gameMode === 5 && paused.zoom === 2, 'paused while zoomed: still zoomed');
    await tap('Enter');
    await sleep(1500);
    await page.keyboard.down('Shift'); await tap('v'); await page.keyboard.up('Shift');
    await sleep(600);
    const back = await infos();
    console.log('after Shift+V: ' + JSON.stringify({ zoom: back.zoom, h: back.h, gameMode: back.gameMode }));
    check(back.zoom === 1 && back.h === 300, 'Shift+V goes back a level');
    await page.select('#zoom', '0');
    await sleep(600);
    check((await info('h')) === 240, 'the page select sets the level');
    results.zoom = z;
  }

  if (FEATURE === 'skip' || FEATURE === 'actend') {
    // wait until the act end has started (the player passed the post / opened the capsule: the timer stops)
    const before = await infos();
    const stage0 = before.pos, list0 = before.list;
    console.log('before: ' + JSON.stringify(before));
    await shot('actend-0');
    const t0 = Date.now();
    if (FEATURE === 'skip' && process.env.SKIP_KEY) {
      // wait until the engine reports a skippable act end (S123_STATE_SKIPPABLE), then a little more
      const w = await waitFor(async () => (await page.evaluate(() => Module._s123_state())) & 8, 30000, 50);
      check(w >= 0, 'the act end became skippable');
      await sleep(+(process.env.SKIP_DELAY || 300));
      await shot('actend-1-before-press');
      await tap(process.env.SKIP_KEY);
    }
    let n = 0;
    const took = await waitFor(async () => {
      if (++n % 10 === 0) await shot(`actend-t${String(n / 10).padStart(2, '0')}`);
      const i = await infos();
      return i.pos !== stage0 || i.list !== list0;
    }, +(process.env.MAX_WAIT || 60000), 100);
    await sleep(500);
    const after = await infos();
    await shot('actend-next');
    console.log('after: ' + JSON.stringify(after));
    console.log(`act end took ${took < 0 ? 'more than the limit' : ((Date.now() - t0) / 1000).toFixed(1) + ' s'}`);
    results.actend = { seconds: (Date.now() - t0) / 1000, before, after };
    check(took >= 0, 'the next stage loaded');
    check(after.gameMode === 1, 'not paused by the Start press');
    if (process.env.EXPECT_SCORE) check(after.score === +process.env.EXPECT_SCORE, 'score ' + after.score + ' = ' + process.env.EXPECT_SCORE);
    if (process.env.EXPECT_LIVES) check(after.lives === +process.env.EXPECT_LIVES, 'lives ' + after.lives + ' = ' + process.env.EXPECT_LIVES);
    if (process.env.MAX_SECONDS) check(results.actend.seconds <= +process.env.MAX_SECONDS, 'took at most ' + process.env.MAX_SECONDS + ' s');
  }

  fs.writeFileSync(`${out}/results.json`, JSON.stringify(results, null, 1));
  fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n');
  const real = errors.filter((e) => !/AudioContext|autoplay/i.test(e));
  console.log('ERRORS: ' + (real.length ? '\n' + real.join('\n') : 'none'));
  await browser.close();
  process.exit(real.length ? 1 : 0);
})().catch((e) => { console.log('HARNESS ERROR: ' + e.message); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(2); });
