// SPDX-License-Identifier: MIT
// Sonic 3 & Knuckles adapter in headless Chrome, with a stub Host (no shell, no Electron).
//   ENGINE=<dist-web> ROM=<Sonic_Knuckles_wSonic3.bin> [REMASTER=<audioremaster.bin>] CHROME=<chrome> SHOTS=<dir> node test.mjs [part ...]
// Needs puppeteer-core (NODE_PATH or a node_modules next to this file). Parts: carts play options other save level leaks.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';

const here = path.dirname(fileURLToPath(import.meta.url)), app = path.join(here, '../../app');
const { ENGINE, ROM, REMASTER, CHROME, SHOTS = 'shots' } = process.env;
const puppeteer = createRequire(process.env.PUPPETEER_DIR ? path.join(process.env.PUPPETEER_DIR, 'x.js') : import.meta.url)('puppeteer-core');
fs.mkdirSync(SHOTS, { recursive: true });
setTimeout(() => { console.log('WATCHDOG'); process.exit(3); }, +(process.env.LIMIT || 540) * 1000).unref();

const PAGE = `<!doctype html><meta charset=utf-8><title>s3k test</title><style>body{margin:0;background:#333}iframe{border:0;width:1280px;height:720px;display:block}</style>
<script>
window.store = {}; window.writes = [];
window.Host = {
  async read(g, n) { return store[g + '/' + n] ? store[g + '/' + n].slice() : null; },
  async write(g, n, b) { await new Promise(r => setTimeout(r, 20)); store[g + '/' + n] = b.slice(); writes.push(n); },
  async remove(g, n) { delete store[g + '/' + n]; },
  async list(g) { return Object.keys(store).filter(k => k.startsWith(g + '/')).map(k => k.slice(g.length + 1)); },
  dataUrl(g, n) { return '/data/' + (n || 'Sonic_Knuckles_wSonic3.bin'); },
  async hasData(g, n) { return !n || ${!!REMASTER} && !window.noRemaster; }
};
</script><script src="games/s3k.js"></script><body><script>
const G = Desktop.games.s3k;
// what the speakers get: an analyser in front of every destination
window.play = async function (what, options) {
  const f = document.createElement('iframe'); f.allow = 'autoplay'; document.body.append(f);
  window.log = { ended: null, failed: null, progress: [] };
  const t0 = performance.now();
  window.run = await G.start(f, what, options, { progress: (p, t) => log.progress.push(p), ended: r => { log.ended = r; console.log('ended: ' + r); }, failed: m => { log.failed = m; console.error('failed: ' + m); } });
  window.frame = f;
  return Math.round(performance.now() - t0);
};
window.quit = async function () { await run.stop(); frame.remove(); window.run = window.frame = null; };
window.dbg = (n, ...a) => run.embed.call(n, ...a);
</script>`;
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.wasm': 'application/wasm' };
const server = http.createServer((q, r) => {
  const p = decodeURIComponent(q.url.split('?')[0]);
  if (p === '/favicon.ico') { r.statusCode = 204; return r.end(); }
  if (p === '/') { r.setHeader('content-type', 'text/html'); return r.end(PAGE); }
  let f = p === '/data/audioremaster.bin' ? REMASTER : p.startsWith('/data/') ? ROM : path.join(app, p);
  if (p.startsWith('/engine/s3k/') && !p.endsWith('embed.html')) f = path.join(ENGINE, path.basename(p));
  if (!f || !fs.existsSync(f) || !fs.statSync(f).isFile()) { r.statusCode = 404; return r.end(); }
  r.setHeader('content-type', TYPES[path.extname(f)] || 'application/octet-stream');
  r.setHeader('content-length', fs.statSync(f).size);
  fs.createReadStream(f).pipe(r);
}).listen(0, '127.0.0.1');
await new Promise((r) => server.once('listening', r));
const URL0 = `http://127.0.0.1:${server.address().port}/`;

const browser = await puppeteer.launch({ executablePath: CHROME, headless: true, args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--autoplay-policy=no-user-gesture-required',
  '--disable-renderer-backgrounding', '--disable-backgrounding-occluded-windows', '--window-size=1280,720'], defaultViewport: { width: 1280, height: 720 } });
