// SPDX-License-Identifier: MIT
// Headless Chrome checks of the Sonic & Tails sidekick switch (#12) in the S3&K (A.I.R.) web build.
//   AIR_TEST=tests/air-sidekick-test.mjs SCENARIO=<name> tools/air/web-serve-test.sh "?stage=hcz1&char=sonictails"
//   basic   T swaps (player 1 = the controlled character, camera follows), Tails runs and Sonic follows (game AI),
//           swap in mid-air, the page's swap button, swap back
//   still   (sidekick mode 1) Sonic gets no input and stays; off screen he comes back next to Tails, then stays again
//   water   run into the water (HCZ 1), swap under water, swim, swap back
//   warp    WARP=x,y: restart the level at a checkpoint there (sonic123_debugWarp), swap, walk (WALK=ms right), swap a
//           few times (boss arenas); ACTEND=1: end the act like a beaten boss (sonic123_debugAction(1)) while Tails is
//           player 1, then walk right until the next act (seamless act transitions) and check Tails is still player 1
//   death   Tails dies (default: he is put below the screen, as in a pit; or DIE_MS=60000 to stay under water; or PIT=x,y to warp first): a life is lost, the level restarts with Tails again
//   bonus   (#35) BONUS=slots|spheres|gumball|blue: Tails is player 1, then a bonus stage through a starpost (rings poked to
//           20 / 35 / 50, the stars touched) or a Blue Sphere special stage through a giant ring (positions from the level
//           map's object list): Sonic is player 1 in there; back in the act (bonus: sonic123_debugAction(4) leaves the
//           stage as its end does; Blue Sphere: played until a red sphere) Tails is player 1 again
//   fallin  (#31; sidekick mode 1) Tails runs away: Sonic comes back by falling in from above the screen (walking pose, not
//           curled up, not flying), lands next to Tails with his own physics, then stands still again
//   (C1, #75: LEAD=knuckles with "?stage=hcz1&char=knucklestails" runs the same scenarios for Knuckles & Tails; carry is Sonic only)
//   carry   (#32) Tails flies above Sonic: the CPU Sonic jumps up into his arms and is carried (Tails' carry animation);
//           down + jump lets him go; caught again, he lets go when Tails lands
// Probe: Module._sonic123_debugInfo(n), see sonic3air/sonic123/Features.h (14.. sidekick switch).
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';

const [url, shots, chromeArg] = process.argv.slice(2);
const SCENARIO = process.env.SCENARIO || 'basic';
const LEAD = process.env.LEAD === 'knuckles' ? 2 : 0;		// C1 (#75): LEAD=knuckles for "?char=knucklestails" (player 1 character id: 0 Sonic, 2 Knuckles)
fs.mkdirSync(shots, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const errors = [], log = [], checks = [];
const finish = (code) => {
  fs.writeFileSync(`${shots}/console.txt`, log.join('\n') + '\n');
  fs.writeFileSync(`${shots}/results.json`, JSON.stringify({ scenario: SCENARIO, checks, errors }, null, 1) + '\n');
  process.exit(code);
};
setTimeout(() => { console.log('WATCHDOG: timeout'); finish(3); }, 12 * 60 * 1000);

const browser = await puppeteer.launch({
  executablePath: chromeArg || process.env.CHROME, headless: 'new',
  args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
         '--autoplay-policy=no-user-gesture-required', '--window-size=1280,720'],
  defaultViewport: { width: 1280, height: 720 }, protocolTimeout: 10 * 60 * 1000,
});
const page = await browser.newPage();
page.on('console', (m) => { log.push(`[${m.type()}] ${m.text()}`); if (m.type() === 'error') errors.push(m.text()); });
page.on('pageerror', (e) => errors.push('pageerror: ' + e.message));
await page.goto(url, { waitUntil: 'load' });
await page.waitForFunction(() => { const c = document.getElementById('canvas'); return c && c.width > 0 && document.getElementById('status').offsetParent === null; },
  { timeout: 10 * 60 * 1000, polling: 2000 });

const engine = (fn, args = []) => page.evaluate((fn, args) => { const f = window.Module && Module['_sonic123_' + fn]; return typeof f === 'function' ? f(...args) : null; }, fn, args);
const INFO = { lives: 2, zoneact: 5, width: 28, sk: 14, x: 15, y: 16, sx: 17, sy: 18, camx: 19, camy: 20, char1: 21, char2: 22, ai: 23, swaps: 24,
               base1: 25, base2: 26, ctrl2: 27, flags1: 29, flags2: 30, gamemode: 6,
               carrying: 40, state2: 41, state1: 42, vy2: 43 };
