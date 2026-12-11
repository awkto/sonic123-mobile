// SPDX-License-Identifier: MIT
// Headless Chrome checks of the Sonic 3 alone / Sonic & Knuckles alone rules (#28) in the S3&K (A.I.R.) web build.
//   AIR_TEST=$PWD/tests/air-modes-test.mjs SCENARIO=<name> tools/air/web-serve-test.sh "<query>"
//   sk-knuckles  "?game=sk&char=knuckles"   S&K alone flag set, Knuckles' own intro in Mushroom Hill 1 (Egg Robo, bomb)
//   sk-slot      "?args=-s123game=sk,-s123slot=0,-s123chars=1,-s123zone=6"   the app's S&K entry, new game in slot 0 as Sonic:
//                Mushroom Hill 1, a giant ring leads to a Chaos Emerald special stage with no emeralds, the emerald is
//                awarded and saved in the S&K slot file only; a star post with 20 rings leads to the Slot Machine; then the
//                slot is continued (page reload) with its emerald and the S&K rules
//   s3           "?game=s3&stage=hcz1&char=sonic"   no stars at a star post below 50 rings, the Gumball Machine with 65,
//                a giant ring leads to a Sonic 3 special stage and awards a Chaos Emerald
//   s3k          "?stage=hcz1&char=sonic"   for comparison: 65 rings at a star post lead to the Slot Machine in S3&K
//   s3-end       "?args=-s123game=s3,-s123slot=2,-s123chars=0,-s123testfinish=120"   the app's Sonic 3 entry: Launch Base 2
//                finished (test aid) -> the slot is complete, the ending plays (zone 0x0d01) and ends with the app's
//                "game over, Sonic 3 complete" state
//   sk-end       "?args=-s123game=sk,-s123slot=1,-s123chars=1,-s123zone=12"  (#38) the app's S&K entry, its endings; env CHAR=sonic|knuckles
//                (Knuckles: -s123chars=3,-s123zone=11), EMERALDS=0|7. With 7 the slot is given all 7 Chaos Emeralds (no Super Emeralds) and
//                continued: Super form with 50 rings (not Hyper). Sonic: the Death Egg's final boss (0x1700, test aid sonic123_debugNextZone)
//                is defeated (test aid sonic123_debugAction(6): the boss's own code after the last hit) -> with 7 emeralds Doomsday (0x0c00,
//                Super Sonic, its boss defeated the same way), else straight -> the ending (0x0d01); Knuckles: Sky Sanctuary's Mecha Sonic
//                fight is played with the boss weakened to one hit per phase -> his ending. Checks: ending type (bad / good), the "Sonic & Knuckles" logo at the end (not S3&K's), no call into
//                untranslated code, the app's "complete" state afterwards, the slot saved as complete (status 1 bad / 2 good)
//   sk-hpz       "?args=-s123game=sk,-s123slot=0,-s123chars=1,-s123zone=6"  (#38) the first giant ring of Mushroom Hill 1 (Hidden Palace
//                shrine) lies behind S&K alone's left border at the start: it cannot be reached, as on the cartridge
//   s3k-end      same as sk-end (CHAR, EMERALDS) for the app's S3&K entry ("-s123game=s3k"): the S3&K logo, the run ends without "complete"
//   noflightassist  (#49) "?args=-s123game=s3k,-s123slot=0,-s123chars=0,-s123opt=noflightassist"  Sonic & Tails: the CPU Tails sent off screen
//                still flies back in (the game's fly-in, flight states seen, he ends next to Sonic) with the option, as in the control run
//                (env EXPECT_ASSIST=1 is only a label for the run without the option: both must fly in); afterwards, with the option, he never
//                enters a flight state while Sonic runs and jumps around (Tails Assist offered with Up + jump is ignored); Tails as the lead
//                (T swaps) still starts his flight
//   jumpvol      (#48, #60) "?args=-s123game=s3k,-s123slot=-1,-s123chars=1,-s123jumpvol=N"  (WANT_VOL=N) settings read back (sonic123_getJumpVolume) and live changes
//   emeralds     (#66) "?args=-s123game=s3k,-s123slot=-1,-s123chars=1"  sonic123_getEmeralds(): the emerald table is poked (0xffffffb2 + i: bit 0 Chaos,
//                bit 1 Super) and read back as bits 0-6 Chaos, bits 8-14 Super
//   liveassist   (#67) "?args=-s123game=s3k,-s123slot=0,-s123chars=0"  Sonic & Tails: sonic123_setNoFlightAssist(1) in the middle of the act, the CPU Tails sent off screen
//                still flies in; switched off again, he does too
// Probe: Module._sonic123_debugInfo(n) (sonic3air/sonic123/Features.cpp), _sonic123_debugPoke / _debugWarp / _debugAction.
import puppeteer from 'puppeteer-core';
import fs from 'node:fs';

