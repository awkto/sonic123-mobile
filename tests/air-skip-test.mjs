// SPDX-License-Identifier: MIT
// Headless Chrome checks of the cutscene skip (#70), the title card skip (#71) and the special stage / giant ring skip (#72)
// in the S3&K (A.I.R.) web build. One fresh page per skip mode (-s123skip=0 off, 1 on button press, 2 automatic).
//   AIR_TEST=tests/air-skip-test.mjs SCENARIO=<name> tools/air/web-serve-test.sh "?"
//   cutscene   Angel Island 1, Sonic: the intro cutscene (upstream's skippable cutscene). Off: it plays at normal speed (no skip
//              state); On press: the skip state (getState bit 4) is set while it runs, requestSkip runs it at 8x until it ends;
//              Automatic: 8x at once. Frames from the level start to "timer running" (control) and the player's place then.
//   titlecard  Hydrocity 1 (no intro): frames from the level start to "timer running", Off vs On press (a press ends the card) vs
//              Automatic; screenshot of the first gameplay frame (no missing art), place and rings equal.
//   giantring  (#72) Hydrocity 2 giant ring (found with the level map), Off vs Automatic: frames from touching it to the special stage's first
//              frame, and the way back (emerald won by poking the stage exit), emerald table / rings / zone equal.
// Output: a table of frames per mode and PASS / FAIL lines. Needs the web build (tools/air/web-serve-test.sh).
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';

const [url0, shots, chromeArg] = process.argv.slice(2);
const SCENARIO = process.env.SCENARIO || 'cutscene';
fs.mkdirSync(shots, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const errors = [], log = [], checks = [], table = [];
let browser;
const finish = async (code) => {
  fs.writeFileSync(`${shots}/console.txt`, log.join('\n') + '\n');
  fs.writeFileSync(`${shots}/results.json`, JSON.stringify({ scenario: SCENARIO, table, checks, errors }, null, 1) + '\n');
  try { await browser.close(); } catch (e) { /* gone */ }
  process.exit(code);
};
setTimeout(() => { console.log('WATCHDOG: timeout'); finish(3); }, (parseInt(process.env.TIMEOUT_MIN || '25')) * 60 * 1000);

browser = await puppeteer.launch({
  executablePath: chromeArg || process.env.CHROME, headless: 'new',
  args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
         '--autoplay-policy=no-user-gesture-required', '--window-size=1280,720'],
  defaultViewport: { width: 1280, height: 720 }, protocolTimeout: 10 * 60 * 1000,
});
let page;
const check = (ok, what, data) => { console.log((ok ? 'PASS ' : 'FAIL ') + what + (data !== undefined ? ' ' + JSON.stringify(data) : '')); checks.push({ ok: !!ok, what, data }); };
const engine = (fn, args = []) => page.evaluate((fn, args) => { const f = window.Module && Module['_sonic123_' + fn]; return typeof f === 'function' ? f(...args) : null; }, fn, args);
const INFO = { timer: 0, speed: 4, zoneact: 5, mode: 6, frame: 9, rings: 10, x: 15, y: 16, emeralds: 8, lives: 2, chaos: 33, cutscene: 44, override: 46 };
const info = (k) => engine('debugInfo', [INFO[k]]);
const snap = async () => { const o = {}; for (const k of Object.keys(INFO)) o[k] = await info(k); return o; };
const waitFor = async (fn, ms, step = 20) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { if (await fn()) return Date.now() - t0; await sleep(step); } return -1; };

async function load(u) {
  page = await browser.newPage();
  page.on('console', (m) => { log.push(`[${m.type()}] ${m.text()}`); if (m.type() === 'error') errors.push(m.text()); });
  page.on('pageerror', (e) => errors.push('pageerror: ' + e.message));
  await page.goto(u, { waitUntil: 'domcontentloaded' });
  // as early as the engine answers, so the level start (title card) is not missed
  await page.waitForFunction(() => window.Module && typeof Module._sonic123_debugInfo === 'function' && Module._sonic123_debugInfo(6) >= 0,
    { timeout: 10 * 60 * 1000, polling: 20 });
}

// The args of a quick start into a level, with the skip mode
// (ARGS=...: other engine arguments instead, e.g. the app's way into a level, which has a title card; a quick start has none)
const query = (stage, char, mode) => `?remaster=0&args=${process.env.ARGS || `-stage=${stage},-char=${char}`},-s123skip=${mode}`;

