// SPDX-License-Identifier: MIT
// Headless Chrome check of the gameplay options of the S3&K web page's corner menu (#121): every control changes the engine's state,
// survives a reload, and the zoom goes back to 1x at a boss while "Allow zoom out in boss fights" is off.
//   AIR_TEST=$PWD/tests/air-web-options-test.mjs AIR_SHOTS=out/web-options tools/air/web-serve-test.sh '?stage=mgz1&char=sonictails&remaster=0'
// The level must be Marble Garden 1: the last step carries the player to its boss by the debug entry points.
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';

const [url, shots, chrome] = process.argv.slice(2);
fs.mkdirSync(shots, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
setTimeout(() => { console.log('WATCHDOG: timeout'); process.exit(2); }, 12 * 60 * 1000);
const browser = await puppeteer.launch({
  executablePath: chrome, headless: 'new', protocolTimeout: 10 * 60 * 1000, defaultViewport: { width: 1280, height: 720 },
  args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
         '--autoplay-policy=no-user-gesture-required', '--window-size=1280,720'],
});
const page = await browser.newPage();
const errors = [];
page.on('console', (m) => { if (m.type() === 'error') errors.push('[console] ' + m.text()); if (/sonic123/.test(m.text())) console.log('  ' + m.text().slice(0, 200)); });
page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
const check = (ok, what) => { console.log((ok ? 'PASS ' : 'FAIL ') + what); if (!ok) errors.push('[check] ' + what); };
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

const start = async () => {
  await page.goto(url, { waitUntil: 'load' });
  // in a level that runs, for a few seconds (the engine applies the zoom a second after the level start)
  await page.waitForFunction(() => window.Module && Module._sonic123_getState && (Module._sonic123_getState() & 4), { timeout: 5 * 60 * 1000, polling: 500 });
  await sleep(6000);
  await page.evaluate(() => { if (!document.getElementById('qs').classList.contains('open')) document.querySelector('#qs > button').click(); });
  await sleep(1500);
};
const engine = () => page.evaluate(() => ({ zoom: Module._sonic123_getZoom(), bosszoom: Module._sonic123_getBossZoom(), options: Module._sonic123_getOptions(),
  music: Module._sonic123_getMusicVolume(), sfx: Module._sonic123_getSoundVolume(), jump: Module._sonic123_getJumpVolume() }));
const controls = () => page.evaluate(() => { const f = document.querySelector('#qs form').elements;
  return ['zoom', 'bosszoom', 'flightassist', 'flightcancel', 'musicvol', 'sfxvol', 'jumpvol'].map((n) => f[n].value).join(); });
const set = (name, v) => page.evaluate((name, v) => {
  const e = document.querySelector('#qs form').elements[name]; e.value = String(v);
  e.dispatchEvent(new Event('input', { bubbles: true })); e.dispatchEvent(new Event('change', { bubbles: true }));
}, name, v);
const height = () => page.evaluate(() => Module._sonic123_debugInfo(13));

await start();
const def = await engine();
console.log('defaults: ' + JSON.stringify(def));
// options: bit 0 no flight assist, bit 1 flight cancel (on: A.I.R. always had it)
check(same(def, { zoom: 100, bosszoom: 0, options: 2, music: 80, sfx: 80, jump: 100 }), 'the defaults of the app');
check(await controls() === '0,0,1,1,100,100,100', 'the menu shows them: ' + await controls());
await page.screenshot({ path: `${shots}/options-default.png` });

const want = { zoom: 125, bosszoom: 1, options: 1, music: 40, sfx: 60, jump: 20 };
for (const [n, v] of [['zoom', 1], ['bosszoom', 1], ['flightassist', 0], ['flightcancel', 0], ['musicvol', 50], ['sfxvol', 75], ['jumpvol', 20]]) await set(n, v);
await sleep(5000);		// (the engine writes its settings a second after a change, then the browser's storage is synced)
const live = await engine();
console.log('changed live: ' + JSON.stringify(live));
check(same(live, want), 'every option reaches the running game');
check(await height() === 280, 'zoom Out 1 renders 280 lines');
await page.screenshot({ path: `${shots}/options-changed.png` });

await start();
const again = await engine();
console.log('after a reload: ' + JSON.stringify(again));
check(same(again, want), 'every option is kept over a reload');
check(await controls() === '1,1,0,0,50,75,20', 'the menu shows them: ' + await controls());

for (const allow of [0, 1]) {
  await set('bosszoom', allow);
  await sleep(500);
  if (allow) await start();
  // restart in front of the boss, held in the air there; then carry the player to it, 8 pixels a frame, and hold him there
  await page.evaluate(() => {
    document.querySelector('#qs > button').click();
    Module._sonic123_debugWarp(0x29b0, 0x0e40);
    let x = 0x29b0;
    window.__go = false;
    setTimeout(() => {
      window.__carry = setInterval(() => {
        if (window.__go) x = Math.min(x + 8, 0x2f00);
        Module._sonic123_debugPoke(0xb010, 2, x); Module._sonic123_debugPoke(0xb014, 2, 0x0e40);
        for (const a of [0xb018, 0xb01a, 0xb01c]) Module._sonic123_debugPoke(a, 2, 0);
        Module._sonic123_debugPoke(0xb034, 1, 0x78);		// invulnerable, as after a hit
      }, 16);
    }, 2500);
  });
  await sleep(1800);
  await page.screenshot({ path: `${shots}/title-card-allow${allow}.png` });
  await sleep(6000);
  const far = await height();
  await page.screenshot({ path: `${shots}/before-boss-allow${allow}.png` });
  await page.evaluate(() => { window.__go = true; });
  await sleep(12000);
  await page.evaluate(() => clearInterval(window.__carry));
  await page.screenshot({ path: `${shots}/boss-allow${allow}.png` });
  const st = await page.evaluate(() => Module._sonic123_getState()), h = await height();
  console.log(`boss, zoom allowed ${allow}: before ${far} lines, at the boss ${h}, state ${st.toString(16)}`);
  check(far === 280, 'zoomed out before the boss');
  check((st & 0x20) !== 0 && (st & 0x40) === (allow ? 0 : 0x40), 'the boss latch is on' + (allow ? ', the view is not held' : ', the view is held'));
  check(h === (allow ? 280 : 224), allow ? 'allowed: the boss is shown zoomed out' : 'off: the boss is shown at 1x');
}

console.log('ERRORS: ' + (errors.length ? '\n' + errors.join('\n') : 'none'));
await browser.close();
process.exit(errors.length ? 1 : 0);
