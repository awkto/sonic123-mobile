// SPDX-License-Identifier: MIT
// Every screen of the five games, and the rest of a run: a level start, both maps, restart, picture shapes and filters, a gamepad, the
// original title, deleting a slot, missing data. Screenshots at SIZE (default 1280x720).
// CHROME=<chrome> NODE_PATH=<puppeteer-core> node test/screens-test.js http://localhost:8700/ <folder for screenshots> [screens|run]
'use strict';
const pt = require('puppeteer-core'), fs = require('fs');
const [url, out, part] = process.argv.slice(2), [W, H] = (process.env.SIZE || '1280x720').split('x').map(Number), GAME = process.env.GAME || 's1';
fs.mkdirSync(out, { recursive: true });
let bad = 0;
const ok = (c, w) => { console.log((c ? 'PASS ' : 'FAIL ') + w); if (!c) bad++; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
setTimeout(() => { console.log('WATCHDOG'); process.exit(3); }, 170000);
(async () => {
  const b = await pt.launch({ executablePath: process.env.CHROME, headless: true, args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--mute-audio'] });
  const p = await b.newPage(), errs = [], lost = new Set();
  await p.setViewport({ width: W, height: H });
  p.on('console', (m) => { if (m.type() === 'error' && !/404/.test(m.text())) errs.push(m.text()); });
  p.on('pageerror', (e) => errs.push('page: ' + e.message));
  p.on('response', (r) => { if (r.status() === 404) lost.add(new URL(r.url()).pathname); });
  await p.evaluateOnNewDocument(() => { // a gamepad the test holds
    window.__pad = null;
    navigator.getGamepads = () => [window.__pad];
    window.__press = (l) => { window.__pad = l && { index: 0, id: 'test', connected: true, mapping: 'standard', timestamp: performance.now(), axes: [0, 0, 0, 0], buttons: Array.from({ length: 17 }, (_, i) => ({ pressed: l.includes(i), touched: l.includes(i), value: l.includes(i) ? 1 : 0 })) }; };
  });
  const shot = (n) => p.screenshot({ path: `${out}/${n}-${H}.png` });
  const scr = () => p.evaluate(() => window.Desktop && Desktop.shell && Desktop.shell.state.scr);
  const until = async (f, ms, w) => { const t = Date.now(); while (Date.now() - t < ms) { if (await f()) return true; await sleep(100); } ok(false, 'in time: ' + w); return false; };
  const run = (f, ...a) => p.evaluate(new Function('f', 'a', 'return Desktop.shell.run() && Desktop.shell.run().run ? (0, eval)("(" + f + ")")(Desktop.shell.run().run, ...a) : null'), String(f), a);
  const st = () => run((r) => r.state());
  const click = (sel) => p.evaluate((s) => { const e = document.querySelector(s); if (!e) throw new Error('no ' + s); e.click(); }, sel);
  const open = async (h) => { await p.goto('about:blank'); await p.goto(url + '#' + h); await until(scr, 20000, 'shell'); await sleep(500); };
  const playing = async () => { await until(async () => (await scr()) === 'play', 60000, 'game starts'); };
  const level = () => until(async () => { const s = await st(); return s && s.inLevel; }, 20000, 'in a level');

  if (part !== 'run') {
    for (const g of ['s1', 's2', 'cd', 's3k', 'mania']) {
      for (const s of ['home', 'saves', 'levels', 'options', 'controls']) {
        await open(g + '/' + s); await shot(`${g}-${s}`);
        const over = await p.evaluate(() => [document.documentElement.scrollWidth - innerWidth, document.documentElement.scrollHeight - innerHeight, ...[...document.querySelectorAll('.btn,.seg button,.gtabs button,.opt .nm')].filter((e) => e.scrollWidth > e.clientWidth + 2 && getComputedStyle(e).display !== 'inline').map((e) => e.textContent)]);
        if (over[0] > 0 || over[1] > 0 || over.length > 2) ok(false, `${g} ${s} fits ` + JSON.stringify(over));
      }
    }
    await open('s1/setup'); await shot('setup');
    await p.goto('about:blank'); await p.goto(url + '?data=nothing/#s1/home'); await until(scr, 20000, 'shell'); await sleep(400); await shot('nodata');
    ok(await p.evaluate(() => /missing/.test(document.querySelector('.main').textContent)), 'a missing game file is said');
    console.log('404: ' + [...lost].join(' '));
  }
  if (part !== 'screens') {
    const z = GAME === 's1' ? 1 : 1, px = () => run((r) => r.module._s123_info(12));
    await open(GAME + '/levels'); await click(`[data-z="${z}"][data-act="2"]`); await click('[data-play]'); await playing(); await level(); await sleep(6500);
    const s = await st(); ok(s.act === 2 && s.zone === (GAME === 's1' ? 'mz' : 'cpz'), 'starts Level select\'s act: ' + s.zone + s.act); await shot(GAME + '-r-level');
    const box = () => p.evaluate(() => { const c = document.querySelector('iframe').contentDocument.querySelector('canvas').getBoundingClientRect(); return [Math.round(c.width), Math.round(c.height), +(c.width / c.height).toFixed(2)]; });
    for (const v of [1, 2, 0]) { await p.keyboard.press('Escape'); await sleep(200); await p.evaluate((v) => document.querySelector(`[data-set="all|zoom"][data-v="${v}"]`).click(), v); await p.keyboard.press('Escape'); await sleep(500); await shot(GAME + '-r-zoom' + v); }
    // the gamepad: right on the pad, A jumps, Start pauses, B resumes
    const x0 = await px(); await p.evaluate(() => __press([15])); await sleep(900); await p.evaluate(() => __press([])); ok((await px()) > x0 + 10, 'gamepad: right');
    const y0 = await run((r) => r.module._s123_info(13)); await p.evaluate(() => __press([0])); await sleep(250); const y1 = await run((r) => r.module._s123_info(13)); await p.evaluate(() => __press([])); ok(y1 < y0 - 8, `gamepad: A jumps (${y0} ${y1})`);
    await sleep(700); await p.evaluate(() => __press([9])); await sleep(200); await p.evaluate(() => __press([])); ok(await until(async () => (await scr()) === 'pause', 2000, 'pause'), 'gamepad: Start pauses');
    await p.evaluate(() => __press([1])); await sleep(200); await p.evaluate(() => __press([])); ok((await scr()) === 'play', 'gamepad: B resumes');
    // the level map from the pause menu, closed with Escape
    await p.keyboard.press('Escape'); await sleep(300); await click('[data-run=map]'); ok(await until(async () => (await st()).mapOpen, 8000, 'map'), 'the map opens'); await sleep(1200); await shot(GAME + '-r-map');
    const fr = p.frames().find((f) => f !== p.mainFrame()); await fr.evaluate(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true })));
    ok(await until(async () => (await scr()) === 'pause' && p.evaluate(() => !!document.querySelector('[data-run=restart]')), 4000, 'map closes'), 'Escape closes it, back in the pause menu');
    await click('[data-run=restart]'); await sleep(2500); await level(); ok(Math.abs((await px()) - x0) < 40, 'restart act'); await run((r) => r.set('filter', 'crt'));
    await p.keyboard.press('Escape'); await sleep(200); await click('[data-run=saves]'); await until(async () => (await scr()) === 'levels', 8000, 'back in Level select');
    // the map of an act that is not being played
    await click('[data-map]'); await until(async () => (await st() || {}).mapOpen, 40000, 'browse map'); await sleep(1500); await shot(GAME + '-r-browse');
    const f2 = p.frames().find((f) => f !== p.mainFrame()); await f2.evaluate(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true }))).catch(() => {}); // (the frame goes away)
    ok(await until(async () => (await scr()) === 'levels', 5000, 'closed'), 'the map without playing opens and closes');
    // picture shapes
    for (const [i, v, want] of [[0, '43', 4 / 3], [1, '169', 16 / 9], [2, 'fill', W / H]]) {
      await open(GAME + '/options'); await click(`[data-set="all|shape"][data-v="${i}"]`); await sleep(400); await open(GAME + '/saves/-1'); await p.keyboard.press('Enter'); await playing(); await level(); await sleep(1500);
      const c = await box(); await shot(GAME + '-r-' + v); ok(Math.abs(c[2] - want) < .06, `picture shape ${v}: ${c}`);
      await p.keyboard.press('Escape'); await sleep(200); await click('[data-run=saves]'); await until(async () => (await scr()) === 'saves', 8000, 'saves');
    }
    // the CRT filter from the options, then a new game deleted again
    await open(GAME + '/options'); await click('[data-set="all|filter"][data-v="2"]'); await click(`[data-set="${GAME}|original"][data-v="1"]`); await sleep(400);
    await open(GAME + '/home'); await p.keyboard.press('Enter'); await playing(); await sleep(6000); await shot(GAME + '-r-original'); await p.keyboard.press('Escape'); await sleep(200); ok((await scr()) === 'pause', 'original title pauses'); await click('[data-run=home]'); await until(async () => (await scr()) === 'home', 8000, 'home');
    await open(GAME + '/saves/1'); await p.keyboard.press('Enter'); await playing(); await level(); await sleep(500); await shot(GAME + '-r-crt'); await p.keyboard.press('Escape'); await sleep(200); await click('[data-run=saves]'); await until(async () => (await scr()) === 'saves', 8000, 'saves');
    ok(await p.evaluate(() => !document.querySelectorAll('.slot')[1].classList.contains('empty')), 'slot 2 is used'); await click('[data-del="1"]'); await sleep(200); await shot(GAME + '-r-delete'); await click('[data-del="2"]'); await sleep(500);
    ok(await p.evaluate(() => document.querySelectorAll('.slot')[1].classList.contains('empty')), 'slot 2 is deleted');
  }
  ok(!errs.length, 'no errors ' + errs.join(' | '));
  await b.close(); console.log(bad ? bad + ' FAILED' : 'all good'); process.exit(bad ? 1 : 0);
})().catch((e) => { console.log('ERROR ' + e.stack); process.exit(2); });
