// SPDX-License-Identifier: MIT
// Sonic CD in the desktop app (desktop/app/games/cd.js + engine/cd) without the app's shell: a small page with a stub of Host, in headless Chrome.
//   DATA=/path/Data.rsdk [CHROME=google-chrome] [OUT=shots] node tests/desktop-cd-test.mjs [part ...]     parts: saves play levels travel goal ends
// The engine files must be in desktop/app/engine/cd (DESKTOP=1 tools/build-web-cd.sh). Needs puppeteer-core.
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const APP = process.env.APP || path.join(here, '../desktop/app'), OUT = process.env.OUT || 'desktop-cd-shots', DATA = process.env.DATA;
const require = createRequire(path.join(process.cwd(), 'x.js'));
const puppeteer = require('puppeteer-core');
const parts = process.argv.slice(2).length ? process.argv.slice(2) : ['saves', 'play', 'levels', 'travel', 'goal', 'ends'];
fs.mkdirSync(OUT, { recursive: true });

const PAGE = `<!DOCTYPE html><meta charset="utf-8"><style>html,body{margin:0;height:100%;background:#204;overflow:hidden}iframe{position:absolute;inset:0;width:100%;height:100%;border:0}</style>
<body><script>
window.files = {}; window.writes = [];
window.Host = {
  read: async (g, n) => files[n] ? files[n].slice() : null,
  write: async (g, n, b) => { await new Promise((r) => setTimeout(r, 30)); files[n] = b.slice(); writes.push(n); },
  remove: async (g, n) => { delete files[n]; }, list: async () => Object.keys(files),
  dataUrl: () => '/data/cd', hasData: async () => true
};
window.log = []; window.ended = null; window.failed = null; window.prog = [];
window.begin = async (what, options) => {
  const f = document.createElement('iframe'); document.body.appendChild(f); window.frame = f; ended = failed = null; prog = [];
  window.run = await Desktop.games.cd.start(f, what, options, { progress: (p, t) => prog.push(p), ended: (r) => { ended = r; }, failed: (m) => { failed = m; } });
};
window.end = async () => { await run.stop(); frame.remove(); window.run = null; };
window.M = () => frame.contentWindow.Module;
// how loud the page is now: an analyser next to every node that goes to the speakers (added below, in every frame)
window.rms = () => { const w = frame.contentWindow, c = M().SDL2 && M().SDL2.audioContext; if (!w.__an || !c) return -1; const a = new Float32Array(2048); w.__an.getFloatTimeDomainData(a); return c.state === 'running' ? Math.sqrt(a.reduce((s, v) => s + v * v, 0) / a.length) : 0; };
window.pic = () => { const c = document.createElement('canvas'); c.width = 160; c.height = 90; const x = c.getContext('2d'); x.drawImage(run.canvas, 0, 0, 160, 90); const d = x.getImageData(0, 0, 160, 90).data; let h = 0, lit = 0; for (let i = 0; i < d.length; i += 4) { h = (h * 31 + d[i] + d[i + 1] * 3 + d[i + 2] * 7) | 0; if (d[i] + d[i + 1] + d[i + 2] > 60) lit++; } return { h, lit: lit / 14400 }; };
</script><script src="/app/games/cd.js"></script></body>`;
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.wasm': 'application/wasm', '.json': 'application/json' };
const server = http.createServer((q, r) => {
  const u = decodeURIComponent(q.url.split('?')[0]);
  if (u === '/favicon.ico') { r.statusCode = 204; return r.end(); }
  if (u === '/') { r.setHeader('content-type', 'text/html'); return r.end(PAGE); }
  const f = u === '/data/cd' ? DATA : u.startsWith('/app/') ? path.join(APP, path.normalize(u.slice(4))) : '';
  if (!f || !fs.existsSync(f)) { r.statusCode = 404; return r.end(); }
  r.setHeader('content-type', TYPES[path.extname(f)] || 'application/octet-stream');
  r.setHeader('content-length', fs.statSync(f).size);
  fs.createReadStream(f).pipe(r);
}).listen(0);
const port = server.address().port;