let bad = 0;
const ok = (c, t, x) => { if (!c) bad++; console.log((c ? 'ok   ' : 'FAIL ') + t + (x === undefined ? '' : '  ' + JSON.stringify(x))); return c; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function open() {
  const page = await browser.newPage();
  page.errors = [];
  page.on('console', (m) => { if (m.type() === 'error') page.errors.push(m.text() + ' ' + (m.location().url || '')); });
  page.on('pageerror', (e) => page.errors.push(String(e)));
  page.outside = [];
  page.on('request', (q) => { if (!/^(http:\/\/127\.0\.0\.1|data:|blob:)/.test(q.url())) page.outside.push(q.url()); });
  await page.evaluateOnNewDocument(() => {
    const connect = AudioNode.prototype.connect;
    AudioNode.prototype.connect = function (d, ...r) {
      if (d === this.context.destination) { const a = window.top.ears = this.context.createAnalyser(); a.fftSize = 2048; connect.call(this, a); }
      return connect.call(this, d, ...r);
    };
  });
  await page.goto(URL0);
  return page;
}
const ev = (page, f, ...a) => page.evaluate(f, ...a);
const until = async (page, f, ms = 60000, ...a) => { const t = Date.now(); while (Date.now() - t < ms) { if (await ev(page, f, ...a)) return true; await sleep(100); } return false; };
const inLevel = (page) => until(page, () => run.state().inLevel && dbg('debugInfo', 0) > 60);
const shot = (page, n) => page.screenshot({ path: path.join(SHOTS, n + '.png') });
// loudest sample over a while
const loud = (page, ms = 700) => ev(page, async (ms) => { let m = 0; const b = new Float32Array(2048), t = performance.now(); while (performance.now() - t < ms) { if (window.ears) { ears.getFloatTimeDomainData(b); for (const v of b) m = Math.max(m, Math.abs(v)); } await new Promise((r) => setTimeout(r, 30)); } return +m.toFixed(4); }, ms);
const picture = (page) => ev(page, () => { const c = document.createElement('canvas'); c.width = 320; c.height = 180; const g = c.getContext('2d'); g.drawImage(run.canvas, 0, 0, 320, 180); let h = 0, lit = 0; const d = g.getImageData(0, 0, 320, 180).data; for (let i = 0; i < d.length; i += 4) { h = (h * 31 + d[i] * 65536 + d[i + 1] * 256 + d[i + 2]) | 0; if (d[i] + d[i + 1] + d[i + 2] > 30) lit++; } return { h, lit }; });
const FAST = { skip: 2, skipCutscenes: 2 };

const parts = {
  async carts() {
    const page = await open();
    ok((await ev(page, () => G.listSaves())).every((s) => s === null), 'empty list: 8 nulls');
    for (const [slot, cart, char, zone] of [[0, 's3', 'sonic_tails', 'aiz'], [5, 's3', 'tails', 'aiz'], [0, 'sk', 'knuckles', 'mhz'], [5, 'sk', 'sonic', 'mhz'], [0, 's3k', 'knuckles_tails', 'aiz'], [5, 's3k', 'sonic', 'aiz']]) {
      const ms = await ev(page, (w, o) => play(w, o), { newGame: slot, char, cart }, FAST);
      const lv = await inLevel(page), st = await ev(page, () => run.state());
      ok(lv && st.zone === zone && st.act === 1 && st.char === char, `new game: slot ${slot + 1} ${cart} ${char}`, { ms, st: [st.zone, st.act, st.char, st.lives] });
      await shot(page, `new-${slot + 1}-${cart}`);
      await ev(page, () => quit());
      const l = await ev(page, () => G.listSaves());
      ok(l[slot] && l[slot].cart === cart && l[slot].zone === zone && l[slot].char === char && l[slot].lives === 3, '  the list has it', l[slot]);
      ok(await until(page, () => !document.querySelector('iframe'), 1000), '  iframe gone');
    }
    const files = await ev(page, () => Object.keys(store));
    ok(files.length === 4, 'files on the host', files);
    await ev(page, () => G.deleteSave(5));
    ok((await ev(page, () => G.listSaves())).map((s) => s && s.cart).join() === 's3k,,,,,,,', 'delete slot 6, slot 1 stays');
    ok(!page.errors.length, 'no console errors', page.errors);
    ok(!page.outside.length, 'no requests to other hosts', page.outside);
    await page.close();
  },

  async play() {
    const page = await open();
    await ev(page, (w, o) => play(w, o), { newGame: 0, char: 'sonic_tails', cart: 's3k' }, { ...FAST });
    ok(await inLevel(page), 'in the level');
    await sleep(3000);
    const x0 = await ev(page, () => dbg('debugInfo', 15));
    await ev(page, () => run.buttons(8)); await sleep(1500);
    const x1 = await ev(page, () => dbg('debugInfo', 15));
    ok(x1 > x0 + 50, 'RIGHT runs', [x0, x1]);
    await ev(page, () => run.buttons(0)); await sleep(800);
    const y0 = await ev(page, () => dbg('debugInfo', 16));
    await ev(page, () => run.buttons(16)); await sleep(300);
    ok(await ev(page, () => dbg('debugInfo', 16)) < y0 - 10, 'A jumps');
    await ev(page, () => run.buttons(0)); await sleep(1000);
    const y1 = await ev(page, () => dbg('debugInfo', 16));
    await ev(page, () => { run.buttons(32); run.buttons(0); }); await sleep(250);           // down and up within one frame
    ok(await ev(page, () => dbg('debugInfo', 16)) < y1 - 3, 'a very short B still jumps');
    await sleep(1000);
    ok(await loud(page) > 0.005, 'there is sound');
    // Start must not open A.I.R.'s pause
    const f0 = await ev(page, () => dbg('debugInfo', 9));
    await ev(page, () => run.buttons(64)); await sleep(500); await ev(page, () => run.buttons(0)); await sleep(500);
    const f1 = await ev(page, () => dbg('debugInfo', 9));
    ok(f1 > f0 + 10 && await ev(page, () => dbg('debugInfo', 4)) > 0, 'Start does nothing in the game', [f0, f1]);
    // the engine's own keyboard is off
    const x2 = await ev(page, () => dbg('debugInfo', 15));
    await page.mouse.click(600, 300);
    await page.keyboard.down('ArrowRight'); await page.keyboard.down('Enter'); await sleep(700); await page.keyboard.up('ArrowRight'); await page.keyboard.up('Enter');
    ok(Math.abs(await ev(page, () => dbg('debugInfo', 15)) - x2) < 5, 'own keyboard is off');
    // pause
    await ev(page, () => run.pause(true)); await sleep(400);
    const p0 = await picture(page), n0 = await ev(page, () => dbg('debugInfo', 9)), q = await loud(page, 1500), p1 = await picture(page), n1 = await ev(page, () => dbg('debugInfo', 9));
    await shot(page, 'paused');
    ok(p0.h === p1.h && p0.lit > 5000 && n0 === n1, 'pause: the picture stands and stays readable', { p0, p1, n0, n1 });
    ok(q === 0 || q === (await loud(page, 300)), 'pause: no sound runs', q);
    ok(await ev(page, () => window.ears.context.state) === 'suspended', 'pause: the sound is suspended');
    await page.setViewport({ width: 1000, height: 600 }); await ev(page, () => { frame.style.width = '1000px'; frame.style.height = '600px'; }); await sleep(400);
    ok((await picture(page)).lit > 5000, 'pause: still there after the window changed size');
    await shot(page, 'paused-resized');
    await ev(page, () => run.pause(false)); await sleep(800);
    ok(await ev(page, () => dbg('debugInfo', 9)) > n1 + 10, 'goes on');
    await page.setViewport({ width: 1280, height: 720 }); await ev(page, () => { frame.style.width = '1280px'; frame.style.height = '720px'; }); await sleep(500);
    ok(await loud(page) > 0.005, 'the sound is back');
    await shot(page, 'after-pause');
    // fast forward, swap
    await ev(page, () => run.action('ff', true)); await sleep(500);
    ok(await ev(page, () => dbg('debugInfo', 4)) === 300, 'fast-forward held: 3x');
    await ev(page, () => { run.action('ff', false); run.set('ffSpeed', 2); }); await sleep(300);
    await ev(page, () => run.action('ff', true)); await sleep(300);
    ok(await ev(page, () => dbg('debugInfo', 4)) === 200, 'ffSpeed 2 live');
    await ev(page, () => run.action('ff', false)); await sleep(300);
    ok(await ev(page, () => dbg('debugInfo', 4)) === 100, 'released: 1x');
    ok((await ev(page, () => run.state())).canSwap, 'canSwap');
    await until(page, () => dbg('getSidekickState') & 2, 10000);
    ok(await ev(page, () => run.action('swap', true)), 'swap taken'); await sleep(700);
    ok((await ev(page, () => run.state())).lead === 'tails', 'you play Tails');
    await shot(page, 'swapped');
    await ev(page, () => run.set('sidekick', 1)); await sleep(400);
    ok(await ev(page, () => (dbg('getSidekickState') & 16) !== 0), 'sidekick stands still, live');
    await until(page, () => dbg('getSidekickState') & 2, 10000);
    await ev(page, () => { run.set('sidekick', 0); run.action('swap', true); }); await sleep(700);
    ok((await ev(page, () => run.state())).lead === 'sonic', 'and back');
    // the pocket for a second shield
    const pocket = () => ev(page, () => [run.state().pocket, dbg('debugPeek', 0xb02b, 1) & 0x71]);
    ok(!(await ev(page, () => run.action('pocket', true))), 'pocket off: the key does nothing');
    ok(await ev(page, () => run.set('pocket', 1)), 'pocket on, live'); await sleep(300);
    const box = async (type) => {                             // a real monitor (object 0x1d566) under the falling player
      await until(page, () => !(dbg('debugPeek', 0xb02a, 1) & 2), 10000);
      const done = ev(page, (type) => new Promise((ok) => {
        let slot = 0;
        for (let n = 80; n > 40 && !slot; n--) if (dbg('debugPeek', 0xb000 + n * 0x4a, 4) === 0) slot = 0xb000 + n * 0x4a;
        const t = setInterval(() => {
          if (!(dbg('debugPeek', 0xb02a, 1) & 2) || dbg('debugPeek', 0xb01a, 2) << 16 >> 16 <= 0) return;
          clearInterval(t);
          dbg('debugPoke', slot + 0x10, 2, dbg('debugPeek', 0xb010, 2)); dbg('debugPoke', slot + 0x14, 2, dbg('debugPeek', 0xb014, 2) + 40);
          dbg('debugPoke', slot + 0x2c, 1, type); dbg('debugPoke', slot, 4, 0x1d566); ok();
        }, 5);
      }), type);
      await ev(page, () => run.buttons(16)); await sleep(250); await ev(page, () => run.buttons(0));
      await done; await sleep(3500);
    };
    await box(5); await box(6);
    let p2 = await pocket(); ok(p2[0] === 3 && p2[1] === 0x21, 'fire then lightning: fire in the pocket', p2);
    await ev(page, () => run.action('pocket', true)); await sleep(400);
    p2 = await pocket(); ok(p2[0] === 4 && p2[1] === 0x11, 'the key swaps them', p2);
    await shot(page, 'pocket');
    await ev(page, () => run.set('pocket', 0)); await sleep(300);
    // Super: 7 emeralds and 50 rings
    ok(!(await ev(page, () => run.state())).canSuper, 'canSuper is off without emeralds');
    await ev(page, () => { for (let i = 0; i < 7; i++) dbg('debugPoke', 0xffb2 + i, 1, 1); dbg('debugPoke', 0xffb0, 1, 7); dbg('debugPoke', 0xfe20, 2, 80); }); await sleep(200);
    const s = await ev(page, () => run.state());
    ok(s.canSuper && s.emeralds === 7 && s.rings >= 50, 'canSuper with 7 emeralds and 50 rings', s);
    await ev(page, () => run.buttons(16)); await sleep(250); await ev(page, () => run.buttons(0)); await sleep(60);
    await ev(page, () => run.buttons(128)); await sleep(200); await ev(page, () => run.buttons(0)); await sleep(1500);
    ok(await ev(page, () => dbg('debugPeek', 0xfe19, 1)) !== 0, 'SUPER transforms');
    await shot(page, 'super');
    // restart
    const t0 = await ev(page, () => dbg('debugInfo', 0));
    await ev(page, () => run.pause(true)); await sleep(200);
    ok(await ev(page, () => run.restartLevel()), 'restart from the pause');
    ok(await until(page, (t) => run.state().inLevel && dbg('debugInfo', 0) < t && dbg('debugInfo', 0) > 30, 30000, t0), 'the act starts again');
    // map
    await sleep(3000);
    const m0 = await ev(page, () => run.action('map', true));
    await sleep(3000);
    ok(m0 && await ev(page, () => run.state().mapOpen), 'map opens');
    await shot(page, 'map');
    await ev(page, () => run.action('map', false)); await sleep(700);
    ok(!(await ev(page, () => run.state().mapOpen)) && await ev(page, () => dbg('debugInfo', 4)) === 100, 'map closed, the game goes on');
    await ev(page, () => run.pause(true)); await ev(page, () => run.action('map', true)); await sleep(1500); await ev(page, () => run.action('map', false)); await sleep(700);
    const z0 = await ev(page, () => dbg('debugInfo', 9)); await sleep(400);
    ok(z0 === await ev(page, () => dbg('debugInfo', 9)), 'map from the pause: paused again after it');
    await ev(page, () => quit());
    ok(!page.errors.length, 'no console errors', page.errors);
    await page.close();
  },

  async options() {
    const page = await open();
    const S = { drop: 0x8200, peel: 0x8300, lay: 0x2002 };
    await ev(page, (w, o) => play(w, o), { level: { zone: 'hcz', act: 1 }, char: 'sonic_tails' }, { ...FAST, music: 50, sfx: 25, jump: 20, dropDash: 0, peelOut: 1, layouts: 's3', flightCancel: 0, flightAssist: 0, bossZoom: 1, zoom: 0 });
    ok(await inLevel(page), 'in the level');
    const get = () => ev(page, (S) => ({ music: dbg('getMusicVolume'), sfx: dbg('getSoundVolume'), jump: dbg('getJumpVolume'), drop: dbg('embedGetSetting', S.drop), peel: dbg('embedGetSetting', S.peel), lay: dbg('embedGetSetting', S.lay),
      opt: dbg('getOptions'), boss: dbg('getBossZoom'), zoom: dbg('getZoom'), w: dbg('debugInfo', 3), h: dbg('debugInfo', 13), skip: dbg('getSkipWaiting') }), S);
    let g = await get();
    ok(g.music === 40 && g.sfx === 20 && g.jump === 20 && !g.drop && g.peel === 1 && g.lay === 0 && g.opt === 1 && g.boss === 1 && g.zoom === 100 && g.w === 400 && g.h === 224 && g.skip === 2, 'start options reach the engine', g);
    await shot(page, 'opt-16-9');
    const r = await ev(page, () => ({ music: run.set('music', 100), sfx: run.set('sfx', 100), jump: run.set('jump', 50), drop: run.set('dropDash', 1), peel: run.set('peelOut', 0), lay: run.set('layouts', 'air'), fc: run.set('flightCancel', 1),
      fa: run.set('flightAssist', 1), bz: run.set('bossZoom', 0), zoom: run.set('zoom', 1), skip: run.set('skip', 1), spin: run.set('spindash', 1), x: run.set('nonsense', 1) }));
    ok(r.music !== false && r.lay === false && r.spin === false && r.x === false && r.zoom === true, 'set() answers', r);
    await sleep(1200); g = await get();
    ok(g.music === 80 && g.sfx === 80 && g.jump === 50 && g.drop === 1 && !g.peel && g.lay === 2 && g.opt === 2 && g.boss === 0 && g.zoom === 125 && g.w === 400 && g.h === 280 && g.skip === 1, 'live options reach the engine', g);
    await shot(page, 'opt-zoom1');
    await ev(page, () => run.set('zoom', 2)); await sleep(300); ok((await get()).zoom === 125, 'zoom 2 = zoom 1');
    await ev(page, () => run.set('shape', 'fill')); await sleep(500); g = await get(); ok(g.w === 496 && g.h === 280, 'fill, zoomed', [g.w, g.h]); await shot(page, 'opt-fill-zoom');
    await ev(page, () => run.set('zoom', 0)); await sleep(500); g = await get(); ok(g.w === 400 && g.h === 224, 'fill', [g.w, g.h]);
    await ev(page, () => { frame.style.height = '540px'; }); await sleep(700); g = await get(); ok(g.w === 496, 'fill in a wide window', [g.w, g.h]); await shot(page, 'opt-fill-wide');
    await ev(page, () => { frame.style.height = '720px'; run.set('shape', '4:3'); }); await sleep(700); g = await get(); ok(g.w === 320, '4:3', [g.w, g.h]); await shot(page, 'opt-4-3');
    await ev(page, () => run.set('shape', '16:9'));
    // volume by ear
    await sleep(500); const a = await loud(page, 1500); await ev(page, () => { run.set('music', 0); run.set('sfx', 0); }); await sleep(700); const b = await loud(page, 1000);
    ok(a > 0.01 && b < 0.001, 'volumes 0: silent', [a, b]);
    await ev(page, () => { run.set('music', 100); run.set('sfx', 100); });
    // soundtrack
    const st = await ev(page, () => [run.set('soundtrack', 'original'), run.set('soundtrack', 'remastered')]);
    ok(st[0] === true && st[1] === !!REMASTER, 'soundtrack', st);
    // drop dash, on then off: jump and hold the button again in the air (player 1 state / animation 0x20)
    for (const v of [1, 0]) {
      await ev(page, (v) => { run.set('dropDash', v); run.buttons(0); }, v); await sleep(1200);
      await ev(page, () => run.buttons(16)); await sleep(220); await ev(page, () => run.buttons(0)); await sleep(70); await ev(page, () => run.buttons(16));
      const seen = new Set(); for (let i = 0; i < 12; i++) { seen.add(await ev(page, () => dbg('debugInfo', 42))); await sleep(30); }
      await ev(page, () => run.buttons(0)); console.log('     drop dash ' + v + ': states ' + [...seen].map((x) => x.toString(16)));
      ok(seen.has(0x20) === !!v, 'drop dash ' + v);
      if (v) await shot(page, 'dropdash');
    }
    // peel out: UP held, then the button: he runs on the spot and shoots off when UP is let go
    for (const v of [1, 0]) {
      await ev(page, (v) => { run.set('peelOut', v); run.buttons(0); }, v); await sleep(1200);
      await ev(page, () => run.buttons(1)); await sleep(250); await ev(page, () => run.buttons(17)); await sleep(900); if (v) await shot(page, 'peelout'); await ev(page, () => run.buttons(0));
      let top = 0; for (let i = 0; i < 10; i++) { top = Math.max(top, Math.abs(await ev(page, () => dbg('debugInfo', 45)))); await sleep(25); }
      ok((top > 0x700) === !!v, 'peel out ' + v, top);
    }
    await ev(page, () => quit());
    // the view near a boss: Marble Garden 1, zoomed out
    await ev(page, (w, o) => play(w, o), { level: { zone: 'mgz', act: 1 }, char: 'sonic' }, { ...FAST, zoom: 1, bossZoom: 0 });
    await inLevel(page);
    // (as tests/air-web-options-test.mjs: restart in front of the boss, then carry the player to it and hold him there)
    await ev(page, () => { dbg('debugWarp', 0x29b0, 0x0e40); let x = 0x29b0; window.go = false;
      setTimeout(() => { window.carry = setInterval(() => { if (window.go) x = Math.min(x + 8, 0x2f00); dbg('debugPoke', 0xb010, 2, x); dbg('debugPoke', 0xb014, 2, 0x0e40); for (const a of [0xb018, 0xb01a, 0xb01c]) dbg('debugPoke', a, 2, 0); dbg('debugPoke', 0xb034, 1, 0x78); }, 16); }, 2500); });
    await sleep(7000);
    const far = await ev(page, () => [dbg('debugInfo', 13), run.state().zoomHeld]);
    await ev(page, () => { window.go = true; });
    await until(page, () => run.state().zoomHeld, 20000); await sleep(500); await shot(page, 'boss');
    const near = await ev(page, () => [dbg('debugInfo', 13), run.state().zoomHeld]);
    ok(far[0] === 280 && !far[1] && near[0] === 224 && near[1], 'boss: the zoom is held at 1x, zoomHeld', [far, near]);
    await ev(page, () => run.set('bossZoom', 1)); await sleep(500);
    ok(await ev(page, () => dbg('debugInfo', 13) === 280 && !run.state().zoomHeld), 'bossZoom 1 lets it out again');
    await ev(page, () => clearInterval(window.carry)); await ev(page, () => quit());
    ok(!page.errors.length, 'no console errors', page.errors);
    await page.close();
  },

  async other() {
    const page = await open();
    // skip on press: the opening cutscene; skipCutscenes and skip are separate
    await ev(page, (w, o) => play(w, o), { newGame: 3, char: 'sonic', cart: 's3k' }, { skip: 0, skipCutscenes: 1 });
    ok(await until(page, () => run.state().canSkip, 30000), 'cutscene: canSkip');
    ok(await ev(page, () => run.action('skip', true)), 'skip taken'); await sleep(700);
    ok(await ev(page, () => dbg('debugInfo', 4)) === 800, 'the cutscene runs fast', await ev(page, () => dbg('debugInfo', 4)));
    await ev(page, () => quit());
    await ev(page, (w, o) => play(w, o), { newGame: 3, char: 'sonic', cart: 's3k' }, { skip: 2, skipCutscenes: 0 });
    await inLevel(page); await sleep(1500);
    ok(!(await ev(page, () => run.state().canSkip)) && await ev(page, () => dbg('debugInfo', 4)) === 100, 'skipCutscenes 0: it plays');
    // twice the same: stop during a pause, right after the start
    await ev(page, () => { run.pause(true); }); await ev(page, () => quit());
    ok((await ev(page, () => G.listSaves()))[3].zone === 'aiz', 'stop from the pause');
    // no save slot
    const n = await ev(page, () => writes.length);
    await ev(page, (w, o) => play(w, o), { newGame: -1, char: 'knuckles', cart: 'sk' }, FAST);
    ok(await inLevel(page) && (await ev(page, () => run.state())).zone === 'mhz', 'no save: Sonic & Knuckles with Knuckles'); await ev(page, () => quit());
    ok(n === await ev(page, () => writes.length), 'no save: nothing written');
    // A.I.R.'s own title
    await ev(page, () => play({ original: true }, {})); await sleep(12000);
    await shot(page, 'original'); ok(await ev(page, () => run.state().inLevel === false && !log.failed), 'original title'); await ev(page, () => quit());
    ok(n === await ev(page, () => writes.length), 'original: nothing written');
    ok(!page.errors.length, 'no console errors', page.errors);
    // a new game that never starts leaves the old save alone; a clear message
    const bad = (what, pre) => ev(page, async (what, pre) => { new Function(pre)(); let e = null; try { await play(what, {}); } catch (x) { e = x.message; } document.querySelectorAll('iframe').forEach((f) => f.remove()); return [e, log.failed]; }, what, pre);
    let r = await bad({ newGame: 3, cart: 'sk', char: 'sonic' }, "Host.dataUrl = () => 'games/s3k.js'");
    ok(r[0] && r[0] === r[1] && /ROM/.test(r[0]), 'wrong ROM', r);
    ok((await ev(page, () => G.listSaves()))[3].cart === 's3k', 'the old save is still there');
    r = await bad({ continue: 7 }, ''); ok(/empty/.test(r[0]), 'continue an empty slot', r);
    await page.close();
  },

  async save() {
    const page = await open();
    // Sonic 3 & Knuckles in slot 3: finish Angel Island, stop, continue in Hydrocity
    await ev(page, (w, o) => play(w, o), { newGame: 2, char: 'tails', cart: 's3k' }, FAST);
    await inLevel(page); await sleep(1500);
    await ev(page, () => { dbg('debugPoke', 0xfe12, 1, 7); dbg('debugPoke', 0xfe26, 4, 1234); });
    await ev(page, () => dbg('debugNextZone', 0x0001));
    await until(page, () => run.state().act === 2 && run.state().inLevel, 40000); await inLevel(page); await sleep(2000);
    await ev(page, () => dbg('debugAction', 1));              // the signpost, as after the boss
    ok(await until(page, async () => { const s = (await G.listSaves())[2]; return s && s.zone === 'hcz'; }, 60000), 'Angel Island finished: saved without stopping');
    await shot(page, 'act-end');
    await ev(page, () => quit());
    let s = (await ev(page, () => G.listSaves()))[2]; ok(s.zone === 'hcz' && s.char === 'tails', 'the list says Hydrocity', s);
    await ev(page, (o) => play({ continue: 2 }, o), FAST);
    ok(await inLevel(page), 'continue: in the level'); let st = await ev(page, () => run.state());
    ok(st.zone === 'hcz' && st.act === 1 && st.char === 'tails' && st.lives === s.lives, 'continue: Hydrocity 1 with Tails', st);
    await shot(page, 'continued'); await ev(page, () => quit());
    // Sonic 3 alone ends after Launch Base: slot complete, 'done'
    await ev(page, (w, o) => play(w, o), { newGame: 6, char: 'sonic', cart: 's3' }, FAST);
    await inLevel(page); await sleep(1500); await ev(page, () => dbg('debugAction', 3));
    ok(await until(page, async () => { const s = (await G.listSaves())[6]; return s && s.done; }, 20000), 'Sonic 3 finished: the slot is done', (await ev(page, () => G.listSaves()))[6]);
    await ev(page, () => { run.action('ff', true); run.set('ffSpeed', 4); });
    ok((await ev(page, () => G.listSaves()))[6].zone === 'lbz', 'it shows Launch Base');
    ok(await until(page, () => log.ended, 150000), 'ended() after the ending', await ev(page, () => log.ended));
    await shot(page, 'ended'); await ev(page, () => quit());
    await ev(page, (o) => play({ continue: 6, zone: 'cnz' }, o), FAST);
    await inLevel(page); st = await ev(page, () => run.state()); ok(st.zone === 'cnz', 'a finished game starts where asked', st.zone);
    await ev(page, () => quit());
    ok((await ev(page, () => G.listSaves()))[2].zone === 'hcz', 'slot 3 is untouched');
    ok(!page.errors.length, 'no console errors', page.errors);
    await page.close();
  },

  async level() {
    const page = await open();
    await ev(page, (w, o) => play(w, o), { newGame: 0, char: 'sonic', cart: 'sk' }, FAST); await inLevel(page); await ev(page, () => quit());
    const sum = () => ev(page, () => JSON.stringify(Object.entries(store).map(([k, v]) => [k, [...v]])));
    const before = await sum(), n = await ev(page, () => writes.length);
    for (const [zone, act, char] of [['icz', 2, 'knuckles'], ['hpz', 1, 'sonic'], ['ssz', 1, 'knuckles'], ['ddz', 1, 'sonic'], ['fbz', 1, 'tails']]) {
      await ev(page, (w, o) => play(w, o), { level: { zone, act }, char }, FAST);
      const lv = await inLevel(page), st = await ev(page, () => run.state());
      ok(lv && st.zone === zone && st.act === act && st.char === char, `level ${zone} ${act} ${char}`, [st.zone, st.act, st.char]);
      await shot(page, `level-${zone}${act}`);
      if (zone === 'icz') { await ev(page, () => dbg('debugNextZone', 0x0600)); await until(page, () => run.state().zone === 'lbz' && run.state().inLevel, 40000); await sleep(1000); }
      await ev(page, () => quit());
    }
    ok(before === await sum() && n === await ev(page, () => writes.length), 'no save was touched');
    ok(!page.errors.length, 'no console errors', page.errors);
    await page.close();
  },

  async leaks() {
    const page = await open(), cdp = await page.createCDPSession();
    await cdp.send('Performance.enable');
    const measure = async () => { for (let i = 0; i < 3; i++) { await cdp.send('HeapProfiler.collectGarbage'); await sleep(300); }
      const m = Object.fromEntries((await cdp.send('Performance.getMetrics')).metrics.map((x) => [x.name, x.value])); return { doc: m.Documents, frames: m.Frames, listeners: m.JSEventListeners, heapMB: Math.round(m.JSHeapUsedSize / 1e5) / 10 }; };
    const all = [await measure()];
    for (let i = 0; i < 4; i++) {
      await ev(page, (w, o) => play(w, o), { newGame: i % 2, char: 'sonic_tails', cart: 's3k' }, FAST); const lv = await inLevel(page);
      await ev(page, () => { window.ears = null; }); await ev(page, () => quit());
      await sleep(500); all.push(await measure()); ok(lv, 'run ' + (i + 1), all.at(-1));
    }
    if (process.env.SNAPSHOT) { const out = fs.createWriteStream(process.env.SNAPSHOT); cdp.on('HeapProfiler.addHeapSnapshotChunk', (c) => out.write(c.chunk)); await cdp.send('HeapProfiler.takeHeapSnapshot'); await new Promise((r) => out.end(r)); }
    const a = all[1], b = all.at(-1);
    ok(b.doc <= a.doc && b.frames <= a.frames && b.listeners <= a.listeners + 5 && b.heapMB < a.heapMB + 3, 'nothing piles up', { first: a, last: b });
    ok(!page.errors.length, 'no console errors', page.errors);
    await page.close();
  }
};
const wanted = process.argv.slice(2).length ? process.argv.slice(2) : Object.keys(parts);
for (const n of wanted) { console.log('== ' + n); try { await parts[n](); } catch (e) { ok(false, n + ' stopped', String(e && e.stack || e).slice(0, 400)); } }
console.log(bad ? bad + ' FAILED' : 'all passed');
await browser.close();
process.exit(bad ? 1 : 0);
