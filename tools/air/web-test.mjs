// SPDX-License-Identifier: MIT
// Headless-Chrome smoke test of the A.I.R. web build: load page, collect console errors,
// check the audio context, go title -> main menu -> Normal Game -> slot 1 -> AIZ1, screenshot each step.
//
//   node tools/air/web-test.mjs <url> <shot-dir> [chrome-path]
//   AIR_STEPS="wait:30000,shot:qs-1,key:Enter,touch:0.5:0.5,..." node tools/air/web-test.mjs ...
//     runs the given steps instead of the default menu walk-through (key:<name>, hold:<name>:<ms>,
//     touch:<x>:<y> (0..1 of the viewport), click:<x>:<y>, wait:<ms>, shot:<name>)
// Needs puppeteer-core (NODE_PATH or a local node_modules) and Chrome (CHROME or 3rd arg).
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';

const [url, shots, chromeArg] = process.argv.slice(2);
const chrome = chromeArg || process.env.CHROME;
fs.mkdirSync(shots, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
setTimeout(() => { console.log('WATCHDOG: timeout'); process.exit(2); }, 15 * 60 * 1000);

const browser = await puppeteer.launch({
  executablePath: chrome,
  headless: 'new',
  args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
         '--autoplay-policy=no-user-gesture-required', '--window-size=1280,720'],
  defaultViewport: { width: 1280, height: 720 },
  protocolTimeout: 10 * 60 * 1000,
});
const page = await browser.newPage();
const errors = [];
page.on('console', (m) => {
  const t = m.text();
  if (m.type() === 'error') errors.push(t);
  console.log(`[${m.type()}] ${t.slice(0, 200)}`);
});
page.on('pageerror', (e) => errors.push('pageerror: ' + e.message));

const t0 = Date.now();
await page.goto(url, { waitUntil: 'load' });
// Game is running once the page UI is hidden and the canvas has a size
try {
  await page.waitForFunction(() => {
    const c = document.getElementById('canvas');
    return c && c.width > 0 && document.getElementById('status').offsetParent === null;
  }, { timeout: 10 * 60 * 1000, polling: 2000 });
} catch (e) {
  await page.screenshot({ path: `${shots}/web-00-failed-start.png` }).catch(() => {});
  console.log('start failed: ' + e.message + '; status: ' + await page.evaluate(() => document.getElementById('status').innerText).catch(() => '?'));
  for (const x of errors) console.log('  ' + x.slice(0, 300));
  await browser.close(); process.exit(3);
}
console.log(`started after ${((Date.now() - t0) / 1000).toFixed(1)} s`);

const shot = async (name) => { await page.screenshot({ path: `${shots}/${name}.png` }); console.log('shot', name); };
const key = async (k) => { await page.focus('#canvas'); await page.keyboard.down(k); await sleep(150); await page.keyboard.up(k); };

if (process.env.AIR_STEPS) {
  const cdp = await page.createCDPSession();
  for (const step of process.env.AIR_STEPS.split(',')) {
    const [op, a, b] = step.split(':');
    if (op === 'wait') await sleep(+a);
    else if (op === 'shot') await shot(a);
    else if (op === 'key') await key(a);
    else if (op === 'hold') { await page.focus('#canvas'); await page.keyboard.down(a); await sleep(+b); await page.keyboard.up(a); }
    else if (op === 'click') await page.mouse.click(1280 * a, 720 * b);
    else if (op === 'touch') {
      await cdp.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
      const p = [{ x: 1280 * a, y: 720 * b }];
      await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: p });
      await sleep(200);
      await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    }
    console.log('step', step);
  }
  console.log(`console errors: ${errors.length}`);
  for (const e of errors) console.log('  ' + e.slice(0, 300));
  await browser.close();
  process.exit(errors.length ? 1 : 0);
}

// Enter every 10 s: intro flight -> title -> main menu -> data select -> game. Shots are named by step because
// the exact screen per step depends on how fast the headless renderer runs.
const startGame = async (tag) => {
  await sleep(25000); await shot(`${tag}-step0`);
  await key('Enter'); await sleep(10000); await shot(`${tag}-step1`);
  await key('Enter'); await sleep(10000); await shot(`${tag}-step2`);
  await key('Enter'); await sleep(10000); await shot(`${tag}-step3`);
};
await startGame('web');
await key('Enter'); await sleep(45000); await shot('web-step4-in-game');
await page.keyboard.down('ArrowRight'); await sleep(3000); await page.keyboard.up('ArrowRight');
await shot('web-step5-in-game-running');
const audio = await page.evaluate(() => {
  const ctx = (window.Module && Module.SDL2 && Module.SDL2.audioContext) || null;
  return {
    context: ctx ? ctx.state : 'none', sampleRate: ctx ? ctx.sampleRate : 0,
    rom: FS.analyzePath('/sonic3air/savedata/Sonic_Knuckles_wSonic3.bin').exists,
    remaster: FS.analyzePath('/sonic3air/savedata/audioremaster.bin').exists,
  };
});
console.log('audio/data:', JSON.stringify(audio));

// Save check: reload (ROM and soundtrack now come from IDBFS) and look at the data select screen
await sleep(5000);
await page.reload({ waitUntil: 'load' });
await page.waitForFunction(() => document.getElementById('status').offsetParent === null, { timeout: 5 * 60 * 1000, polling: 2000 });
await startGame('web-reload');
console.log(`console errors: ${errors.length}`);
for (const e of errors) console.log('  ' + e.slice(0, 300));
await browser.close();
process.exit(errors.length ? 1 : 0);