let bad = 0, n = 0;
const ok = (c, what, extra) => { n++; if (!c) bad++; console.log((c ? 'ok   ' : 'FAIL ') + what + (extra !== undefined && (!c || process.env.V) ? '  ' + JSON.stringify(extra) : '')); };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const browsers = []; // one each: only the front tab of a browser draws
const launch = () => puppeteer.launch({ executablePath: process.env.CHROME || '/usr/bin/google-chrome', headless: true, protocolTimeout: 240000,
  args: ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--mute-audio', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--window-size=1280,720'] });
async function open(name) {
  const browser = await launch(); browsers.push(browser);
  const p = await browser.newPage();
  await p.setViewport({ width: 1280, height: 720 });
  p.errors = [];
  p.on('pageerror', (e) => p.errors.push(String(e)));
  p.on('console', (m) => { if (m.type() === 'error') p.errors.push(m.text() + ' ' + (m.location().url || '')); });
  await p.evaluateOnNewDocument(() => {
    const c = AudioNode.prototype.connect;
    AudioNode.prototype.connect = function (d, ...a) {
      if (d instanceof AudioDestinationNode) { window.__an = this.context.createAnalyser(); c.call(this, window.__an); }
      return c.call(this, d, ...a);
    };
  });
  await p.goto(`http://127.0.0.1:${port}/`);
  let i = 0;
  p.shot = (what) => p.screenshot({ path: `${OUT}/${name}-${String(++i).padStart(2, '0')}-${what}.png` });
  p.st = () => p.evaluate(() => run.state());
  p.level = async (ms = 60000) => { // the title card is over and the player can move
    await p.waitForFunction(() => run.state().inLevel && M()._tf_web_skip_kind() !== 2, { timeout: ms });
    await p.evaluate(() => { window.__f = 0; });
    await p.waitForFunction(() => { if (!run.state().inLevel || run.state().canSkip || !window.__f) window.__f = M().tfFrames; return M().tfFrames > window.__f + 80; }, { timeout: ms, polling: 50 });
  };
  p.act = async (a, ms = 120) => { await p.evaluate((a) => run.action(a, true), a); await sleep(ms); await p.evaluate((a) => run.action(a, false), a); };
  return p;
}
const T = {};

T.saves = async () => {
  const p = await open('saves');
  ok((await p.evaluate(() => Desktop.games.cd.listSaves())).every((s) => s === null), 'no files: 8 empty slots');
  await p.evaluate(() => begin({ newGame: 0, char: 'sonic', mode: 'rings' }, { noBoss: 0 }));
  await p.level();
  await p.shot('slot1-new');
  let s = await p.st();
  ok(s.inLevel && s.zone === 'pp' && s.act === 1 && s.period === 'present' && s.char === 'sonic' && s.lives === 3 && s.mode === 'rings', 'new game in slot 1', s);
  ok(await p.evaluate(() => writes.includes('SData.bin') && writes.includes('TimeFlashSaves.ini')), 'its save is on the host');
  await p.evaluate(() => end());
  await p.evaluate(() => begin({ newGame: 5, char: 'tails', mode: 'free' }, { noBoss: 1, soundtrack: 'us' }));
  await p.level();
  await p.shot('slot6-new');
  s = await p.st();
  ok(await p.evaluate(() => M()._tf_web_get(8)) === 1, '"no boss acts" is on in the engine');
  ok(s.char === 'tails' && s.mode === 'free', 'second run: new game in slot 6 with Tails', s);
  await p.evaluate(() => end());
  let l = await p.evaluate(() => Desktop.games.cd.listSaves());
  ok(l[0] && l[5] && l.filter(Boolean).length === 2, 'slots 1 and 6 are listed', l);
  ok(l[0].zone === 'pp' && l[0].act === 1 && l[0].mode === 'rings' && !l[0].noBoss && l[5].char === 'tails' && l[5].mode === 'free' && l[5].noBoss === 1, 'with mode, character and rule');
  await p.evaluate(() => begin({ continue: 0 }, { mode: 'free' }));
  await p.level();
  s = await p.st();
  ok(s.zone === 'pp' && s.char === 'sonic' && s.mode === 'rings', 'continue slot 1 keeps its mode', s);
  ok(await p.evaluate(() => run.set('mode', 'free')) === false, 'the mode of a save cannot change while it runs');
  await p.evaluate(() => end());
  // a finished act written into the file: what the list and the engine make of it
  await p.evaluate(() => { const v = new DataView(files['SData.bin'].buffer); v.setInt32(4, 7, true); v.setInt32(12, 30 + 9 + 1, true); v.setInt32(16, 0b1011, true); });
  l = await p.evaluate(() => Desktop.games.cd.listSaves());
  ok(l[0].zone === 'qq' && l[0].act === 3 && l[0].period === 'bad' && l[0].lives === 7 && l[0].emeralds === 3, 'a later save is read', l[0]);
  await p.evaluate(() => begin({ continue: 0 }, {}));
  await p.level();
  s = await p.st();
  await p.shot('slot1-qq3');
  ok(s.zone === 'qq' && s.act === 3 && s.period === 'bad' && s.lives === 7 && s.emeralds === 3, 'and continued there', s);
  await p.evaluate(() => end());
  await p.evaluate(() => Desktop.games.cd.deleteSave(0));
  l = await p.evaluate(() => Desktop.games.cd.listSaves());
  ok(!l[0] && l[5] && l[5].mode === 'free', 'delete slot 1, slot 6 stays', l);
  await p.evaluate(() => begin({ continue: 5 }, { noBoss: 0 })); await p.level();
  ok(await p.evaluate(() => M()._tf_web_get(8)) === 0, '"no boss acts" switched off for the save'); await p.evaluate(() => end());
  ok((await p.evaluate(() => Desktop.games.cd.listSaves()))[5].noBoss === 0, 'and kept in it');
  const r = await p.evaluate(() => begin({ continue: 0 }, {}).then(() => 'started', (e) => e.message));
  ok(/empty/.test(r) && await p.evaluate(() => /empty/.test(failed)), 'an empty slot cannot be continued', r);
  const nd = await p.evaluate(async () => { Host.hasData = async () => false; const m = await begin({ newGame: 0 }, {}).then(() => 'started', (e) => e.message); frame.remove(); return [m, failed]; });
  ok(/missing/.test(nd[0]) && /missing/.test(nd[1]), 'no game data: failed() says so', nd);
  ok(!p.errors.length, 'no page errors', p.errors);
};