const ST = { running: 0x00, rolling: 0x02, hangon: 0x22, tailsFly: [0x20, 0x21, 0x26, 0x25], tailsCarry: [0x22, 0x23, 0x27] };
const info = (k) => engine('debugInfo', [INFO[k]]);
const infos = async (keys) => { const o = {}; for (const k of keys || Object.keys(INFO)) o[k] = await info(k); return o; };
const pos = () => infos(['x', 'y', 'sx', 'sy', 'camx', 'camy', 'char1', 'char2', 'ai', 'sk']);
const shot = (name) => page.screenshot({ path: `${shots}/${name}.png` });
const check = (ok, what, data) => { console.log((ok ? 'PASS ' : 'FAIL ') + what + (data !== undefined ? ' ' + JSON.stringify(data) : '')); checks.push({ ok: !!ok, what, data }); };
const focus = () => page.focus('#canvas');
const tap = async (k, ms = 120) => { await focus(); await page.keyboard.down(k); await sleep(ms); await page.keyboard.up(k); };
const hold = async (k, ms) => { await focus(); await page.keyboard.down(k); await sleep(ms); await page.keyboard.up(k); };
const waitFor = async (fn, ms, step = 100) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { if (await fn()) return Date.now() - t0; await sleep(step); } return -1; };
const bits = () => info('sk');
const swapped = async () => ((await bits()) & 4) !== 0;
const ready = async () => ((await bits()) & 2) !== 0;
const dist = (p) => Math.abs(p.x - p.sx);
const camOn = async (p) => { const w = await info('width'); return Math.abs(p.camx + w / 2 - p.x) < 140; };
const swapKey = async () => {
  if ((await waitFor(ready, 8000)) < 0) console.log('not ready: reason ' + ((await bits()) >> 8));
  await tap('t'); await sleep(300);
};
const levelReady = (ms = 120000) => waitFor(async () => ((await bits()) & 3) === 3, ms, 250);

await sleep(2000);
if (process.env.WARP) {
  await levelReady();
  const [wx, wy] = process.env.WARP.split(',').map((v) => parseInt(v));
  console.log('warp to', wx, wy, '->', await engine('debugWarp', [wx, wy]));
  await sleep(3000);
}
const t0 = await levelReady();
check(t0 >= 0, 'Sonic (or Knuckles) & Tails level: the swap is available and possible', await pos());
check((await page.$eval('#qs > button.s123swap', (b) => b.hidden)) === false, 'the page shows the swap button');
await shot('00-start');

if (SCENARIO === 'basic') {
  let p = await pos();
  check(p.char1 === LEAD && p.char2 === 1 && !(await swapped()), 'Sonic is player 1, Tails the sidekick', p);
  await swapKey();
  p = await pos();
  check(await swapped(), 'T swaps', await bits());
  check(p.char1 === 1 && p.char2 === LEAD, 'player 1 is Tails, the sidekick is Sonic', p);
  await sleep(800);
  p = await pos();
  check(await camOn(p), 'the camera follows Tails', p);
  await shot('01-swapped');
  const x0 = p.x;
  await hold('ArrowRight', 2500);
  p = await pos();
  check(p.x - x0 > 80 && await camOn(p), 'Tails runs (player input), the camera follows', { x0, p });
  await sleep(2000);
  p = await pos();
  await shot('02-sonic-follows');
  check(dist(p) < 160, 'Sonic follows Tails (game AI)', p);
  await focus(); await page.keyboard.down('s'); await sleep(150);
  const air = await infos(['flags1']);
  await tap('t'); await page.keyboard.up('s');
  await sleep(200);
  p = await pos();
  check(!(await swapped()) && p.char1 === LEAD && (air.flags1 & 2), 'swap back to Sonic in mid-air', { air, p });
  await sleep(1500);
  await waitFor(ready, 8000);
  await page.click('#qs > button.s123swap');
  await sleep(500);
  check(await swapped(), 'the page button swaps', await bits());
  await shot('03-button');
  await swapKey();
  check(!(await swapped()) && (await info('char1')) === LEAD, 'swap back: Sonic is player 1 again', await pos());
  await hold('ArrowRight', 1500);
  await waitFor(async () => dist(await pos()) < 180, 8000, 200);		// (the AI catches up; how fast depends on where Tails was)
  p = await pos();
  check(dist(p) < 180, 'Tails follows Sonic again', p);
}

