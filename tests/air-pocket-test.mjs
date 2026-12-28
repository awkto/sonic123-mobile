// SPDX-License-Identifier: MIT
// Headless Chrome check of the pocket shield on the S3&K web page: the setting reaches the engine and survives a reload, the button is
// there only while it is on, a second shield moves the first into the pocket, the button and the C key swap them.
//   AIR_TEST=$PWD/tests/air-pocket-test.mjs AIR_SHOTS=out/pocket tools/air/web-serve-test.sh '?stage=mgz1&char=sonic&remaster=0'
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';

const [url, shots, chrome] = process.argv.slice(2);
fs.mkdirSync(shots, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
setTimeout(() => { console.log('WATCHDOG: timeout'); process.exit(2); }, 6 * 60 * 1000);
const browser = await puppeteer.launch({
  executablePath: chrome, headless: 'new', protocolTimeout: 5 * 60 * 1000, defaultViewport: { width: 1280, height: 720 },
  args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
         '--autoplay-policy=no-user-gesture-required', '--window-size=1280,720'],
});
const page = await browser.newPage();
const errors = [];
page.on('console', (m) => { if (m.type() === 'error') errors.push('[console] ' + m.text()); });
page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
const check = (ok, what) => { console.log((ok ? 'PASS ' : 'FAIL ') + what); if (!ok) errors.push('[check] ' + what); };
const start = async () => {
  await page.goto(url, { waitUntil: 'load' });
  await page.waitForFunction(() => window.Module && Module._sonic123_getState && (Module._sonic123_getState() & 4), { timeout: 4 * 60 * 1000, polling: 500 });
  await sleep(4000);
};
// player 1's shield bits (status 2 at +0x2b): 1 any, 0x10 fire, 0x20 lightning, 0x40 bubble
const look = () => page.evaluate(() => { const b = document.querySelector('#qs > button.s123pocket');
  return { mode: Module._sonic123_getPocket(), held: Module._sonic123_pocketHeld(), worn: Module._sonic123_debugPeek(0xb02b, 1) & 0x71,
    state: Module._sonic123_getState() & 0x84, shown: !b.hidden, empty: b.classList.contains('empty'), text: b.textContent }; });
const mode = (v) => page.evaluate((v) => { const e = document.querySelector('#qs form').elements.pocket; e.value = v; e.dispatchEvent(new Event('change')); }, String(v));
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

await start();
let s = await look(); console.log(JSON.stringify(s));
check(s.mode === 0 && !s.shown && !(s.state & 0x80), 'off by default, no button');
await mode(1); await sleep(700);
s = await look(); console.log(JSON.stringify(s));
check(s.mode === 1 && s.shown && s.empty && s.state === 0x84, 'on: the button is there, dimmed');
await page.screenshot({ path: `${shots}/empty.png` });

// a real monitor (the game's object 0x1d566; 5 fire, 6 lightning, 7 bubble) in a free object slot under the falling player
const peek = (a, n) => page.evaluate((a, n) => Module._sonic123_debugPeek(a, n), a, n);
const open = async (type) => {
  for (let i = 0; i < 40 && await peek(0xb02a, 1) & 2; i++) await sleep(100);      // on the ground first
  await page.evaluate((type) => new Promise((done) => {
    const M = Module, peek = M._sonic123_debugPeek, poke = M._sonic123_debugPoke;
    let slot = 0;
    for (let n = 80; n > 40 && !slot; n--) if (peek(0xb000 + n * 0x4a, 4) === 0) slot = 0xb000 + n * 0x4a;
    const t = setInterval(() => {
      if (!(peek(0xb02a, 1) & 2) || peek(0xb01a, 2) << 16 >> 16 <= 0) return;      // in the air and falling
      clearInterval(t);
      poke(slot + 0x10, 2, peek(0xb010, 2)); poke(slot + 0x14, 2, peek(0xb014, 2) + 40); poke(slot + 0x2c, 1, type); poke(slot, 4, 0x1d566);
      done();
    }, 5);
  }), type);
};
const get = async (type) => {
  const opened = open(type);
  await page.keyboard.down('a'); await sleep(250); await page.keyboard.up('a');
  await opened; await sleep(3500);          // the icon rises, then it counts
};
const WORN = { fire: 0x11, lightning: 0x21, bubble: 0x41 };
const expect = async (worn, held, what) => { s = await look(); console.log(JSON.stringify(s)); check(s.worn === WORN[worn] && s.held === held && s.empty === !held, what); };
await page.evaluate(() => document.getElementById('canvas').focus());
await get(5); await expect('fire', 0, 'the first shield is worn, the pocket stays empty');
await get(6); await expect('lightning', 3, 'the second is worn, fire goes into the pocket');
await page.screenshot({ path: `${shots}/fire-in-pocket.png` });
await page.click('#qs > button.s123pocket'); await sleep(400); await expect('fire', 4, 'the button swaps them');
await page.evaluate(() => document.getElementById('canvas').focus());
await page.keyboard.down('c'); await sleep(150); await page.keyboard.up('c'); await sleep(400); await expect('lightning', 3, 'C swaps them back');
await get(7); await expect('bubble', 3, 'a third replaces the worn one, the pocket keeps fire');

await start();
s = await look();
check(s.mode === 1 && s.shown, 'the setting is kept after a reload');
await mode(2); await sleep(500); s = await look(); check(s.mode === 2, 'All zones reaches the engine');
await mode(0); await sleep(500); s = await look(); check(s.mode === 0 && !s.shown, 'off again: the button is gone');
check(errors.length === 0, 'no errors on the page');
console.log(errors.join('\n'));
await browser.close();
process.exit(errors.length ? 1 : 0);