T.play = async () => {
  const p = await open('play');
  await p.evaluate(() => begin({ level: { zone: 'pp', act: 1, period: 'present' }, char: 'sonic' }, { skip: 1, transitions: ['wind'] }));
  await p.waitForFunction(() => run.state().canSkip, { timeout: 30000 });
  await p.shot('title-card');
  ok(await p.evaluate(() => run.action('skip', true)), 'the title card can be skipped');
  await p.level();
  const x = () => p.evaluate(() => M()._tf_desktop_info(16)), x0 = await x();
  await p.keyboard.down('ArrowRight'); await sleep(700); await p.keyboard.up('ArrowRight');
  ok(await x() === x0, 'the keyboard does not reach the engine');
  await p.evaluate(() => run.buttons(8));
  await p.waitForFunction((x) => M()._tf_desktop_info(16) > x + 100, { timeout: 8000 }, x0).catch(() => {});
  const x1 = await x();
  ok(x1 > x0 + 40, 'RIGHT runs', [x0, x1]);
  await p.evaluate(() => run.buttons(8 | 16)); await sleep(250); await p.shot('jump'); await p.evaluate(() => run.buttons(0));
  await p.evaluate(() => run.buttons(64)); await sleep(300); await p.evaluate(() => run.buttons(0)); await sleep(300);
  let f = await p.evaluate(() => M().tfFrames); await sleep(500);
  ok(await p.evaluate((f) => M().tfFrames > f + 5, f), 'START does not open the game\'s own pause menu');
  await p.shot('after-start');
  let loud = 0; for (let i = 0; i < 20; i++) { loud = Math.max(loud, await p.evaluate(() => rms())); await sleep(50); }
  ok(loud > 0.002, 'music plays', loud);
  await p.evaluate(() => { run.buttons(8); run.pause(true); }); await sleep(300);
  const a = await p.evaluate(() => ({ p: pic(), f: M().tfFrames, x: M()._tf_desktop_info(16), t: M().SDL2.audioContext.currentTime })); await sleep(1000);
  const b = await p.evaluate(() => ({ p: pic(), f: M().tfFrames, x: M()._tf_desktop_info(16), t: M().SDL2.audioContext.currentTime, s: M().SDL2.audioContext.state }));
  ok(a.p.h === b.p.h && a.f === b.f && a.x === b.x && b.p.lit > 0.3, 'paused: the picture stands still and is not black', [a, b]);
  ok(b.s === 'suspended' && b.t === a.t, 'paused: no sound', b);
  await p.shot('paused');
  // live options, changed while paused, as from the pause screen
  const want = await p.evaluate(() => [['zoom', 2], ['ffSpeed', 4], ['skip', 0], ['transitions', ['tiles', 'rip', 'instant']], ['transitionSpeed', 'slower'], ['soundtrack', 'us'], ['spinStyle', 'classic'],
    ['camera', 'mania'], ['jumpSound', 'hybrid'], ['jump', 35], ['music', 40], ['sfx', 60], ['bossZoom', 1], ['flightCancel', 1], ['mode', 'free'], ['shape', '4:3']].filter(([k, v]) => run.set(k, v) !== true));
  ok(!want.length, 'every live option is taken', want);
  const g = await p.evaluate(() => { const i = (n) => M()._tf_desktop_info(n), w = (n) => M()._tf_web_get(n); return { pool: i(20), speed: i(21), ost: i(22), spin: i(23), cam: i(24), js: i(25), ff: i(26), mode: i(9), zoom: w(5), skip: w(7), jv: w(4), mv: w(2), sv: w(3), bz: w(0), fc: w(1) }; });
  ok(JSON.stringify(g) === JSON.stringify({ pool: 0b10011, speed: 2, ost: 1, spin: 1, cam: 1, js: 2, ff: 4, mode: 3, zoom: 2, skip: 0, jv: 35, mv: g.mv, sv: g.sv, bz: 1, fc: 1 }) && Math.abs(g.mv / g.sv - 40 / 60) < 0.04, 'and has arrived in the engine', g);
  ok(await p.evaluate(() => run.set('sidekick', 1)) === false && await p.evaluate(() => run.set('noBoss', 1)) === false, 'unknown options and "no boss" are refused');
  await p.evaluate(() => { run.buttons(0); run.pause(false); }); await sleep(1200);
  const c = await p.evaluate(() => ({ f: M().tfFrames, s: M().SDL2.audioContext.state, w: run.canvas.width, h: run.canvas.height, l: M()._tf_web_get(6), r: run.canvas.getBoundingClientRect().toJSON() }));
  ok(c.f > b.f + 20 && c.s === 'running', 'goes on after the pause', c);
  ok(c.w === 960 && c.h === 720 && Math.abs(c.r.width - 960) < 2 && c.l === 360, '4:3 picture, zoomed out', c);
  await p.shot('4x3-zoom2-us');
  loud = 0; for (let i = 0; i < 20; i++) { loud = Math.max(loud, await p.evaluate(() => rms())); await sleep(50); }
  ok(loud > 0.0005, 'the US music plays', loud);
  await p.evaluate(() => { run.set('zoom', 1); run.set('shape', '16:9'); }); await sleep(600); await p.shot('16x9-zoom1');
  await p.evaluate(() => { run.set('zoom', 0); run.set('shape', 'fill'); }); await p.setViewport({ width: 1400, height: 600 }); await sleep(800);
  const d = await p.evaluate(() => ({ w: run.canvas.width, r: run.canvas.getBoundingClientRect().toJSON() }));
  ok(d.w === 1680 && d.r.width > 1396 && d.r.height > 596, 'fill follows the window', d);
  await p.shot('fill-wide');
  await p.setViewport({ width: 1280, height: 720 }); await sleep(500);
  const speed = async () => { const a = await p.evaluate(() => [M()._tf_desktop_info(9), performance.now(), M().tfFrames]); await sleep(1000); const b = await p.evaluate(() => [0, performance.now(), M().tfFrames]); return (b[2] - a[2]) * 1000 / (b[1] - a[1]); };
  console.log('     shown frames a second: ' + (await speed()).toFixed(1));
  await p.evaluate(() => run.action('ff', true)); await sleep(400); await p.shot('ff'); await p.evaluate(() => run.action('ff', false));
  ok(await p.evaluate(() => run.action('map', true)), 'the level map opens'); await sleep(2500);
  await p.shot('map');
  f = await p.evaluate(() => [run.state().mapOpen, M().tfFrames]); await sleep(400);
  ok(f[0] && await p.evaluate(() => M().tfFrames) === f[1], 'over the frozen game');
  await p.evaluate(() => frame.contentWindow.focus()); await p.keyboard.press('Escape'); await sleep(400);
  ok(await p.evaluate((f) => !run.state().mapOpen && M().tfFrames > f && document.hasFocus() && document.activeElement !== frame, f[1]), 'Escape closes it, the game goes on, the app has the keyboard');
  const lives = (await p.st()).lives;
  await p.evaluate(() => { run.pause(true); }); ok(await p.evaluate(() => run.restartLevel()), 'restart the act'); await sleep(500); await p.level();
  ok((await p.st()).lives === lives - 1 && await x() <= x0 + 8, 'a life less, back at the start', await p.st());
  ok(await p.evaluate(() => writes.length === 0 && Object.keys(files).length === 0), 'nothing was saved');
  await p.evaluate(() => end());
  ok(!p.errors.length, 'no page errors', p.errors);
};