if (SCENARIO === 'still') {
  await engine('setSidekickMode', [1]);
  await sleep(300);
  check(((await bits()) & 16) !== 0, 'setting: Sonic stands still');
  await swapKey();
  let p = await pos();
  const sx0 = p.sx;
  await focus(); await page.keyboard.down('ArrowRight');
  const w = await info('width');
  await waitFor(async () => dist(await pos()) > w / 2 + 80, 10000, 100);
  await page.keyboard.up('ArrowRight');
  await sleep(300);
  p = await pos();
  await shot('01-sonic-stands');
  check(await swapped() && Math.abs(p.sx - sx0) < 24, 'Sonic stands still while Tails runs away', { sx0, p });
  let respawning = false;
  const back = await waitFor(async () => { const q = await pos(); if (q.ai === 2 || q.ai === 4) respawning = true; return respawning && q.ai === 6 && dist(q) < 120; }, 25000, 100);
  p = await pos();
  await shot('02-sonic-back');
  check(back >= 0 && respawning, 'off screen, Sonic comes back next to Tails', { ms: back, p });
  await sleep(800);
  const sx1 = (await pos()).sx;
  await hold('ArrowRight', 800);
  await sleep(500);
  p = await pos();
  check(Math.abs(p.sx - sx1) < 32, 'then he stands still again', { sx1, p });
  await engine('setSidekickMode', [0]);
  await hold('ArrowRight', 1500);
  await sleep(2000);
  p = await pos();
  check(p.sx - sx1 > 60, 'setting changed to AI while swapped: Sonic follows', { sx1, p });
}

const rings = (n) => engine('debugPoke', [0xfe20, 2, n]);		// survive a badnik
const swapToTails = async () => { for (let i = 0; i < 4 && !(await swapped()); i++) { await swapKey(); await waitFor(swapped, 1000); } };

if (SCENARIO === 'fallin') {
  await engine('setSidekickMode', [1]);
  await sleep(300);
  await rings(50);
  await swapToTails();
  check(await swapped(), 'Tails is player 1, Sonic stands still', await bits());
  await focus(); await page.keyboard.down('ArrowRight');
  const w = await info('width');
  await waitFor(async () => dist(await pos()) > w / 2 + 80, 10000, 100);
  await page.keyboard.up('ArrowRight');
  const started = await waitFor(async () => (await info('ai')) === 4 && (await info('ctrl2')) !== 0, 25000, 50);
  check(started >= 0, 'off screen, Sonic starts coming back', await pos());
  const fall = [];
  for (let i = 0; i < 60 && (await info('ai')) === 4; i++) {
    const q = await infos(['y', 'sx', 'sy', 'camy', 'state2', 'vy2']);
    fall.push(q);
    if (i % 3 === 0 && i < 24) await shot(`01-fall-${String(i).padStart(2, '0')}`);
    await sleep(40);
  }
  check(fall.length >= 3 && fall.every((q) => q.state2 === ST.running), 'he falls in walking in the air (not curled up, not flying)', fall.map((q) => q.state2));
  check(fall.length >= 3 && fall[0].sy < fall[0].camy + 16 && fall.every((q, i) => i === 0 || q.sy >= fall[i - 1].sy),
        'from above the screen, straight down', fall.map((q) => [q.sy, q.camy, q.vy2]));
  const landed = await waitFor(async () => { const q = await pos(); return q.ai === 6 && ((await info('flags2')) & 2) === 0 && dist(q) < 48 && Math.abs(q.y - q.sy) < 16; }, 5000, 50);
  await sleep(600);
  const p = await pos();
  const st = await info('state2');
  await shot('02-landed');
  check(landed >= 0 && st !== ST.rolling, 'he lands next to Tails and stands', { p, st });
  const sx1 = p.sx;
  await hold('ArrowRight', 800);
  await sleep(500);
  check(Math.abs((await pos()).sx - sx1) < 32, 'then he stands still again', { sx1, p: await pos() });
  await engine('setSidekickMode', [0]);
}