const [url, shots, chromeArg] = process.argv.slice(2);
const SCENARIO = process.env.SCENARIO || 'sk-knuckles';
fs.mkdirSync(shots, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const errors = [], log = [], checks = [];
const finish = async (code) => {
  fs.writeFileSync(`${shots}/console.txt`, log.join('\n') + '\n');
  fs.writeFileSync(`${shots}/results.json`, JSON.stringify({ scenario: SCENARIO, checks, errors }, null, 1) + '\n');
  try { await browser.close(); } catch (e) { /* gone */ }
  process.exit(code);
};
setTimeout(() => { console.log('WATCHDOG: timeout'); finish(3); }, (parseInt(process.env.TIMEOUT_MIN || '20')) * 60 * 1000);

const browser = await puppeteer.launch({
  executablePath: chromeArg || process.env.CHROME, headless: 'new',
  args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
         '--autoplay-policy=no-user-gesture-required', '--window-size=1280,720'],
  defaultViewport: { width: 1280, height: 720 }, protocolTimeout: 10 * 60 * 1000,
});
const page = await browser.newPage();
page.on('console', (m) => { log.push(`[${m.type()}] ${m.text()}`); if (m.type() === 'error') errors.push(m.text()); });
page.on('pageerror', (e) => errors.push('pageerror: ' + e.message));

const engine = (fn, args = []) => page.evaluate((fn, args) => { const f = window.Module && Module['_sonic123_' + fn]; return typeof f === 'function' ? f(...args) : null; }, fn, args);
const INFO = { lives: 2, zoneact: 5, mode: 6, rings: 10, apparent: 11, x: 15, y: 16, camx: 19, camy: 20, lockon: 32, chaos: 33, superem: 34,
               chars: 35, ending: 36, skbs: 37, bridge: 38 };
const info = (k) => engine('debugInfo', [INFO[k]]);
const infos = async (keys) => { const o = {}; for (const k of keys) o[k] = await info(k); return o; };
const hex = (v) => (v == null ? v : '0x' + v.toString(16).padStart(4, '0'));
const poke = (addr, bytes, value) => engine('debugPoke', [addr, bytes, value]);
const shot = (name) => page.screenshot({ path: `${shots}/${name}.png` });
const check = (ok, what, data) => { console.log((ok ? 'PASS ' : 'FAIL ') + what + (data !== undefined ? ' ' + JSON.stringify(data) : '')); checks.push({ ok: !!ok, what, data }); };
const focus = () => page.focus('#canvas');
const hold = async (k, ms) => { await focus(); await page.keyboard.down(k); await sleep(ms); await page.keyboard.up(k); };
const waitFor = async (fn, ms, step = 100) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { if (await fn()) return Date.now() - t0; await sleep(step); } return -1; };
const inLevel = async (za) => (await info('mode')) === 0x0c && (za === undefined || (await info('zoneact')) === za);
// Level running and the player controllable (Features: bit 2 = in a normal level)
const levelReady = (ms = 180000) => waitFor(async () => ((await engine('getState')) & 4) !== 0 && (await info('mode')) === 0x0c, ms, 250);

async function load(u) {
  await page.goto(u, { waitUntil: 'load' });
  await page.waitForFunction(() => { const c = document.getElementById('canvas'); return c && c.width > 0 && document.getElementById('status').offsetParent === null; },
    { timeout: 10 * 60 * 1000, polling: 1000 });
}

// The level's objects from the level map (sonic3air/sonic123/Map.cpp): [x, y, name, group, state, stamp, type, subtype, flip]
async function mapObjects() {
  await focus();
  await page.keyboard.press('m');
  const ok = await waitFor(() => page.evaluate(() => !!(window.sonic123MapView && window.sonic123MapView.info)), 20000);
  const r = await page.evaluate(() => { const i = window.sonic123MapView.info; return { groups: i.groups, names: i.names, objects: i.objects }; });
  await sleep(300);
  await page.keyboard.press('m');
  await waitFor(() => page.evaluate(() => !window.sonic123MapView), 10000);
  await sleep(500);
  if (ok < 0) return [];
  const g = (name) => r.groups.indexOf(name);
  return r.objects.map((o) => ({ x: o[0], y: o[1], name: r.names[o[2]], group: r.groups[o[3]], state: o[4], type: o[6], subtype: o[7] }))
    .filter((o) => o.group === 'giantrings' || o.group === 'checkpoints' || g(o.group) >= 0);
}

// Keep the player at (x, y) for a while (object collisions happen on the way)
async function pin(x, y, ms) {
  const t0 = Date.now();
  while (Date.now() - t0 < ms) {
    await poke(0xb010, 2, x); await poke(0xb014, 2, y);
    await poke(0xb018, 2, 0); await poke(0xb01a, 2, 0);
    await sleep(30);
  }
}

// Into a giant ring: warp next to it, then hold the player in it until the special stage starts (game mode 0x34)
async function enterGiantRing(ring) {
  await engine('debugWarp', [ring.x, ring.y]);
  await sleep(1500);
  await levelReady(30000);
  let t = -1;
  for (let i = 0; i < 6 && t < 0; i++) {
    await pin(ring.x, ring.y, 1500);
    t = await waitFor(async () => (await info('mode')) === 0x34 || (await info('mode')) === 0xb4, 2000);
  }
  return t >= 0;
}