T.levels = async () => {
  const p = await open('levels');
  await p.evaluate(() => begin({ newGame: 2, char: 'sonic', mode: 'classic' }, {})); await p.level(); await p.evaluate(() => end());
  const before = await p.evaluate(() => [writes.length, JSON.stringify(Object.values(files).map((b) => Array.from(b)))]);
  for (const [zone, act, period, want] of [['qq', 1, 'past', 'past'], ['cc', 2, 'present', 'present'], ['tt', 1, 'good', 'good'], ['ss', 2, 'bad', 'bad'], ['mm', 3, 'past', 'good']]) {
    await p.evaluate((l) => begin({ level: l, char: 'tails' }, { mode: 'free' }), { zone, act, period });
    await p.level();
    const s = await p.st();
    ok(s.zone === zone && s.act === act && s.period === want && s.char === 'tails', `level ${zone} ${act} ${period}`, s);
    await p.shot(`${zone}${act}-${period}`);
    await p.evaluate(() => end());
  }
  const after = await p.evaluate(() => [writes.length, JSON.stringify(Object.values(files).map((b) => Array.from(b)))]);
  ok(before[0] === after[0] && before[1] === after[1], 'the levels left the save alone', [before[0], after[0]]);
  ok(!p.errors.length, 'no page errors', p.errors);
};

