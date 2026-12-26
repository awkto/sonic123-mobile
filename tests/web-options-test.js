// SPDX-License-Identifier: MIT
// Headless Chrome check of the gameplay options of the S1/S2 web page (#121): every control changes the engine's state, survives a
// reload, and the zoom goes back to the default view near a boss while "Allow zoom out in boss fights" is off.
// usage: WEB_TEST=web-options-test.js tools/web-test.sh <s1|s2> <path/to/Data.rsdk> <outdir> 0 "stage=GHZ3" (S2: "stage=EHZ2&player=st")
//   The stage must have a boss; the last step reloads it with s123walk= (S123Features.cpp) to its boss object.
'use strict';
const fs = require('fs');
const puppeteer = require('puppeteer');
const [url, out] = process.argv.slice(2);
fs.mkdirSync(out, { recursive: true });
const errors = [], log = [];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
setTimeout(() => { console.log('WATCHDOG: timed out'); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(3); }, 400 * 1000);
const check = (ok, what) => { console.log((ok ? 'PASS ' : 'FAIL ') + what); if (!ok) errors.push('[check] ' + what); };

(async () => {
  const browser = await puppeteer.launch({
    headless: 'new',
    args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--window-size=1100,1000',
           '--autoplay-policy=no-user-gesture-required'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1100, height: 1000 });
  page.on('console', (m) => { log.push('[' + m.type() + '] ' + m.text()); if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  const s1 = /game=s1/.test(url);

  const start = async (u) => {
    await page.goto(u, { waitUntil: 'domcontentloaded', timeout: 60000 });
    await page.waitForFunction('window.__s123Ready === true', { timeout: 90000 });
    await page.evaluate(() => document.getElementById('play').click());
    await page.waitForFunction(() => Module._s123_info(4) === 1 && Module._s123_info(11) === 1 && Module._s123_info(1) > 200, { timeout: 90000 });
    await sleep(1500);
  };
  const engine = () => page.evaluate((s1) => ({
    zoom: (Module._s123_state() >> 8) & 15, bosszoom: Module._s123_boss_zoom(), flightcancel: Module._s123_flight_cancel(),
    noassist: Module._s123_no_flight_assist(), jumpvol: Module._s123_jump_volume(), music: Module._s123_music_volume(),
    sfx: Module._s123_sfx_volume(), spindash: s1 ? Module._s123_sidekick_info(26) : 1 }), s1);
  // as a player does: pick the value, input + change events
  const set = (id, v) => page.evaluate((id, v) => {
    const e = document.getElementById(id); e.value = String(v);
    e.dispatchEvent(new Event('input', { bubbles: true })); e.dispatchEvent(new Event('change', { bubbles: true }));
  }, id, v);
  const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

  await start(url);
  const def = await engine();
  console.log('defaults: ' + JSON.stringify(def));
  check(same(def, { zoom: 0, bosszoom: 0, flightcancel: 0, noassist: 0, jumpvol: 100, music: 100, sfx: 100, spindash: 1 }), 'the defaults of the app');
  await page.screenshot({ path: `${out}/options-default.png` });
  check(await page.evaluate((s1) => (document.getElementById('spindash').offsetParent !== null) === s1
        && (document.getElementById('flightassist').offsetParent !== null) === !s1, s1),
        'only the options this game has are shown');

  const want = { zoom: 2, bosszoom: 1, flightcancel: 1, noassist: s1 ? 0 : 1, jumpvol: 20, music: 40, sfx: 65, spindash: s1 ? 0 : 1 };
  await set('zoom', 2); await set('bosszoom', 1); await set('flightcancel', 1); await set('jumpvol', 20); await set('musicvol', 40); await set('sfxvol', 65);
  if (s1) await set('spindash', 0); else await set('flightassist', 0);
  await sleep(1000);
  const live = await engine();
  console.log('changed live: ' + JSON.stringify(live));
  check(same(live, want), 'every option reaches the running game');

  await start(url);
  await sleep(1500);
  const again = await engine();
  console.log('after a reload: ' + JSON.stringify(again));
  check(same(again, want), 'every option is kept over a reload');
  await page.screenshot({ path: `${out}/options-changed.png` });
  check(await page.evaluate(() => ['zoom', 'bosszoom', 'flightcancel', 'jumpvol', 'musicvol', 'sfxvol'].map((i) => document.getElementById(i).value).join() === '2,1,1,20,40,65'),
        'the page shows the stored values');

  // the boss: walked to twice at zoom 2, with the option off (the view goes to 240 lines) and on (it stays at 360)
  const boss = process.env.BOSS || 's123walk=Eggman:-1600:-60:0:12';
  for (const allow of [0, 1]) {
    await set('bosszoom', allow);
    await start(url + '&arg=' + encodeURIComponent(boss));
    let far = 0;
    const t0 = Date.now();
    while (Date.now() - t0 < 30000 && !((await page.evaluate(() => Module._s123_state())) & (1 << 17))) { far = Math.max(far, await page.evaluate(() => Module._s123_info(9))); await sleep(30); }
    await sleep(10000); // the walk goes on to the boss
    const at = await page.evaluate(() => ({ h: Module._s123_info(9), state: Module._s123_state(), select: document.getElementById('zoom').value,
                                            held: document.getElementById('zoom').className }));
    console.log(`boss, zoom allowed ${allow}: before ${far} lines, at the boss ${JSON.stringify(at)}`);
    await page.screenshot({ path: `${out}/boss-allow${allow}.png` });
    check(at.state & (1 << 17), 'the boss was reached');
    check(at.h === (allow ? 360 : 240), allow ? 'allowed: the boss is shown zoomed out' : 'off: the boss is shown at 1x');
    check(at.select === '2' && (at.held === 'held') === !allow, 'the zoom choice is kept' + (allow ? '' : ' and marked as held'));
  }

  fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n');
  const real = errors.filter((e) => !/AudioContext|autoplay/i.test(e));
  console.log('ERRORS: ' + (real.length ? '\n' + real.join('\n') : 'none'));
  await browser.close();
  process.exit(real.length ? 1 : 0);
})().catch((e) => { console.log('HARNESS ERROR: ' + e.message); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(2); });