if (SCENARIO === 'carry') {
  await rings(50);
  await swapToTails();
  check(await swapped(), 'Tails is player 1, Sonic follows', await bits());
  await waitFor(async () => { const q = await pos(); return dist(q) < 48 && Math.abs(q.y - q.sy) < 16; }, 8000, 100);
  await sleep(1000);
  const flying = async () => ST.tailsFly.concat(ST.tailsCarry).includes(await info('state1')) && ((await info('flags1')) & 2) !== 0;
  // Tails flies up and hovers above Sonic (jump, jump again in the air, then a flap now and then)
  const fly = async (ms, keys = []) => {
    const t0 = Date.now();
    await focus();
    for (const k of keys) await page.keyboard.down(k);
    while (Date.now() - t0 < ms) {
      const y = await info('y'), sy = await info('sy');
      if (!(await flying())) { await page.keyboard.down('s'); await sleep(120); await page.keyboard.up('s'); await sleep(150); await tap('s', 80); }
      else if (sy - y < 80 || (await info('carrying'))) await tap('s', 60);
      await sleep(120);
    }
    for (const k of keys) await page.keyboard.up(k);
  };
  let caught = -1, n = 0;
  const t0 = Date.now();
  while (Date.now() - t0 < 25000 && caught < 0) {
    await fly(300);
    const q = await infos(['state2', 'flags2', 'carrying']);
    if (!q.carrying && (q.flags2 & 2) && n < 6) await shot(`01-jump-in-${n++}`);
    if (q.carrying) caught = Date.now() - t0;
  }
  let p = await pos();
  check(caught >= 0, "Sonic jumps up into flying Tails' arms", { caught, p });
  await shot('02-caught');
  await fly(1800, process.env.CARRY_DIR === '' ? [] : [process.env.CARRY_DIR || 'ArrowRight']);	// CARRY_DIR='': hover
  p = await pos();
  const a = await infos(['carrying', 'state1', 'state2', 'ctrl2']);
  await shot('03-carried');
  check(a.carrying === 1 && Math.abs(p.sx - p.x) <= 8 && Math.abs(p.sy - p.y - 0x1c) <= 4, 'Tails carries Sonic (0x1c below him)', { p, a });
  check(a.state2 === ST.hangon && ST.tailsCarry.includes(a.state1), "Sonic hangs on, Tails' carry animation", a);
  // down + jump: he lets go
  await focus();
  await page.keyboard.down('ArrowDown');
  await tap('s', 80);
  await page.keyboard.up('ArrowDown');
  await sleep(150);
  const r = await infos(['carrying', 'sy', 'y', 'state2']);
  await shot('04-let-go');
  check(r.carrying === 0, 'down + jump: Sonic lets go', r);
  await sleep(500);
  p = await pos();
  // (with A.I.R.'s "Tails drop" option, down + jump also ends Tails' flight: both fall)
  check((await info('carrying')) === 0 && p.sy > r.sy, 'he drops (not carried any more)', { r, p });
  // caught again, then Tails lands: Sonic lets go
  const again = await waitFor(async () => { await fly(250); return (await info('carrying')) === 1; }, 25000, 10);
  check(again >= 0, 'caught again', await pos());
  const down = await waitFor(async () => !(await flying()), 25000, 100);
  await waitFor(async () => { const q = await pos(); return ((await info('flags2')) & 2) === 0 && Math.abs(q.sy - q.y) < 24; }, 5000, 100);
  p = await pos();
  const l = await infos(['carrying', 'state1', 'state2']);
  await shot('05-landed');
  check(down >= 0 && l.carrying === 0 && dist(p) < 64 && Math.abs(p.sy - p.y) < 48, 'Tails lands: Sonic lets go, next to him', { p, l });
}

if (SCENARIO === 'water') {
  await focus(); await page.keyboard.down('ArrowRight');
  const wet = await waitFor(async () => ((await info('flags1')) & 0x40) !== 0, 20000, 100);
  await page.keyboard.up('ArrowRight');
  check(wet >= 0, 'Sonic is under water', await infos(['x', 'y', 'flags1']));
  await waitFor(async () => { const q = await pos(); return dist(q) < 100 && (await info('flags2') & 0x40); }, 15000, 200);
  await swapKey();
  let p = await pos();
  check(await swapped() && p.char1 === 1 && ((await info('flags1')) & 0x40), 'swap under water: Tails is player 1', p);
  for (let i = 0; i < 4; i++) { await tap('s'); await sleep(250); }
  await hold('ArrowRight', 1500);
  p = await pos();
  await shot('01-tails-swims');
  check(await camOn(p), 'Tails moves under water, the camera follows', p);
  await sleep(2000);
  check(dist(await pos()) < 200, 'Sonic follows under water', await pos());
  await swapKey();
  check(!(await swapped()), 'swap back under water', await pos());
  await shot('02-sonic-underwater');
}