// Frames from the level starting (game mode 0x0c seen) until `started` has been true and then `done` is true; `extra` runs each poll
async function measure(started, done, extra) {
  await waitFor(async () => (await info('mode')) === 0x0c, 120000);
  const f0 = await info('frame');
  const t0 = Date.now();
  let st = { sawStart: false, skipBit: false, fast: false, pressed: false };
  let fStart = f0, tStart = t0;
  const ok = await waitFor(async () => {
    if (!st.sawStart && await started()) { st.sawStart = true; fStart = await info('frame'); tStart = Date.now(); }
    if (extra) st = await extra(st);
    return st.sawStart && await done();
  }, 240000, 10);
  const s = await snap();
  return { ok: ok >= 0 && st.sawStart, frames: s.frame - fStart, ms: Date.now() - tStart, s, sawCutscene: st.sawStart, skipBit: st.skipBit, fast: st.fast };
}
const cardUp = async () => (await engine('debugPeek', [0xb250, 4])) === 0x2d690;		// the title card object (TitleCard.Update) in its slot
const cutsceneUp = async () => (await info('cutscene')) === 1;

const row = (r) => { table.push(r); console.log('ROW ' + JSON.stringify(r)); };

if (SCENARIO === 'cutscene') {
  const res = {};
  for (const mode of [0, 1, 2]) {
    await load(url0 + query('aiz1', 'sonic', mode));
    const r = await measure(cutsceneUp, async () => (await info('cutscene')) === 0, async (st) => {
      const cut = (await info('cutscene')) === 1;
      if (cut && mode === 1 && !st.pressed) {
        if (((await engine('getState')) & 0x10) !== 0) {
          st.skipBit = true;
          await sleep(300);
          await engine('requestSkip');
          st.pressed = true;
        }
      }
      if (cut && (await info('speed')) === 800) st.fast = true;
      return st;
    });
    res[mode] = r;
    row({ scenario: 'cutscene', mode, ok: r.ok, frames: r.frames, ms: r.ms, x: r.s.x, y: r.s.y, rings: r.s.rings, zoneact: r.s.zoneact.toString(16), cutscene: r.sawCutscene, skipBit: r.skipBit, fast: r.fast });
    await page.screenshot({ path: `${shots}/cutscene-mode${mode}.png` });
    await page.close();
  }
  check(res[0].ok && res[1].ok && res[2].ok, 'control reached in every mode');
  check(res[0].sawCutscene, 'the intro is a skippable cutscene (Off)');
  check(!res[0].skipBit && !res[0].fast, 'Off: no skip state, normal speed', { skipBit: res[0].skipBit, fast: res[0].fast });
  check(res[1].skipBit, 'On press: the skip state is set while the cutscene runs');
  check(res[1].fast && res[2].fast, 'On press (after the press) and Automatic: simulation speed 8x');
  check(res[1].ms < res[0].ms * 0.7 && res[2].ms < res[0].ms * 0.7, 'skipped runs take clearly less real time', { off: res[0].ms, press: res[1].ms, auto: res[2].ms });
  for (const m of [1, 2])
    check(Math.abs(res[m].s.x - res[0].s.x) <= 2 && Math.abs(res[m].s.y - res[0].s.y) <= 2 && res[m].s.rings === res[0].s.rings && res[m].s.zoneact === res[0].s.zoneact,
          `mode ${m}: place, rings and zone after the cutscene equal the unskipped run`, { off: [res[0].s.x, res[0].s.y], this: [res[m].s.x, res[m].s.y] });
}

else if (SCENARIO === 'titlecard') {
  const res = {};
  for (const mode of [0, 1, 2]) {
    await load(url0 + query('hcz1', 'sonic', mode));
    // the card is up from the level start; frames = the level timer (frames since the level started) when it is gone
    const r = await measure(async () => true, async () => !(await cardUp()) && (await info('timer')) > 3, async (st) => {
      if (mode === 1 && !st.pressed && ((await engine('getState')) & 0x10) !== 0) { st.skipBit = true; await engine('requestSkip'); st.pressed = true; }
      return st;
    });
    res[mode] = r;
    await page.screenshot({ path: `${shots}/titlecard-mode${mode}.png` });
    await sleep(2000);
    await page.screenshot({ path: `${shots}/titlecard-mode${mode}-later.png` });
    r.frames = r.s.timer;		// the level timer counts the frames since the level started, the card included
    row({ scenario: 'titlecard', mode, ok: r.ok, frames: r.frames, ms: r.ms, x: r.s.x, y: r.s.y, rings: r.s.rings, zoneact: r.s.zoneact.toString(16), skipBit: r.skipBit });
    await page.close();
  }
  check(res[0].ok && res[1].ok && res[2].ok, 'the timer runs in every mode');
  check(res[2].frames < res[0].frames - 20, 'Automatic: the title card is much shorter (level timer when it is gone)', { off: res[0].frames, auto: res[2].frames });
  check(res[1].skipBit && res[1].frames < res[0].frames - 10, 'On press: the skip state is set during the card and a press ends it', { off: res[0].frames, press: res[1].frames });
  for (const m of [1, 2])
    check(Math.abs(res[m].s.x - res[0].s.x) <= 2 && res[m].s.rings === res[0].s.rings && res[m].s.zoneact === res[0].s.zoneact, `mode ${m}: the level starts in the same place`, { off: res[0].s.x, this: res[m].s.x });
}

