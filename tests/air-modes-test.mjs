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

const failed = checks.filter((c) => !c.ok).length;
console.log(`${checks.length - failed}/${checks.length} checks passed`);
await finish(failed ? 1 : 0);