// Win the special stage: as collecting the last blue sphere (stage exit state 1), then back in the level
async function winSpecialStage(name) {
  await waitFor(async () => (await info('mode')) === 0x34, 20000);
  await sleep(4000);
  await shot(name + '-stage');
  await poke(0xe44c, 1, 1);
  const back = await waitFor(async () => inLevel(), 90000, 250);
  await sleep(1000);
  return back >= 0;
}

// Star post with the given ring count: touch it, then catch the stars; returns the zone/act it led to
async function starPost(post, rings, name) {
  await engine('debugWarp', [post.x - 0x60, post.y]);
  await sleep(1500);
  await levelReady(30000);
  await poke(0xfe20, 2, rings);
  await sleep(200);
  await pin(post.x, post.y, 600);
  await sleep(500);
  await shot(name + '-starpost');
  const before = await info('zoneact');
  // The stars circle above the post
  for (const [dx, dy] of [[0, -0x30], [-0x10, -0x38], [0x10, -0x38], [0, -0x40], [-0x18, -0x30], [0x18, -0x30], [0, -0x28]]) {
    await pin(post.x + dx, post.y + dy, 700);
    if ((await info('zoneact')) !== before || (await info('mode')) !== 0x0c) break;
  }
  await waitFor(async () => (await info('zoneact')) !== before && await inLevel(), 30000, 250);
  await sleep(2500);
  const za = await info('zoneact');
  await shot(name + '-bonus');
  return za;
}

// Star posts the warp (checkpoint 1) leaves usable: number 2 and up, in order
const usablePosts = (objs) => objs.filter((o) => o.group === 'checkpoints' && (o.subtype & 0x7f) >= 2).sort((a, b) => (a.subtype & 0x7f) - (b.subtype & 0x7f));
const firstUnused = (list, filter = () => true) => list.find((o) => o.state !== 2 && filter(o));

// ---------------------------------------------------------------------------------------------------------------------
await load(url);
await sleep(1500);