else if (SCENARIO === 'giantring') {
  const res = {};
  const KIND = 'blue';
  for (const mode of [0, 2]) {
    await load(url0 + query('hcz2', 'sonic', mode));
    await waitFor(async () => ((await engine('getState')) & 4) !== 0 && (await info('mode')) === 0x0c, 240000, 250);
    // the act's giant rings from the level map
    const objs = await page.evaluate(async () => {
      const M = window.Module, sleep = (ms) => new Promise((r) => setTimeout(r, ms));
      M._sonic123_mapOpen();
      let st = 1;
      for (let i = 0; i < 300 && st === 1; i++) { await sleep(20); st = M._sonic123_mapState(); }
      if (st !== 2) return [];
      const inf = JSON.parse((M.UTF8ToString || window.UTF8ToString)(M._sonic123_mapInfo()));
      M._sonic123_mapClose();
      return inf.objects.filter((o) => o[3] === 3).map((o) => ({ x: o[0], y: o[1] }));
    });
    check(objs.length > 0, `mode ${mode}: the act has a giant ring`, objs.length);
    const t = objs[0];
    const before = await snap();
    await engine('debugWarp', [t.x - 0x60, t.y - 0x20]);
    await sleep(3000);
    await waitFor(async () => ((await engine('getState')) & 4) !== 0 && (await info('mode')) === 0x0c, 120000, 250);
    const f0 = await info('frame'), t0 = Date.now();
    let entered = -1;
    for (let i = 0; i < 400 && entered < 0; i++) {
      await engine('debugPoke', [0xb010, 2, t.x]); await engine('debugPoke', [0xb014, 2, t.y]);
      if ((await info('mode')) === 0x34) entered = (await info('frame')) - f0;
      await sleep(25);
    }
    const msIn = Date.now() - t0;
    row({ scenario: 'giantring-enter', mode, framesToStage: entered, ms: msIn });
    check(entered > 0, `mode ${mode}: the special stage starts`, entered);
    await sleep(3000);
    const f1 = await info('frame'), t1 = Date.now();
    await engine('debugPoke', [0xe44c, 2, 1]);
    const back = await waitFor(async () => (await info('mode')) === 0x0c, 120000, 25);
    const stageFrames = (await info('frame')) - f1;
    await sleep(2500);
    const s = await snap();
    res[mode] = { entered, msIn, stageFrames, msOut: Date.now() - t1, s, back };
    row({ scenario: 'giantring-exit', mode, framesBack: stageFrames, ms: Date.now() - t1, emeralds: s.emeralds, rings: s.rings, zoneact: s.zoneact.toString(16), x: s.x, y: s.y });
    await page.screenshot({ path: `${shots}/giantring-back-mode${mode}.png` });
    await page.close();
  }
  check(res[2].entered > 0 && res[2].entered < res[0].entered, 'Automatic: giant ring to special stage in fewer frames', { off: res[0].entered, auto: res[2].entered });
  check(res[2].stageFrames < res[0].stageFrames, 'Automatic: special stage exit to the act in fewer frames', { off: res[0].stageFrames, auto: res[2].stageFrames });
  check(res[0].s.emeralds === res[2].s.emeralds && res[0].s.zoneact === res[2].s.zoneact, 'same emerald table and zone afterwards', { off: res[0].s.emeralds, auto: res[2].s.emeralds });
  check(Math.abs(res[0].s.x - res[2].s.x) <= 8 && res[0].s.rings === res[2].s.rings, 'same return place and rings', { off: [res[0].s.x, res[0].s.rings], auto: [res[2].s.x, res[2].s.rings] });
}

else if (SCENARIO === 'trace') {
  // diagnostics: game mode, frame, timer, state, control override, speed, player place while the level starts
  await load(url0 + query(process.env.STAGE || 'hcz1', 'sonic', process.env.MODE || 0));
  let last = '';
  for (let i = 0; i < 600; i++) {
    const s = await snap();
    const st = await engine('getState');
    const line = `mode=${s.mode.toString(16)} timer=${s.timer} st=${st.toString(16)} ov=${s.override} y=${s.y} x=${s.x} sp=${s.speed}`;
    if (line !== last) console.log(`TRACE f=${s.frame} ${line}`);
    last = line;
    if (i === 2 || i === 10 || i === 25) await page.screenshot({ path: `${shots}/trace-${i}.png` });
    await sleep(30);
  }
}

check(errors.length === 0, 'no console errors', errors.slice(0, 5));
finish(checks.every((c) => c.ok) ? 0 : 1);