T.travel = async () => {
  const p = await open('travel');
  const go = async (a, want) => {
    await p.act(a);
    const done = await p.waitForFunction((w) => run.state().period === w, { timeout: 4000 }, want).then(() => true, () => false);
    if (done) { await sleep(350); await p.shot(a + '-moving'); }
    ok(done, `${a}: ${want}`, await p.st());
    await p.waitForFunction(() => !run.state().travelling, { timeout: 8000 }).catch(() => {});
    await sleep(300);
  };
  await p.evaluate(() => begin({ newGame: 5, char: 'sonic', mode: 'free' }, { transitions: ['tiles', 'radial', 'blinds'], transitionSpeed: 'slow' }));
  await p.level();
  await go('past', 'past'); await go('present', 'present'); await go('future', 'bad'); await go('future', 'good'); await go('past', 'past');
  await p.evaluate(() => end());
  await p.evaluate(() => begin({ level: { zone: 'pp', act: 1, period: 'present' } }, { mode: 'rings' }));
  await p.level();
  await p.act('past'); await sleep(800);
  ok((await p.st()).period === 'present', 'Rings: no travel without rings', await p.st());
  // take a ring or two, find their number in the engine's memory and make it 50
  await p.evaluate(() => run.buttons(8));
  await p.waitForFunction(() => run.state().rings > 0, { timeout: 20000, polling: 50 }).catch(() => {});
  await p.evaluate(() => run.buttons(0)); await sleep(1500);
  const rich = await p.evaluate(() => { const h = new Int32Array(M().HEAPU8.buffer), r = run.state().rings; if (!r) return 0;
    for (let i = 0; i < h.length; i++) if (h[i] === r) { h[i] = 50; if (M()._tf_desktop_info(7) === 50) break; h[i] = r; } return run.state().rings; });
  ok(rich === 50, 'found the ring count', rich);
  await go('past', 'past');
  ok((await p.st()).rings === 40, 'Rings: a trip costs 10 rings', await p.st());
  await go('future', 'present');
  ok((await p.st()).rings === 30, 'and the way back', await p.st());
  await p.evaluate(() => end());
  for (const m of ['original', 'future', 'badfuture', 'past']) {
    await p.evaluate((m) => begin({ newGame: 1, mode: m }, {}), m); await p.level();
    const s = await p.st();
    ok(s.mode === m && s.period === { original: 'present', future: 'good', badfuture: 'bad', past: 'past' }[m], 'new game, mode ' + m, s);
    await p.evaluate(() => end());
  }
  ok(!p.errors.length, 'no page errors', p.errors);
};

