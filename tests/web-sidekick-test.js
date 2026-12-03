// SPDX-License-Identifier: MIT
// Headless Chrome checks of the Sonic & Tails sidekick switch (#12) in the S1/S2 web build.
// usage: SCENARIO=<name> node tests/web-sidekick-test.js <url> <outdir>   (tools/web-test.sh runs it with WEB_TEST=web-sidekick-test.js)
//   The URL quick-starts a stage as Sonic & Tails (stage=...&player=st), arg=... adds engine test aids (S123Features.cpp,
//   S123Sidekick.cpp: s123warp=, s123swap=, s123sidekick=).
//   basic   T swaps (slot 0 = the controlled character, the camera follows it), Tails runs and Sonic follows (AI), a swap
//           in mid-air, the page's Swap button and its state, swap back to Sonic
//   still   (?sidekick=1, s123swap=, s123rings=) "stands still": Sonic gets no input and stays, comes back when left far behind,
//           stands still again; the setting changed while swapped
//   water   (warped under water) swap under water, both keep moving, air / physics, swap back
//   boss    (warped before a boss) swap in the boss arena, camera, run around, swap back and forth
//   actend  (s123swap=, warped to the sign post / capsule) Tails ends the act; the next act starts with Tails again
//   death   (s123swap=, warp @x:-8) Tails falls out of the level: a life is lost, the act restarts with Tails again
//   sidedeath (s123swap=, warp @x:-8:1) Sonic (sidekick) falls out: no life lost, he comes back
//   fallin  (#31; ?sidekick=1, s123swap=) Sonic stands still, Tails runs away: Sonic comes back by falling in from above the
//           screen (not the fly-in), with a normal falling animation, and lands next to Tails; then he stands still again
//   carry   (#32; s123swap=, AI) Tails flies above Sonic: Sonic jumps up into his arms and is carried (Tails shows his lift
//           animation); down + jump lets him go; caught again, he lets go when Tails lands
//   hud     (#38; s123swap=, s123skip=0, warped to the sign post / capsule) the HUD shows Tails' life icon, the act results
//           "TAILS GOT THROUGH"; the next act's HUD Tails again; after a swap back Sonic's
//   special (#35; s123rings=50, warped onto a starpost (S2, RUN=0) or left of the giant ring (S1)) Tails is player 1, then runs right and
//           jumps into the starpost's stars / the giant ring: the special stage has Sonic first; it is played to its end
//           (fast-forward held, KEYS_SPECIAL=key:ms,... at its start), then the act goes on with Tails as player 1 again
// Probe: Module._s123_info(20 + n) = S123_SidekickInfo(n): 0 bits (1 available, 2 ready, 4 swapped, 8 wanted, 16 ids found),
// 1 swaps, 2 slot 0 character (0 Sonic, 1 Tails), 3/4 sidekick x/y, 5 sidekick character, 6/7 camera centre, 8 rings,
// 9 mode, 10 sidekick flying in, 11 slot 0 type (0 Player Object, 1 Tails Object), 12 sidekick input function (1 none,
// 2 follow AI, 3 other AI steps), 13 sidekick input bits, 14 why a swap is not possible now (S123Sidekick.cpp notReady),
// 15 Sonic falls in (#31), 16 carry (0 no, 1 Sonic jumps into Tails' arms, 2 carried; #32), 17 catches, 18 / 19 Sonic's / Tails'
// animation, 20 Tails flies, 21 carry supported, 22 act results' frames (0 none, 1 Sonic's, 2 Tails'; #38), 23 HUD drawn as Tails.
'use strict';
const fs = require('fs');
const puppeteer = require('puppeteer');
const [url, out] = process.argv.slice(2);
const SCENARIO = process.env.SCENARIO || 'basic';
fs.mkdirSync(out, { recursive: true });
const errors = [], log = [], results = { scenario: SCENARIO, checks: [] };
const finish = (code) => {
  fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n');
  fs.writeFileSync(`${out}/results.json`, JSON.stringify(results, null, 1) + '\n');
  process.exit(code);
};
setTimeout(() => { console.log('WATCHDOG: timed out'); errors.push('watchdog'); finish(3); }, (+process.env.WATCHDOG_S || 300) * 1000);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const INFO = { steps: 0, shown: 1, score: 2, lives: 3, list: 4, pos: 5, stageMode: 11, x: 12, y: 13, gameMode: 15,
               sk: 20, swaps: 21, char0: 22, sx: 23, sy: 24, char1: 25, camx: 26, camy: 27, rings: 28, mode: 29, flyin: 30, type0: 31, input: 32, inbits: 33, why: 34,
               fall: 35, carry: 36, catches: 37, sanim: 38, tanim: 39, tflies: 40, carryok: 41, finish: 42, hudtails: 43 };