if (SCENARIO === 'warp') {
  const noSwap = !!process.env.NOSWAP;		// baseline: the same run as Sonic
  if (!noSwap) await swapKey();
  check(noSwap || await swapped(), 'Tails is player 1', await pos());
  await hold('ArrowRight', +(process.env.WALK || 2000));
  await sleep(2000);
  let p = await pos();
  await shot('01-warp-tails');
  check(noSwap || p.char1 === 1, 'still Tails after walking on', p);
  if (!process.env.ACTEND) {
    for (let i = 0; i < 4; i++) {
      await tap('s'); await hold(i % 2 ? 'ArrowLeft' : 'ArrowRight', 400);
      await swapKey();
    }
    await sleep(1000);
    p = await pos();
    await shot('02-after-swaps');
    check((await info('swaps')) >= 3, 'several swaps', await infos(['swaps', 'sk']));
  }
  else {
    const za = await info('zoneact');
    if (!noSwap && !(await swapped())) await swapKey();
    await engine('debugAction', [1]);
    // signpost, results; then walk right into the next act
    let moved = -1;
    for (let i = 0; i < 40 && moved < 0; i++) {
      await hold('ArrowRight', 1500);
      if ((await info('zoneact')) !== za) moved = i;
      if (i === 6) await shot('02-actend');
    }
    await sleep(3000);
    p = await pos();
    await shot('03-next-act');
    check(moved >= 0, 'the next act loads', { za, now: await info('zoneact') });
    const again = await waitFor(async () => noSwap || ((await swapped()) && (await info('char1')) === 1), 30000, 200);
    check(again >= 0, 'Tails is player 1 in the next act', await pos());
    // the results run in the new act; then play on
    await waitFor(async () => ((await bits()) & 2) !== 0, 60000, 250);
    const x1 = await info('x');
    await hold('ArrowRight', 2500);
    check((await info('x')) !== x1, 'Tails runs in the next act', { x1, x: await info('x') });
    p = await pos();
    check(await camOn(p) && (noSwap || p.char1 === 1), 'Tails plays on, the camera follows', p);
    await shot('04-next-act-running');
  }
}

if (SCENARIO === 'death') {
  const lives0 = await info('lives');
  await swapKey();
  check(await swapped(), 'Tails is player 1', await pos());
  const [dx, dy] = (process.env.PIT || '0,0').split(',').map((v) => parseInt(v));
  if (dx) { await engine('debugWarp', [dx, dy]); await sleep(3000); await levelReady(); await swapKey(); }
  else if (!process.env.DIE_MS) {
    // default: Tails falls into a pit
    await sleep(500);
    await engine('debugPoke', [0xb014, 2, 0x4000]);	// far below the level's bottom edge (the camera stops there; the death line is 0x100 below it)
  }
  const died = await waitFor(async () => (await info('lives')) < lives0, +(process.env.DIE_MS || 30000), 100);
  check(died >= 0, 'Tails died: a life is lost', { lives0, lives: await info('lives') });
  // the restart: the lost life, then Tails back on the level (y small again, in a normal state, swapped)
  const again = await waitFor(async () => (await info('lives')) < lives0 && (await info('y')) < 0x3000 && (await info('base1')) === 2 && (await swapped()) && (await info('char1')) === 1, 60000, 200);
  await shot('01-after-death');
  check(again >= 0 && (await info('lives')) < lives0, 'the level restarts with Tails again', await pos());
}