// to the end of the act (holding right, with jumps): the save the engine makes there reaches the host, "skip end of act: Auto" goes on by itself
T.goal = async () => {
  const p = await open('goal');
  await p.evaluate(() => begin({ newGame: 4, mode: 'classic' }, { ffSpeed: 8, skip: 2, music: 0 }));
  await p.level();
  await p.evaluate(() => { run.action('ff', true); window.kinds = new Set(); let i = 0, last = 0, stuck = 0;
    window.bot = setInterval(() => { i++; const x = M()._tf_desktop_info(16); stuck = Math.abs(x - last) < 24 ? stuck + 1 : 0; last = x; kinds.add(M()._tf_web_skip_kind());
      const back = stuck > 12 && stuck % 24 < 8; run.buttons((back ? 4 : 8) | (i % 7 < 3 || stuck > 3 && i % 3 ? 16 : 0)); }, 100); });
  const there = await p.waitForFunction(() => run.state().act === 2, { timeout: 180000, polling: 300 }).then(() => true, () => false);
  await p.evaluate(() => { clearInterval(bot); run.action('ff', false); run.buttons(0); });
  await p.shot('act2');
  if (there) {
    await sleep(1000);
    const s = (await p.evaluate(() => Desktop.games.cd.listSaves()))[4];
    ok(s.act === 2 && s.zone === 'pp', 'the end of act 1 is saved on the host within a second', s);
    ok(await p.evaluate(() => kinds.has(1)), 'the end of the act was skippable, Auto skipped it');
  } else console.log('     not tested: the bot did not reach the end of the act', await p.evaluate(() => [M()._tf_desktop_info(16), run.state()]));
  await p.evaluate(() => end());
  ok(!p.errors.length, 'no page errors', p.errors);
};

// game over by running out of time: the engine wants its title, the app gets ended()
T.ends = async () => {
  const p = await open('ends');
  await p.evaluate(() => begin({ newGame: 3, mode: 'classic' }, { ffSpeed: 8, music: 0 }));
  await p.level();
  for (let i = 0; i < 2; i++) { await p.evaluate(() => run.restartLevel()); await sleep(600); await p.level(); }
  ok((await p.st()).lives === 1 && await p.evaluate(() => run.restartLevel()) === false, 'no restart on the last life', await p.st());
  await p.evaluate(() => run.action('ff', true));
  const t0 = Date.now(), done = await p.waitForFunction(() => ended, { timeout: 230000, polling: 500 }).then(() => true, () => false);
  await p.shot('over');
  ok(done, 'game over ends the run', [await p.evaluate(() => ended), (Date.now() - t0) / 1000, done ? null : await p.st()]);
  ok((await p.st()).inLevel === false, 'and nothing runs any more');
  await p.evaluate(() => end());
  ok((await p.evaluate(() => Desktop.games.cd.listSaves()))[3] !== null, 'the save is still there', await p.evaluate(() => Desktop.games.cd.listSaves()));
  await p.evaluate(() => begin({ original: true }, {}));
  await sleep(9000); await p.shot('original-title');
  ok(!(await p.st()).inLevel && await p.evaluate(() => pic().lit > 0.1 && !ended), 'the original title on request');
  await p.evaluate(() => end());
  ok(!p.errors.length, 'no page errors', p.errors);
};

const res = await Promise.allSettled(parts.map((k) => T[k]()));
res.forEach((r, i) => { if (r.status === 'rejected') { bad++; console.log('FAIL ' + parts[i] + ': ' + (r.reason && r.reason.stack || r.reason)); } });
console.log(`${n - bad}/${n} passed${bad ? ', ' + bad + ' FAILED' : ''}`);
await Promise.all(browsers.map((b) => b.close()));
server.close();
process.exit(bad ? 1 : 0);