const ANI = { stopped: 0, waiting: 1, walking: 5, jumping: 10, hanging: 21, flying: 24, liftDown: 39, liftUp: 40, liftTired: 41, swimLift: 42 };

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
  const infos = async (keys) => { const o = {}; for (const k of keys || Object.keys(INFO)) o[k] = await info(k); return o; };
  const shot = (name) => canvas.screenshot({ path: `${out}/${name}.png` });
  const check = (ok, what, data) => {
    console.log((ok ? 'PASS ' : 'FAIL ') + what + (data !== undefined ? ' ' + JSON.stringify(data) : ''));
    results.checks.push({ ok: !!ok, what, data });
    if (!ok) errors.push('[check] ' + what);
  };
  const tap = async (key, ms = 100) => { await page.keyboard.down(key); await sleep(ms); await page.keyboard.up(key); };
  const hold = async (key, ms) => { await page.keyboard.down(key); await sleep(ms); await page.keyboard.up(key); };
  const waitFor = async (fn, ms, step = 100) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { if (await fn()) return Date.now() - t0; await sleep(step); } return -1; };
  const bits = async () => info('sk');
  const swapped = async () => ((await bits()) & 4) !== 0;
  const readyNow = async () => ((await bits()) & 2) !== 0;
  const pos = async () => infos(['x', 'y', 'sx', 'sy', 'camx', 'camy', 'char0', 'char1', 'type0']);
  const dist = (p) => Math.abs(p.x - p.sx);
  // the camera centre is within the follow window of the controlled character (slot 0)
  const camOn = (p) => Math.abs(p.camx - p.x) < 80 && Math.abs(p.camy - p.y) < 140;
  // in a boss arena the camera is locked: the controlled character is at least on screen
  const onScreen = (p) => Math.abs(p.camx - p.x) <= 212 && Math.abs(p.camy - p.y) <= 120;
  // after a warp of slot 0 the sidekick flies in: wait until it is next to the player
  const sidekickHere = () => waitFor(async () => { const q = await pos(); return dist(q) < 64 && Math.abs(q.y - q.sy) < 64 && !(await info('flyin')); }, 25000, 200);
  const swapKey = async () => {
    if ((await waitFor(readyNow, 5000)) < 0) console.log('not ready: reason ' + (await info('why')));
    await tap('t'); await sleep(250);
  };

  await page.focus('#canvas');
  // in the stage, title card over
  const t0 = await waitFor(async () => ((await bits()) & 1) && (await readyNow()), 30000, 200);
  if (/s123swap=/.test(url)) await waitFor(swapped, 5000, 100); // the test aid swaps a few steps after the title card
  check(t0 >= 0, 'Sonic & Tails stage: the swap is available', await infos(['sk', 'list', 'pos', 'char0', 'char1']));
  const st0 = await page.evaluate(() => Module._s123_state());
  check((st0 & 32) && !(await page.$eval('#swapbtn', (b) => b.hidden)), 'state bit 5 (available) and the page shows the Swap button', st0);

  if (SCENARIO === 'basic') {
    await hold('ArrowRight', 1200);
    await sleep(600);
    let p = await pos();
    check(!(await swapped()) && p.char0 === 0 && p.type0 === 0, 'Sonic is player 1 before the swap', p);
    await shot('01-sonic');
    await swapKey();
    p = await pos();
    check(await swapped(), 'T swaps', await bits());
    check(p.char0 === 1 && p.type0 === 1 && p.char1 === 0, 'slot 0 is Tails (a Tails Object), slot 1 is Sonic', p);
    await sleep(800);
    p = await pos();
    check(camOn(p), 'the camera follows Tails', p);
    await shot('02-swapped');
    const x0 = p.x;
    await hold('ArrowRight', 3000);
    p = await pos();
    check(p.x - x0 > 60, 'Tails runs (player input moves slot 0)', { from: x0, to: p.x });
    check(camOn(p), 'the camera follows Tails while running', p);
    await sleep(1500);
    p = await pos();
    await shot('03-sonic-follows');
    check(dist(p) < 140, 'Sonic follows Tails (game AI)', p);
    // mid-air swap back
    await page.keyboard.down('z');
    await sleep(160);
    const air = await pos();
    await tap('t');
    await sleep(120);
    await page.keyboard.up('z');
    p = await pos();
    check(!(await swapped()) && p.char0 === 0, 'swap back to Sonic in mid-air', { air, now: p });
    await sleep(1500);
    // the page's button
    await page.click('#swapbtn');
    await sleep(400);
    check(await swapped(), 'the Swap button swaps', await bits());
    const cls = await page.$eval('#swapbtn', (b) => b.className + '|' + b.textContent);
    check(cls.startsWith('on'), 'the button shows the swapped state', cls);
    await page.click('#swapbtn');
    await sleep(400);
    check(!(await swapped()), 'the Swap button swaps back', await bits());
    await swapKey();
    check(await swapped(), 'T swaps again', await pos());
    await swapKey();
    check(!(await swapped()) && (await info('char0')) === 0, 'swap back: Sonic is player 1 again', await pos());
    await hold('ArrowRight', 1500);
    await sleep(1500);
    p = await pos();
    check(dist(p) < 160, 'Tails follows Sonic again', p);
    await shot('06-sonic-again');
  }


  if (SCENARIO === 'still') {
    // ?sidekick=1 (the page setting), s123swap= swapped after the title card
    check((await info('mode')) === 1 && (await swapped()), 'stands still mode, Tails is player 1', await infos(['mode', 'sk']));
    await sleep(500);
    let p = await pos();
    check((await info('input')) === 1 && (await info('inbits')) === 0, 'standing Sonic gets no input', await infos(['input', 'inbits']));
    const sx0 = p.sx;
    await page.keyboard.down(process.env.DIR || 'ArrowRight');
    await waitFor(async () => dist(await pos()) > 330, 8000, 100);
    await page.keyboard.up(process.env.DIR || 'ArrowRight');
    await sleep(300);
    p = await pos();
    await shot('01-sonic-stands');
    check(Math.abs(p.sx - sx0) < 24 && !onScreen({ x: p.sx, y: p.sy, camx: p.camx, camy: p.camy }), 'Sonic stands still while Tails runs away (off screen)', { sx0, p });
    // off screen for 4 s: he flies back in next to Tails, then stands still again
    let flew = false;
    const back = await waitFor(async () => { if (await info('flyin')) flew = true; const q = await pos(); return flew && !(await info('flyin')) && dist(q) < 120; }, 15000, 100);
    p = await pos();
    check(back >= 0 && flew, 'left far behind, Sonic comes back next to Tails', { ms: back, p });
    await shot('02-sonic-back');
    await sleep(600);
    const sx1 = (await pos()).sx;
    await hold(process.env.DIR || 'ArrowRight', 700);
    await sleep(600);
    p = await pos();
    const inp = await infos(['input', 'inbits']);
    check(inp.input === 1 && inp.inbits === 0 && Math.abs(p.sx - sx1) < 40, 'back, he stands still again (no input)', { sx1, p, inp });
    // the setting can change while swapped: Sonic follows again
    await page.select('#sidekick', '0');
    await page.focus('#canvas');
    await hold(process.env.DIR || 'ArrowRight', 1500);
    await sleep(1500);
    p = await pos();
    check((await info('input')) >= 2 && p.sx - sx1 > 100, 'switched to AI while swapped: Sonic follows', { sx1, p });
    await shot('03-sonic-follows-again');
  }

  if (SCENARIO === 'fallin') {
    check((await info('mode')) === 1 && (await swapped()), 'stands still mode, Tails is player 1', await infos(['mode', 'sk']));
    await sleep(500);
    const dir = process.env.DIR || 'ArrowRight';
    await shot('00-start');
    await page.keyboard.down(dir);
    await waitFor(async () => dist(await pos()) > 330, 8000, 100);
    await page.keyboard.up(dir);
    // off screen for 4 s: he comes back by falling in from above the screen
    const started = await waitFor(async () => (await info('fall')) === 1, 15000, 50);
    check(started >= 0, 'left far behind, Sonic starts falling back in', await pos());
    const fall = [];
    for (let i = 0; i < 40 && (await info('fall')) === 1; i++) {
      const q = await infos(['x', 'y', 'sx', 'sy', 'camy', 'sanim', 'flyin']);
      fall.push(q);
      if (i % 3 === 0 && i < 24) await shot(`01-fall-${String(i).padStart(2, '0')}`);
      await sleep(60);
    }
    check(fall.length >= 3 && fall.every((q) => q.sanim === ANI.walking), 'he falls in his falling (walking) pose, not curled up', fall.map((q) => q.sanim));
    check(fall.length >= 3 && fall[0].sy < fall[0].camy - 60 && fall.every((q, i) => i === 0 || q.sy >= fall[i - 1].sy),
          'from above the screen, straight down', fall.map((q) => [q.sy, q.camy]));
    const landed = await waitFor(async () => { const q = await pos(); return !(await info('fall')) && dist(q) < 48 && Math.abs(q.y - q.sy) < 8; }, 5000, 50);
    await sleep(700);
    const p = await pos();
    const an = await info('sanim');
    await shot('02-landed');
    check(landed >= 0 && an !== ANI.jumping && an !== ANI.walking, 'he lands next to Tails and stands (normal animation)', { p, an });
    await sleep(300);
    const sx1 = (await pos()).sx;
    await hold(dir, 700);
    await sleep(600);
    const inp = await infos(['input', 'inbits']);
    check(inp.input === 1 && inp.inbits === 0 && Math.abs((await pos()).sx - sx1) < 40, 'then he stands still again', { sx1, p: await pos(), inp });
  }

  if (SCENARIO === 'carry') {
    check((await info('carryok')) === 1, 'the carry is supported (the scripts are as expected)', await info('carryok'));
    await sidekickHere();
    await sleep(1000);
    // Tails flies up and hovers above Sonic (jump, jump again in the air, then a flap now and then)
    const fly = async (ms, keys = []) => {
      const t0 = Date.now();
      for (const k of keys) await page.keyboard.down(k);
      while (Date.now() - t0 < ms) {
        const y = await info('y'), sy = await info('sy');
        if (!(await info('tflies'))) { await tap('z', 120); await sleep(150); await tap('z', 80); }
        else if (sy - y < 70 || (await info('carry')) === 2) await tap('z', 60);
        await sleep(140);
      }
      for (const k of keys) await page.keyboard.up(k);
    };
    let caught = -1, n = 0;
    const t0 = Date.now();
    while (Date.now() - t0 < 20000 && caught < 0) {
      await fly(300);
      if ((await info('carry')) === 1 && n < 8) await shot(`01-jump-in-${n++}`);
      if ((await info('carry')) === 2) caught = Date.now() - t0;
    }
    let p = await pos();
    check(caught >= 0, 'Sonic jumps up into flying Tails\' arms', { caught, p, catches: await info('catches') });
    await shot('02-caught');
    await fly(1800, ['ArrowRight']);
    p = await pos();
    const a = await infos(['carry', 'sanim', 'tanim', 'tflies']);
    await shot('03-carried');
    check(a.carry === 2 && Math.abs(p.sx - p.x) <= 1 && Math.abs(p.sy - p.y - 31) <= 1, 'Tails carries Sonic (Sonic hangs 31 px below Tails)', { p, a });
    check(a.sanim === ANI.hanging && [ANI.liftUp, ANI.liftDown, ANI.liftTired, ANI.swimLift].includes(a.tanim), 'hanging / lift animations', a);
    // down + jump: he lets go
    await page.keyboard.down('ArrowDown');
    await tap('z', 80);
    await page.keyboard.up('ArrowDown');
    await sleep(150);
    const r = await infos(['carry', 'sy', 'y', 'sanim']);
    await shot('04-let-go');
    check(r.carry !== 2, 'down + jump: Sonic lets go', r);
    await sleep(400);
    p = await pos();
    check(p.sy - p.y > 40 && (await info('carry')) !== 2, 'he drops away from Tails', p);
    // caught again, then Tails lands: Sonic lets go
    const again = await waitFor(async () => { await fly(250); return (await info('carry')) === 2; }, 20000, 10);
    check(again >= 0, 'caught again', await pos());
    const down = await waitFor(async () => !(await info('tflies')), 20000, 100);
    // (the AI copies the player's jumps: wait until both stand)
    await waitFor(async () => { const q = await pos(); return Math.abs(q.sy - q.y) < 24 && !(await info('carry')); }, 5000, 100);
    p = await pos();
    const l = await infos(['carry', 'sanim', 'tanim']);
    await shot('05-landed');
    check(down >= 0 && l.carry === 0 && dist(p) < 48 && Math.abs(p.sy - p.y) < 48, 'Tails lands: Sonic lets go, next to him', { p, l });
    check((await info('catches')) >= 2, 'two catches', await info('catches'));
  }

  if (SCENARIO === 'hud') {
    check(await swapped(), 'Tails is player 1 (s123swap)', await pos());
    check((await info('hudtails')) === 1 && (await info('finish')) === 2, 'HUD and act results set up for Tails', await infos(['hudtails', 'finish']));
    await shot('01-hud-tails');
    const pos0 = await info('pos');
    if (process.env.ACTEND_KEYS) for (const k of process.env.ACTEND_KEYS.split(',')) { const [key, ms] = k.split(':'); await hold(key, +ms); }
    // the act results ("TAILS GOT THROUGH") with the skip off
    for (let i = 0; i < 30 && (await info('pos')) === pos0; i++) { await shot(`02-actend-${String(i).padStart(2, '0')}`); await sleep(600); }
    const again = await waitFor(async () => (await info('pos')) !== pos0 && (await swapped()) && (await info('char0')) === 1, 90000, 200);
    await sleep(800);
    check(again >= 0 && (await info('hudtails')) === 1, 'next act: Tails again, HUD as Tails', await infos(['pos', 'hudtails', 'finish']));
    await shot('03-next-act-hud');
    await swapKey();
    await sleep(300);
    check(!(await swapped()) && (await info('hudtails')) === 0 && (await info('finish')) === 1, 'swapped back: HUD and act results Sonic\'s', await infos(['sk', 'hudtails', 'finish']));
    await shot('04-hud-sonic');
  }

  if (SCENARIO === 'water') {
    const water = +(process.env.WATER || 0);
    await waitFor(async () => (await info('y')) > water, 10000, 100);
    await sleep(500);
    check((await sidekickHere()) >= 0, 'Tails flew in next to Sonic after the warp', await pos());
    let p = await pos();
    check(p.y > water, 'Sonic is under water', { p, water });
    await swapKey();
    p = await pos();
    check(await swapped() && p.char0 === 1, 'swap under water', p);
    const x0 = p.x;
    await hold('ArrowLeft', 1500);
    await page.keyboard.down('z'); await sleep(300); await page.keyboard.up('z');
    await sleep(1200);
    p = await pos();
    await shot('01-tails-underwater');
    check(Math.abs(p.x - x0) > 40 && p.y > water && camOn(p), 'Tails moves under water, the camera follows', { x0, p });
    await sleep(2000);
    p = await pos();
    check(dist(p) < 200, 'Sonic follows under water', p);
    await swapKey();
    check(!(await swapped()), 'swap back under water', await pos());
    await sleep(1500);
    await shot('02-sonic-underwater');
  }

  if (SCENARIO === 'boss') {
    await waitFor(async () => (await info('x')) > 5000, 10000, 100);
    await sleep(500);
    await sidekickHere();
    await swapKey();
    check(await swapped(), 'swap before the boss', await pos());
    // walk into the arena (the boss starts when the camera reaches it)
    await hold('ArrowRight', +(process.env.WALK || 2500));
    await sleep(2500);
    let p = await pos();
    await shot('01-tails-boss');
    check(onScreen(p), 'the camera keeps Tails on screen in the (locked) arena', p);
    for (let i = 0; i < 4; i++) {
      await page.keyboard.down('z'); await sleep(200); await page.keyboard.up('z');
      await hold(i % 2 ? 'ArrowLeft' : 'ArrowRight', 500);
      await swapKey();
    }
    await sleep(1000);
    p = await pos();
    await shot('02-after-swaps');
    check((await info('swaps')) >= 4, 'several swaps in the boss arena', await infos(['swaps', 'sk']));
    check(onScreen(p) && p.char0 === 1, 'camera on the controlled character', p);
  }

  if (SCENARIO === 'actend') {
    // s123swap= swapped right after the title card, the warp put Tails at the sign post / capsule
    const pos0 = await info('pos');
    check(await swapped(), 'Tails is player 1 (s123swap)', await pos());
    if (process.env.ACTEND_KEYS) for (const k of process.env.ACTEND_KEYS.split(',')) { const [key, ms] = k.split(':'); await hold(key, +ms); }
    await sleep(1500);
    await shot('01-actend');
    const next = await waitFor(async () => (await info('pos')) !== pos0, 60000, 250);
    check(next >= 0, 'Tails ended the act: the next stage loads', { ms: next, pos: await info('pos') });
    // the new act: Sonic is created as player 1, then the switch gives you Tails again once the title card is over
    const loaded = await waitFor(async () => !(await swapped()) && (await info('char0')) === 0, 20000, 100);
    check(loaded >= 0, 'the new act starts with Sonic as player 1 (as the game creates it)', await pos());
    const again = await waitFor(async () => (await swapped()) && (await info('char0')) === 1, 30000, 200);
    await sleep(500);
    await shot('02-next-act');
    check(again >= 0, 'the next act starts with Tails again', await pos());
  }

  if (SCENARIO === 'special') {
    const pos0 = await info('pos');
    const noSwap = !!process.env.NOSWAP; // baseline: the same run as Sonic
    await sidekickHere();
    if (!noSwap && !(await swapped())) await swapKey();
    const tails = await waitFor(async () => noSwap || ((await swapped()) && (await info('char0')) === 1), 10000, 100);
    check(tails >= 0, 'Tails is player 1 before the special stage', await pos());
    await shot('01-tails-before');
    // run right into the giant ring / up to the starpost, jumping (the starpost's stars float above it)
    const inSpecial = async () => (await info('list')) === 3;
    const run = process.env.RUN !== '0'; // RUN=0: warped onto the starpost, jump in place
    for (let i = 0; i < 40 && !(await inSpecial()); i++) {
      if (run) {
        await page.keyboard.down('ArrowRight');
        await sleep(i < 3 ? 400 : 150);
        await page.keyboard.up('ArrowRight');
      }
      if (i >= 3) await tap('z', 250);
      await sleep(250);
    }
    const entered = await waitFor(inSpecial, 20000, 100);
    check(entered >= 0, 'the special stage loads', await infos(['list', 'pos', 'stageMode']));
    await sleep(5000);
    await shot('02-special');
    check(!(await swapped()), 'no swap in the special stage', await bits());
    if (process.env.KEYS_SPECIAL) for (const k of process.env.KEYS_SPECIAL.split(',')) { const [key, ms] = k.split(':'); await hold(key, +ms); }
    await sleep(3000);
    await shot('03-special-later');
    // play it to its end, fast
    await page.keyboard.down('Tab');
    const left = await waitFor(async () => (await info('list')) === 1, +(process.env.SPECIAL_MS || 240000), 500);
    await page.keyboard.up('Tab');
    check(left >= 0, 'the special stage ends: back to the zone', await infos(['list', 'pos']));
    const again = await waitFor(async () => noSwap || ((await swapped()) && (await info('char0')) === 1), 60000, 200);
    await sleep(800);
    await shot('04-back-tails');
    check(again >= 0, 'the act goes on with Tails as player 1 again', { ...(await pos()), pos0, posNow: await info('pos') });
  }

  if (SCENARIO === 'death' || SCENARIO === 'sidedeath') {
    const lives0 = await info('lives');
    check(await swapped(), 'Tails is player 1 (s123swap)', await pos());
    if (SCENARIO === 'death') {
      const lost = await waitFor(async () => (await info('lives')) < lives0, 20000, 100);
      check(lost >= 0, 'Tails falls out of the level: a life is lost', { lives0, lives: await info('lives') });
      await shot('01-tails-died');
      const again = await waitFor(async () => (await swapped()) && (await info('char0')) === 1 && ((await bits()) & 2), 30000, 200);
      await sleep(500);
      await shot('02-restart-as-tails');
      check(again >= 0, 'the act restarts with Tails again', await pos());
    }
    else {
      await sleep(6000);
      check((await info('lives')) === lives0, 'Sonic (sidekick) fell out: no life lost', { lives0, lives: await info('lives') });
      const back = await waitFor(async () => { const q = await pos(); return dist(q) < 140 && Math.abs(q.y - q.sy) < 140 && !(await info('flyin')); }, 20000, 200);
      await shot('01-sonic-back');
      check(back >= 0, 'Sonic comes back next to Tails', await pos());
    }
  }

  const final = await infos();
  results.final = final;
  console.log('final ' + JSON.stringify(final));
  results.errors = errors;
  check(errors.filter((e) => !e.startsWith('[check]')).length === 0, 'no console errors', errors);
  await browser.close();
  finish(errors.length ? 1 : 0);
})().catch((e) => { console.log('ERROR ' + (e.stack || e)); errors.push(String(e)); finish(2); });