if (SCENARIO === 'sk-knuckles') {
  const t = await waitFor(async () => inLevel(0x0700), 120000, 100);
  check(t >= 0, 'Mushroom Hill 1 started', await infos(['zoneact', 'chars']));
  check((await info('lockon')) !== 0, 'S&K alone flag (global.lock_on_state) is set', hex(await info('lockon')));
  // The intro: Knuckles chilling, the bomb falls, explosion, Egg Robo flies in and away
  const xs = [];
  for (let i = 0; i < 14; i++) {
    await shot(`sk-knuckles-intro-${String(i).padStart(2, '0')}`);
    xs.push(await infos(['x', 'y', 'camx', 'camy']));
    await sleep(1500);
  }
  check(xs[0].camx >= 0x0500 && xs[0].camx <= 0x0580 && xs[0].camy === 0x0948, 'camera at the S&K intro spot (MHZ 1, 0x540..0x560 / 0x948)', xs[0]);
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 'sk-slot') {
  const t = await waitFor(async () => inLevel(0x0700), 120000, 100);
  check(t >= 0, 'S&K slot 0, new game: Mushroom Hill 1', await infos(['zoneact', 'chars', 'lives']));
  await sleep(1200);
  await shot('sk-slot-00-titlecard');
  check((await info('lockon')) !== 0, 'S&K alone flag set', hex(await info('lockon')));
  check((await info('chaos')) === 0 && (await info('superem')) === 0, 'no emeralds at the start', await infos(['chaos', 'superem']));
  await levelReady();
  await sleep(1500);
  await shot('sk-slot-01-start');
  const objs = await mapObjects();
  const rings = objs.filter((o) => o.group === 'giantrings'), posts = usablePosts(objs);
  console.log('giant rings', JSON.stringify(rings), 'star posts', posts.length);
  const ring = firstUnused(rings, (o) => (o.subtype & 0x80) === 0);
  check(!!ring, 'Mushroom Hill 1 has a giant ring', ring);
  if (ring) {
    const entered = await enterGiantRing(ring);
    check(entered, 'giant ring with 0 emeralds -> special stage', await infos(['mode', 'zoneact', 'chaos', 'skbs', 'lockon']));
    check((await info('skbs')) === 0, 'a Chaos Emerald stage (sk_bluespheres 0; S&K layouts as the S&K alone flag is set)', await info('skbs'));
    const back = await winSpecialStage('sk-slot-02');
    check(back, 'back in Mushroom Hill after the special stage', await infos(['zoneact', 'mode']));
    const em = await infos(['chaos', 'superem']);
    check(em.chaos === 1 && em.superem === 0, 'a Chaos Emerald is awarded (no Super Emeralds in S&K alone)', em);
    await shot('sk-slot-03-back');
  }
  // The slot files: S&K's has the emerald, S3&K's and Sonic 3's are untouched
  const files = await page.evaluate(() => {
    const out = {};
    const walk = (d) => { for (const n of FS.readdir(d)) { if (n === '.' || n === '..') continue; const p = d + '/' + n; const s = FS.stat(p); if (FS.isDir(s.mode)) walk(p); else if (/slots-/.test(n)) out[p] = Array.from(FS.readFile(p).slice(0, 0x50)); } };
    try { walk('/sonic3air/savedata'); } catch (e) { out.error = String(e); }
    return out;
  });
  const sk = Object.keys(files).find((p) => p.endsWith('slots-sk.bin'));
  check(!!sk, 'the S&K slot file exists', Object.keys(files));
  if (sk) {
    const s = files[sk];
    const emeraldBits = (s[6] << 8) | s[7];
    check(s[0] === 0 && s[3] === 6 && emeraldBits !== 0, 'slot 0: in use, Mushroom Hill (zone index 6), emerald bits saved', { b0: s[0], zone: s[3], emeraldBits: hex(emeraldBits), chars: s[2] >> 4 });
  }
  check(!Object.keys(files).some((p) => p.endsWith('slots-s3k.bin') || p.endsWith('slots-s3.bin')), 'no S3&K / Sonic 3 slot file written', Object.keys(files));
  // Star post: 20 rings -> Slot Machine (S&K alone: Slot Machine and Glowing Spheres only)
  const post = firstUnused(posts);
  if (post) {
    const za = await starPost(post, 20, 'sk-slot-04');
    check(za === 0x1500, 'S&K star post with 20 rings -> Slot Machine bonus stage (0x1500)', hex(za));
  }
  // Continue the slot (as the app does after a restart)
  await page.evaluate(() => new Promise((r) => FS.syncfs(false, () => r())));
  await load(url.replace(/,-s123chars=\d+/, '').replace(/,-s123zone=\d+/, ''));
  const t2 = await waitFor(async () => inLevel(), 120000, 100);
  const c = await infos(['zoneact', 'chaos', 'lockon', 'chars']);
  check(t2 >= 0 && c.zoneact === 0x0700 && c.chaos === 1 && c.lockon !== 0, 'slot continued: Mushroom Hill, 1 Chaos Emerald, S&K rules', c);
  await sleep(3000);
  await shot('sk-slot-05-continued');
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 's3' || SCENARIO === 's3k') {
  const t = await levelReady();
  check(t >= 0, 'level started', await infos(['zoneact', 'chars', 'lockon']));
  check((await info('lockon')) === 0, 'no S&K alone flag', await info('lockon'));
  await sleep(1500);
  await shot(`${SCENARIO}-00-start`);
  const objs = await mapObjects();
  const posts = usablePosts(objs), rings = objs.filter((o) => o.group === 'giantrings');
  console.log('giant rings', JSON.stringify(rings), 'star posts', JSON.stringify(posts));
  if (SCENARIO === 's3') {
    const p1 = posts[0], p2 = posts[1];
    if (p1) {
      const za = await starPost(p1, 25, 's3-01');
      check(za === 0x0100 || (za >> 8) === 0x01, 'Sonic 3: 25 rings at a star post -> no stars, still in the level', hex(za));
    }
    if (p2) {
      const za = await starPost(p2, 65, 's3-02');
      check(za === 0x1300, 'Sonic 3: 65 rings -> Gumball Machine (0x1300; S3&K would give the Slot Machine)', hex(za));
    }
    // Back to the level for the giant ring
    await load(url);
    await levelReady();
    await sleep(1000);
    const ring = firstUnused(rings, (o) => (o.subtype & 0x80) === 0);
    check(!!ring, 'the act has a giant ring', ring);
    if (ring) {
      const entered = await enterGiantRing(ring);
      check(entered, 'giant ring -> special stage', await infos(['mode', 'skbs', 'chaos']));
      const back = await winSpecialStage('s3-03');
      const em = await infos(['chaos', 'superem', 'zoneact']);
      check(back && em.chaos === 1, 'a Chaos Emerald is awarded', em);
      await shot('s3-04-back');
    }
  } else {
    const p = posts[1] || posts[0];
    if (p) {
      const za = await starPost(p, 65, 's3k-01');
      check(za === 0x1500, 'S3&K: 65 rings at a star post -> Slot Machine (0x1500)', hex(za));
    }
  }
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 's3-end') {
  // New game in the Sonic 3 slot 2 (Angel Island 1 with its intro); the test aid finishes Launch Base 2 120 frames into the level
  const t = await waitFor(async () => (await info('zoneact')) === 0x0d01, 240000, 250);
  check(t >= 0, 'after Launch Base 2: the ending (zone 0x0d01) instead of Mushroom Hill', await infos(['zoneact', 'mode', 'chars']));
  await engine('setFastForwardSpeed', [4]);
  let i = 0, ended = -1;
  const t0 = Date.now();
  while (Date.now() - t0 < 14 * 60 * 1000) {
    await engine('setFastForwardHeld', [1]);
    if (i % 8 === 0) await shot(`s3-end-${String(i / 8).padStart(2, '0')}`);
    i++;
    const b = await info('bridge');
    if (b & 2) { ended = b; break; }
    await sleep(2500);
  }
  await engine('setFastForwardHeld', [0]);
  await shot('s3-end-zz-final');
  check(ended >= 0 && (ended & 8) !== 0, 'the run ends after the ending with "Sonic 3 complete" (bridge state bits 1 and 3)', ended);
  const slot = await page.evaluate(() => {
    const walk = (d) => { for (const n of FS.readdir(d)) { if (n === '.' || n === '..') continue; const p = d + '/' + n; const s = FS.stat(p); if (FS.isDir(s.mode)) { const r = walk(p); if (r) return r; } else if (n === 'slots-s3.bin') return Array.from(FS.readFile(p).slice(0, 0x50)); } return null; };
    return walk('/sonic3air/savedata');
  });
  check(slot && (slot[20] & 0x03) !== 0 && slot[23] === 6, 'Sonic 3 slot 2 is saved as complete (after Launch Base)', slot && { b0: slot[20], zone: slot[23] });
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 'sk-end' || SCENARIO === 's3k-end') {
  // #38: the endings. Logo objects (update 0x05f1f6) by their mappings: S&K logo 0x060644 (fn05f1ac), S3&K logo 0x060672 (fn05f20a)
  const SK = SCENARIO === 'sk-end', KNUX = (process.env.CHAR || 'sonic') === 'knuckles', SEVEN = process.env.EMERALDS === '7';
  const tag = `${SCENARIO}-${KNUX ? 'knuckles' : 'sonic'}-${SEVEN ? 7 : 0}`;
  const peek = (a, b) => engine('debugPeek', [a, b]);
  const slotNo = parseInt((url.match(/s123slot=(\d)/) || [0, 1])[1]);
  const gameFile = SK ? 'slots-sk.bin' : 'slots-s3k.bin';
  const slotFile = () => page.evaluate((name) => {
    const walk = (d) => { for (const n of FS.readdir(d)) { if (n === '.' || n === '..') continue; const p = d + '/' + n; const s = FS.stat(p); if (FS.isDir(s.mode)) { const r = walk(p); if (r) return r; } else if (n === name) return p; } return null; };
    const p = walk('/sonic3air/savedata'); return p ? { path: p, data: Array.from(FS.readFile(p)) } : null;
  }, gameFile);
  const logos = () => page.evaluate(() => { const r = []; for (let a = 0xb000; a < 0xcfcc; a += 0x4a) { if ((Module._sonic123_debugPeek(a, 4) >>> 0) === 0x05f1f6) r.push((Module._sonic123_debugPeek(a + 0x0c, 4) >>> 0)); } return r; });
  // Play a boss fight with weakened bosses: every object with hits left (byte 0x29, 1..16) gets 1 hit left, and the player (kept
  // alive with 50 rings) is put rolling into the ones with an enemy collision category until the fight is over (done()) or the time is up
  const fightBoss = async (done, ms, name) => {
    const t0 = Date.now(); let rams = 0;
    {
    while (Date.now() - t0 < ms) {
      if (await done()) return { ok: true, rams, s: Math.round((Date.now() - t0) / 1000) };
      await poke(0xfe20, 2, 50);
      const targets = await page.evaluate(() => { const r = []; const P = Module._sonic123_debugPeek, W = Module._sonic123_debugPoke; for (let a = 0xb094; a < 0xcfcc; a += 0x4a) { const f = P(a + 0x28, 1), h = P(a + 0x29, 1); if (!P(a, 4) || h === 0 || h > 16) continue; W(a + 0x29, 1, 1); if (f !== 0 && (f & 0xc0) === 0) r.push(a); } return r; });
      for (const a of targets.slice(0, 2)) {
        const t1 = Date.now();
        while (Date.now() - t1 < 500) {
          await page.evaluate((a) => { const P = Module._sonic123_debugPeek, W = Module._sonic123_debugPoke; W(0xb010, 2, P(a + 0x10, 2)); W(0xb014, 2, P(a + 0x14, 2)); W(0xb020, 1, 2); W(0xb02a, 1, P(0xb02a, 1) | 6); }, a);
          await sleep(20);
        }
        rams++;
      }
      if ((Date.now() - t0) % 20000 < 600) await shot(`${tag}-${name}-${String(Math.floor((Date.now() - t0) / 20000)).padStart(2, '0')}`);
      await sleep(400);
    }
    return { ok: false, rams };
    }
  };
  const unhooked = () => log.filter((l) => /no script function at address/.test(l)).map((l) => l.replace(/.*address /, ''));

  let t = await waitFor(async () => inLevel(), 180000, 250);
  check(t >= 0, 'new game in the slot started', await infos(['zoneact', 'chars', 'lockon', 'chaos', 'superem']));
  check(SK ? (await info('lockon')) !== 0 : (await info('lockon')) === 0, SK ? 'S&K alone flag set' : 'no S&K alone flag', hex(await info('lockon')));
  if (SEVEN) {
    // All 7 Chaos Emeralds in the slot (state 1 each, as the special stages leave them), then continue it as the app does
    await sleep(3000);
    await page.evaluate((name, slot) => {
      const walk = (d) => { for (const n of FS.readdir(d)) { if (n === '.' || n === '..') continue; const p = d + '/' + n; const s = FS.stat(p); if (FS.isDir(s.mode)) { const r = walk(p); if (r) return r; } else if (n === name) return p; } return null; };
      const p = walk('/sonic3air/savedata'); const d = FS.readFile(p); d[slot * 10 + 6] = 0x55; d[slot * 10 + 7] = 0x54; FS.writeFile(p, d);
      return new Promise((r) => FS.syncfs(false, () => r()));
    }, gameFile, slotNo);
    await load(url.replace(/,-s123chars=\d+/, '').replace(/,-s123zone=\d+/, ''));
    t = await waitFor(async () => inLevel(), 180000, 250);
    const em = await infos(['zoneact', 'chaos', 'superem', 'chars']);
    check(t >= 0 && em.chaos === 7 && em.superem === 0, 'slot continued with all 7 Chaos Emeralds, no Super Emeralds', em);
    // Super form: 50 rings, jump, then the Super button (A.I.R.'s Y, key W) or jump again in mid-air
    await levelReady(60000);
    await sleep(2500);
    for (let k = 0; k < 4 && (await peek(0xfe19, 1)) === 0; k++) {
      await poke(0xfe20, 2, 50);
      await sleep(200);
      await hold('KeyA', 150); await sleep(150); await hold(k % 2 ? 'KeyA' : 'KeyW', 120);
      await waitFor(async () => (await peek(0xfe19, 1)) !== 0, 2500);
    }
    await sleep(1500);
    const sup = await peek(0xfe19, 1);
    await shot(`${tag}-01-super`);
    check(sup === 1, KNUX ? 'Super Knuckles with 50 rings (not Hyper)' : 'Super Sonic with 50 rings (not Hyper)', { superActive: sup });
  }
  await sleep(2000);
  await shot(`${tag}-00-start`);

  // The final boss sequence
  if (!KNUX) {
    await engine('debugNextZone', [0x1700]);
    t = await waitFor(async () => (await info('zoneact')) === 0x1700 && await inLevel(), 60000, 250);
    check(t >= 0, "Death Egg's final boss (0x1700)", await infos(['zoneact', 'mode']));
    await sleep(4000);
    await shot(`${tag}-02-finalboss`);
    // The fight itself has no S&K-alone branch (and the weakened-boss automation does not hit this one's cockpit): the test aid runs
    // the boss's own code after its last hit (fn0803d6: save, then Doomsday or the ending)
    await engine('debugAction', [6]);
    if (SEVEN) {
      t = await waitFor(async () => (await info('zoneact')) === 0x0c00 && await inLevel(), 60000, 250);
      check(t >= 0, 'with all 7 Chaos Emeralds: Doomsday (0x0c00)', await infos(['zoneact', 'chaos', 'superem']));
      await sleep(6000);
      await shot(`${tag}-03-doomsday`);
      check((await peek(0xfe19, 1)) === 1, 'Doomsday: Super Sonic (not Hyper)', { superActive: await peek(0xfe19, 1) });
      await engine('debugAction', [6]);		// fn081ca4: save, then the ending
    }
    t = await waitFor(async () => (await info('zoneact')) === 0x0d01, 60000, 250);
    check(t >= 0, SEVEN ? 'after Doomsday: the ending (0x0d01)' : 'without all emeralds: straight to the ending (0x0d01), no Doomsday', await infos(['zoneact', 'chaos']));
  } else {
    await levelReady(60000);
    await sleep(4000);
    await shot(`${tag}-02-skysanctuary`);
    // Mecha Sonic (and his Super form), weakened; done when Knuckles' ending object runs (fn05e6c0, outro_knuckles.lemon)
    const outro = () => page.evaluate(() => { for (let a = 0xb000; a < 0xcfcc; a += 0x4a) if ((Module._sonic123_debugPeek(a, 4) >>> 0) === 0x05e6c0) return true; return false; });
    const fight = await fightBoss(outro, 5 * 60000, 'mecha');
    check(fight.ok, "Sky Sanctuary: Mecha Sonic defeated in the fight (weakened), Knuckles' ending starts", fight);
  }
  await sleep(3000);
  const ending = ((await info('ending')) << 24) >> 24;
  check(ending === (SEVEN ? 0 : -2), `${SEVEN ? 'good' : 'bad'} ending (ending type ${SEVEN ? 0 : -2})`, ending);

  // The ending and credits, fast-forwarded
  await engine('setFastForwardSpeed', [4]);
  const seen = new Set();
  let i = 0, ended = -1, logoShot = false;
  const t0 = Date.now();
  while (Date.now() - t0 < 16 * 60 * 1000) {
    await engine('setFastForwardHeld', [1]);
    if (i % 10 === 0) await shot(`${tag}-10-ending-${String(i / 10).padStart(2, '0')}`);
    i++;
    for (const m of await logos()) seen.add(m);
    if (seen.size && !logoShot) { await sleep(1500); await shot(`${tag}-20-logo`); logoShot = true; }
    const b = await info('bridge');
    if (b & 2) { ended = b; break; }
    if ((await info('mode')) === 0x04 && !SK) { ended = b; }
    await sleep(2000);
  }
  await engine('setFastForwardHeld', [0]);
  await shot(`${tag}-30-final`);
  const want = SK ? 0x060644 : 0x060672;
  check(seen.has(want) && seen.size === 1, `the end pose logo is ${SK ? '"Sonic & Knuckles"' : '"Sonic 3 & Knuckles"'}`, [...seen].map(hex));
  const bad = unhooked().filter((a) => /^0x05[bef]/.test(a));
  check(bad.length === 0, 'no ending routine called without a script for it', unhooked());
  if (SK) check(ended >= 0 && (ended & 8) !== 0, 'the run ends after the ending as complete (bridge bits 1 and 3)', ended);
  else check(ended >= 0 && (ended & 8) === 0, 'S3&K: the run ends after the ending, back to the slots (bridge bit 1, no "complete")', ended);
  const f = await slotFile();
  const st = f ? f.data[slotNo * 10] : null;
  check(st === (SEVEN ? 2 : 1), `slot ${slotNo} saved as complete (status ${SEVEN ? 2 : 1})`, f && { status: st, zone: f.data[slotNo * 10 + 3], emeralds: hex((f.data[slotNo * 10 + 6] << 8) | f.data[slotNo * 10 + 7]) });
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 'noflightassist') {
  // #49: -s123opt=noflightassist. The CPU Tails' respawn (fn013b26 -> fn013bf8 flying in) is the game's own; only flying / carrying in play is
  // blocked (the Tails Assist flight, fn013bf8 untouched); Tails as the lead (TailsPressedJumpInMidAir) is not touched.
  const FLY = [0x20, 0x21, 0x26, 0x25];
  const state1 = () => engine('debugInfo', [42]), state2 = () => engine('debugInfo', [41]), flags1 = () => engine('debugInfo', [29]);
  const tap = async (k, ms = 100) => { await focus(); await page.keyboard.down(k); await sleep(ms); await page.keyboard.up(k); };
  const t = await waitFor(async () => inLevel(0x0000), 120000, 100);
  check(t >= 0, 'Angel Island 1 started', await infos(['zoneact', 'chars']));
  await levelReady();
  await sleep(1500);
  await shot('noflightassist-00-start');
  // CPU Tails off screen: the respawn, the game's fly-in
  const seen = new Set();
  await poke(0xb05a, 2, 0x0010); await poke(0xb05e, 2, 0x0010);
  for (let i = 0; i < 300; i++) { const st = await state2(); if (FLY.includes(st)) seen.add(hex(st)); await sleep(50); }
  const px = await info('x'), tx = await engine('debugInfo', [17]);
  await shot('noflightassist-01-respawn');
  check(seen.size > 0, 'the CPU Tails flies back in with his normal fly-in (flight states seen)', [...seen]);
  check(Math.abs(px - tx) < 0x200, 'he is back next to Sonic', { playerX: px, tailsX: tx });
  // after it: Sonic runs and jumps (Up + jump would offer the Tails Assist flight); the CPU Tails never flies or carries
  {
    await focus(); await page.keyboard.down('ArrowRight'); await page.keyboard.down('ArrowUp');
    const flew = new Set();
    for (let i = 0; i < 8; i++) {
      await tap('s', 100); await sleep(150); await tap('s', 80);
      for (let k = 0; k < 15; k++) { const st = await state2(); if (FLY.includes(st)) flew.add(hex(st)); await sleep(60); }
    }
    await page.keyboard.up('ArrowUp'); await page.keyboard.up('ArrowRight');
    if (process.env.EXPECT_ASSIST === '1')		// control run, without the option: the same inputs must make the CPU Tails fly (proves the probe sees flights)
      check(flew.size > 0, 'control (option off): Up + jump makes the CPU Tails fly', { flew: [...flew] });
    else
      check(flew.size === 0 && (await engine('debugInfo', [40])) === 0, 'afterwards the CPU Tails neither flies nor carries Sonic', { flew: [...flew], carrying: await engine('debugInfo', [40]) });
  }
  // the lead Tails still flies
  // (the swap is only taken when both characters are in a plain state: wait for "ready", bit 1 of the sidekick state)
  const swapReady = await waitFor(async () => ((await engine('getSidekickState')) & 2) !== 0, 15000, 100);
  await focus(); await tap('t', 120); await sleep(800);
  check((await engine('debugInfo', [21])) === 1, 'swapped: Tails is the lead', { ready: swapReady, state: (await engine('getSidekickState')).toString(16) });
  // (jump, then jump again in the air: a flight starts; the timing of the two presses varies, so a few tries)
  let lead = [];
  for (let attempt = 0; attempt < 4 && !lead.some((v) => FLY.includes(v)); attempt++) {
    await focus();
    await page.keyboard.down('ArrowRight'); await sleep(500);
    await tap('s', 120);
    await waitFor(async () => ((await flags1()) & 2) !== 0, 2000, 30);
    await sleep(250); await tap('s', 80);
    lead = [];
    for (let i = 0; i < 40; i++) { lead.push(await state1()); await sleep(50); if (i === 10) await tap('s', 60); }
    await page.keyboard.up('ArrowRight');
    await sleep(1500);
  }
  check(lead.some((v) => FLY.includes(v)), 'Tails as the lead still starts his flight', [...new Set(lead)].map((v) => hex(v)));
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 'emeralds') {
  const t = await waitFor(async () => inLevel(), 120000, 100);
  check(t >= 0, 'in a level', await infos(['zoneact', 'chars']));
  await levelReady();
  const read = () => engine('getEmeralds');
  check((await read()) === 0, 'a new game has no emeralds', await read());
  // emerald i: byte 0xffffffb2 + i: 0 none, 1 Chaos, 2 traded at Hidden Palace (not won yet), 3 Super (#69)
  // result bits: 0-6 Chaos (states 1, 3), 8-14 Super (state 3 only), 16-22 traded (state 2)
  const table = [1, 0, 3, 0, 1, 0, 2];
  for (let i = 0; i < 7; i++) await poke(0xffb2 + i, 1, table[i]);
  const want = table.reduce((a, v, i) => a | ((v & 1) << i) | (v === 3 ? 1 << (8 + i) : 0) | (v === 2 ? 1 << (16 + i) : 0), 0);
  check((await read()) === want, `emerald table ${JSON.stringify(table)} reads as 0x${want.toString(16)}`, hex(await read()));
  for (let i = 0; i < 7; i++) await poke(0xffb2 + i, 1, 2);
  check((await read()) === 0x7f0000, 'seven traded emeralds read as traded only (no Chaos, no Super)', hex(await read()));
  for (let i = 0; i < 7; i++) await poke(0xffb2 + i, 1, 1);
  check((await read()) === 0x7f, 'seven Chaos Emeralds read as 0x7f', hex(await read()));
  for (let i = 0; i < 7; i++) await poke(0xffb2 + i, 1, 3);
  check((await read()) === 0x7f7f, 'seven Chaos + Super Emeralds read as 0x7f7f', hex(await read()));
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 'liveassist') {
  const FLY = [0x20, 0x21, 0x26, 0x25];
  const state2 = () => engine('debugInfo', [41]);
  const t = await waitFor(async () => inLevel(0x0000), 120000, 100);
  check(t >= 0, 'Angel Island 1 started', await infos(['zoneact', 'chars']));
  await levelReady();
  await sleep(1500);
  const dropTails = async () => {
    const seen = new Set();
    await poke(0xb05a, 2, 0x0010); await poke(0xb05e, 2, 0x0010);
    for (let i = 0; i < 300; i++) { const st = await state2(); if (FLY.includes(st)) seen.add(hex(st)); await sleep(50); }
    return [...seen];
  };
  await engine('setNoFlightAssist', [1]);
  const on = await dropTails();
  check(on.length > 0, 'option switched on mid-act: the CPU Tails still flies back in', on);
  await engine('setNoFlightAssist', [0]);
  await sleep(500);
  const off = await dropTails();
  check(off.length > 0, 'switched off again: he flies back in', off);
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 'jumpvol') {
  // #48: the saved setting and the argument
  const t = await waitFor(async () => inLevel(), 120000, 100);
  check(t >= 0, 'in a level', await infos(['zoneact', 'chars']));
  const want = parseInt(process.env.WANT_VOL || '50');
  check((await engine('getJumpVolume')) === want, `jump volume from -s123jumpvol= is ${want}`, await engine('getJumpVolume'));
  await engine('setJumpVolume', [20]);
  await sleep(500);
  check((await engine('getJumpVolume')) === 20, 'live change to 20', await engine('getJumpVolume'));
  // #60: music / sound effect volumes (A.I.R.'s own options)
  await engine('setMusicVolume', [30]); await engine('setSoundVolume', [60]);
  await sleep(500);
  check((await engine('getMusicVolume')) === 30 && (await engine('getSoundVolume')) === 60, 'live music 30 / sound 60', [await engine('getMusicVolume'), await engine('getSoundVolume')]);
  await engine('setJumpVolume', [150]);
  await sleep(300);
  check((await engine('getJumpVolume')) === 100, 'values above 100 are clamped', await engine('getJumpVolume'));
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

else if (SCENARIO === 'sk-hpz') {
  // #38: S&K alone keeps Mushroom Hill 1's left border at 0x680 (MHZ1_ScreenInit / sub_54B80 with SK_alone_flag; fn054b80), so the
  // first giant ring (negative subtype: the Hidden Palace emerald shrine, 0x1701) behind it cannot be reached, as on the cartridge
  // (the original's S&K-alone emerald logic there never comes into play). A warp to the ring ends at the border, no shrine.
  const t = await waitFor(async () => inLevel(0x0700), 120000, 100);
  check(t >= 0, 'Mushroom Hill 1', await infos(['zoneact', 'chars', 'lockon']));
  await levelReady();
  await sleep(1500);
  const objs = await mapObjects();
  const ring = objs.find((o) => o.group === 'giantrings' && (o.subtype & 0x80));
  check(!!ring && ring.x < 0x680, 'the Hidden Palace giant ring is left of the S&K start border (0x680)', ring);
  if (ring) {
    await engine('debugWarp', [ring.x, ring.y]);
    await sleep(1500);
    await levelReady(30000);
    for (let k = 0; k < 3; k++) await pin(ring.x, ring.y, 1000);
    await sleep(3000);
    const r = await infos(['zoneact', 'x', 'camx', 'chaos', 'superem']);
    await shot('sk-hpz-01-border');
    check(r.zoneact === 0x0700 && r.camx >= 0x680, 'no way into the shrine: still Mushroom Hill 1, camera at the border', r);
  }
  check(errors.length === 0, 'no console errors', errors.slice(0, 5));
}

const failed = checks.filter((c) => !c.ok).length;
console.log(`${checks.length - failed}/${checks.length} checks passed`);
await finish(failed ? 1 : 0);
