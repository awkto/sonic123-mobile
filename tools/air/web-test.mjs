// SPDX-License-Identifier: MIT
// Headless-Chrome smoke test of the A.I.R. web build: load page, collect console errors,
// check the audio context, go title -> main menu -> Normal Game -> slot 1 -> AIZ1, screenshot each step.
//
//   node tools/air/web-test.mjs <url> <shot-dir> [chrome-path]
//   AIR_STEPS="wait:30000,shot:qs-1,key:Enter,touch:0.5:0.5,..." node tools/air/web-test.mjs ...
//     runs the given steps instead of the default menu walk-through (key:<name>, hold:<name>:<ms>,
//     touch:<x>:<y> (0..1 of the viewport), click:<x>:<y>, wait:<ms>, shot:<name>)
//     sonic123 feature tests (#6 #7 #8):
//       down:<key> / up:<key>     press / release a key across steps (e.g. hold F during "rate")
//       pad:<button>:<0|1>        fake standard gamepad button (needs AIR_FAKEPAD=1), 4 = L shoulder, 5 = R shoulder
//       call:<fn>[:<arg>]         call the engine entry point sonic123_<fn>(arg), e.g. call:setSkipWaiting:2
//       info:<label>              print game state (timer, score, lives, screen width, speed, zone/act, ...)
//       rate:<label>:<ms>         measure game timer frames per real second over <ms> (60 = normal speed)
//       until:<what>:<n>:<ms>     wait until the info value <what> equals n (timeout ms), records "elapsed"
//       expect:<what>:<op>:<n>    check the last info/rate value, e.g. expect:width:eq:400, expect:rate:gt:150 (ops eq gt lt ne,
//                                 even: v is even and below n)
//       dbg:<n>:<name>            read sonic123_debugInfo(n) into the value <name> (#22: dbg:39:colsize = collision list size)
//     The run fails (exit 1) on console errors or failed expectations.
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
// AIR_FAKEPAD=1: a fake "standard" gamepad (navigator.getGamepads), driven with the pad:<button>:<0|1> step
if (process.env.AIR_FAKEPAD) {
  await page.evaluateOnNewDocument(() => {
    const pad = { id: 'Fake Pad (STANDARD GAMEPAD Vendor: 045e Product: 028e)', index: 0, connected: true, mapping: 'standard',
      timestamp: 1, axes: [0, 0, 0, 0], buttons: Array.from({ length: 17 }, () => ({ pressed: false, touched: false, value: 0 })) };
    window.__fakePad = pad;
    navigator.getGamepads = () => [pad, null, null, null];
    window.addEventListener('load', () => { const e = new Event('gamepadconnected'); e.gamepad = pad; window.dispatchEvent(e); });
  });
}
const errors = [];
page.on('console', (m) => {
  const t = m.text();
  if (m.type() === 'error' && !(process.env.AIR_IGNORE_404 && /status of 404/.test(t))) errors.push(t);		// AIR_IGNORE_404=1: builds without the remastered soundtrack request a missing file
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

// sonic123: engine diagnostics (sonic123_debugInfo) and entry points
const INFO = ['timer', 'score', 'lives', 'width', 'speed', 'zoneact', 'mode', 'continues', 'emeralds', 'frame', 'rings', 'apparent', 'results', 'height', 'sidekick', 'p1x', 'p1y', 'p2x', 'p2y', 'camx', 'camy', 'p1base', 'p2base', 'aiRoutine', 'swaps', 'p1routine'];
const engine = (fn, args = []) => page.evaluate((fn, args) => {
  const f = window.Module && Module['_sonic123_' + fn];
  return (typeof f === 'function') ? f(...args) : null;
}, fn, args);
const readInfo = async () => {
  const r = {};
  for (let i = 0; i < INFO.length; ++i) r[INFO[i]] = await engine('debugInfo', [i]);
  return r;
};
let last = {};
const failures = [];

if (process.env.AIR_STEPS) {
  const cdp = await page.createCDPSession();
  for (const step of process.env.AIR_STEPS.split(',')) {
    const [op, a, b, c] = step.split(':');
    if (op === 'wait') await sleep(+a);
    else if (op === 'down') { await page.focus('#canvas'); await page.keyboard.down(a); }
    else if (op === 'up') await page.keyboard.up(a);
    else if (op === 'pad') await page.evaluate((i, v) => { const p = window.__fakePad; p.buttons[i] = { pressed: !!v, touched: !!v, value: v }; p.timestamp++; }, +a, +b);
    else if (op === 'call') console.log(`call sonic123_${a}(${b ?? ''}) -> ${await engine(a, b === undefined ? [] : [+b])}`);
    else if (op === 'dbg') { last[b] = await engine('debugInfo', [+a]); console.log(`dbg ${b} (${a}): ${last[b]}`); }
    else if (op === 'info') { last = { ...last, ...await readInfo() }; console.log(`info ${a}: ${JSON.stringify(last)}`); }
    else if (op === 'rate') {
      const t0 = Date.now(), i0 = await readInfo();
      await sleep(+b);
      const i1 = await readInfo(), secs = (Date.now() - t0) / 1000;
      last.rate = Math.round((i1.timer - i0.timer) / secs);
      last.framerate = Math.round((i1.frame - i0.frame) / secs);
      last.speed = i1.speed;
      console.log(`rate ${a}: game timer ${last.rate} frames/s, simulation ${last.framerate} frames/s, speed ${i1.speed / 100}x over ${secs.toFixed(1)} s`);
    }
    else if (op === 'until') {
      // until:<what>:<value>:<timeout ms> -- poll the game state until info[what] == value, print how long it took
      const t0 = Date.now();
      let v = null;
      while (Date.now() - t0 < +c) { v = (await readInfo())[a]; if (v === +b) break; await sleep(100); }
      last.elapsed = Date.now() - t0;
      console.log(`until ${a}=${b}: ${v === +b ? 'reached' : 'TIMEOUT (' + v + ')'} after ${(last.elapsed / 1000).toFixed(1)} s`);
      if (v !== +b) failures.push(step);
    }
    else if (op === 'expect') {
      const v = last[a], n = +c;
      const ok = (b === 'eq') ? v === n : (b === 'gt') ? v > n : (b === 'lt') ? v < n : (b === 'ne') ? v !== n : (b === 'even') ? (v % 2 === 0 && v < n) : false;
      console.log(`expect ${a} ${b} ${n}: ${v} -> ${ok ? 'OK' : 'FAIL'}`);
      if (!ok) failures.push(step);
    }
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
  console.log(`failed expectations: ${failures.length}` + (failures.length ? ' (' + failures.join(' ') + ')' : ''));
  await browser.close();
  process.exit((errors.length || failures.length) ? 1 : 0);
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