if (SCENARIO === 'bonus') {
  const KIND = process.env.BONUS || 'gumball';
  const poke = (addr, bytes, v) => engine('debugPoke', [addr, bytes, v]);
  const gameMode = async () => (await info('gamemode')) & 0x7f;
  const zone = async () => (await info('zoneact')) >> 8;
  // the act's starposts and giant rings, from the level map's snapshot
  const objs = await page.evaluate(async () => {
    const M = window.Module, sleep = (ms) => new Promise((r) => setTimeout(r, ms));
    M._sonic123_mapOpen();
    let st = 1;
    for (let i = 0; i < 300 && st === 1; i++) { await sleep(20); st = M._sonic123_mapState(); }
    if (st !== 2) return { st };
    const inf = JSON.parse((M.UTF8ToString || window.UTF8ToString)(M._sonic123_mapInfo()));
    M._sonic123_mapClose();
    return { objects: inf.objects.filter((o) => o[3] === 3 || o[3] === 4).map((o) => ({ x: o[0], y: o[1], group: o[3], subtype: o[7] })) };
  });
  await sleep(1000);
  const p0 = await pos();
  const list = (objs.objects || []).filter((o) => KIND === 'blue' ? o.group === 3 : (o.group === 4 && (o.subtype & 0x7f) >= 2))
    .sort((a, b) => Math.abs(a.x - p0.x) - Math.abs(b.x - p0.x));
  check(list.length > 0, KIND === 'blue' ? 'the act has a giant ring' : 'the act has a starpost (number 2 or later)', { found: list.length, st: objs.st });
  const t = list[0];
  const zaLevel = await info('zoneact');
  // restart the level just left of it (the swap wish is kept: Tails is player 1 again once the level gives control)
  await engine('debugWarp', [t.x - 0x60, t.y - 0x20]);
  await sleep(3000);
  await levelReady();
  if (!(await swapped())) await swapKey();
  const tails = await waitFor(async () => (await swapped()) && (await info('char1')) === 1, 20000, 200);
  check(tails >= 0, 'Tails is player 1 next to the ' + (KIND === 'blue' ? 'giant ring' : 'starpost'), { t, p: await pos() });
  await shot('01-tails-before');
  const inStage = KIND === 'blue' ? async () => (await gameMode()) === 0x34 : async () => { const z = await zone(); return z >= 0x13 && z <= 0x15; };
  if (KIND === 'blue') {
    for (let i = 0; i < 40 && !(await inStage()); i++) { await poke(0xb010, 2, t.x); await poke(0xb014, 2, t.y); await sleep(40); }
  }
  else {
    await poke(0xfe20, 2, { slots: 20, spheres: 35, gumball: 50 }[KIND]);
    for (let i = 0; i < 10; i++) { await poke(0xb010, 2, t.x); await poke(0xb014, 2, t.y); await sleep(40); }	// the starpost turns
    await sleep(800);
    for (let i = 0; i < 150 && !(await inStage()); i++) { await poke(0xb010, 2, t.x + ((i % 8) - 4) * 6); await poke(0xb014, 2, t.y - 0x30); await sleep(40); }	// into the stars
  }
  const entered = await waitFor(inStage, 20000, 100);
  check(entered >= 0, 'entered the ' + KIND + ' stage', { zoneact: (await info('zoneact')).toString(16), mode: (await gameMode()).toString(16) });
  await sleep(KIND === 'blue' ? 6000 : 4000);
  await shot('02-in-stage');
  const c1 = await info('char1'), c2 = await info('char2');
  if (KIND === 'blue')
    check((await gameMode()) === 0x34, 'in the Blue Sphere stage (screenshot: Sonic in front, Tails behind)', { c1, c2 });
  else
    check(c1 === LEAD, 'Sonic is player 1 in the bonus stage', { c1, c2, sk: await bits() });
  await sleep(2000);
  await shot('03-in-stage-later');
  // leave: the bonus stage as its end does; the Blue Sphere stage is played until a red sphere (turning now and then)
  if (KIND === 'blue') {
    for (let i = 0; i < 90 && (await gameMode()) === 0x34; i++) { if (i % 3 === 2) await tap(i % 6 === 2 ? 'ArrowLeft' : 'ArrowRight', 100); await sleep(1000); }
    await waitFor(async () => (await gameMode()) === 0x48, 10000, 200);
    await sleep(1500);
    await shot('04-results');
    await tap('Enter');
  }
  else
    await engine('debugAction', [4]);
  const back = await waitFor(async () => (await gameMode()) === 0x0c && (await info('zoneact')) === zaLevel, 120000, 250);
  check(back >= 0, 'back in the act', { zoneact: (await info('zoneact')).toString(16) });
  const again = await waitFor(async () => (await swapped()) && (await info('char1')) === 1, 60000, 200);
  await sleep(1500);
  await shot('05-back-tails');
  check(again >= 0, 'Tails is player 1 again in the act', await pos());
}

check(errors.length === 0, 'no console errors', errors.slice(0, 5));
await browser.close();
finish(checks.every((c) => c.ok) ? 0 : 1);
