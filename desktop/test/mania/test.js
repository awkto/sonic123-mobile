// SPDX-License-Identifier: MIT
// The Mania adapter in headless Chrome, with the stub Host of page.html.
//   node test.js <part> <Data.rsdk> <out folder>      parts: saves play level encore twice end skip
// CHROME = the browser, NODE_PATH = a node_modules with puppeteer-core. The engine files must be in app/engine/mania/.
'use strict';
const http = require('http'), fs = require('fs'), path = require('path'), puppeteer = require('puppeteer-core');
const [part, data, out] = process.argv.slice(2), ROOT = path.resolve(__dirname, '../..');
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.wasm': 'application/wasm' };
fs.mkdirSync(out, { recursive: true });
let bad = 0;
const ok = (c, name, more) => { if (!c) bad++; console.log(`${c ? 'ok  ' : 'FAIL'} ${name}${more === undefined ? '' : '  ' + JSON.stringify(more)}`); };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, A = 16, START = 64;

(async () => {
  const server = http.createServer((q, r) => {
    const p = decodeURIComponent(q.url.split('?')[0]);
    const f = p === '/data/Data.rsdk' ? data : path.join(ROOT, path.normalize(p));
    fs.stat(f, (e, s) => {
      if (e || !s.isFile()) { r.writeHead(404); return r.end(); }
      r.writeHead(200, { 'content-type': TYPES[path.extname(f)] || 'application/octet-stream', 'content-length': s.size, 'cache-control': 'no-store' });
      fs.createReadStream(f).pipe(r);
    });
  }).listen(0);
  await new Promise((r) => server.once('listening', r));
  const b = await puppeteer.launch({ executablePath: process.env.CHROME, headless: 'new', protocolTimeout: 120000,
    args: ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--mute-audio', '--window-size=1280,720', '--enable-precise-memory-info'] });
  const dog = setTimeout(() => { console.log('FAIL watchdog'); b.process().kill('SIGKILL'); process.exit(2); }, 280000);
  const p = await b.newPage();
  await p.setViewport({ width: 1280, height: 720 });
  const errors = [];
  p.on('pageerror', (e) => errors.push(String(e)));
  p.on('console', (m) => { if (m.type() === 'error' && !/404/.test(m.text())) errors.push(m.text()); });
  p.on('response', (r) => { if (r.status() >= 400 && !/favicon/.test(r.url())) errors.push(r.status() + ' ' + r.url()); });
  // sound level: an analyser on everything that goes to the speakers, in every frame
  await p.evaluateOnNewDocument(() => {
    const connect = AudioNode.prototype.connect;
    AudioNode.prototype.connect = function (to, ...a) {
      if (to instanceof AudioDestinationNode && !(this instanceof AnalyserNode)) { window.tap = this.context.createAnalyser(); window.tap.fftSize = 8192; connect.call(this, window.tap); }
      return connect.call(this, to, ...a);
    };
  });
  await p.goto(`http://127.0.0.1:${server.address().port}/test/mania/page.html`);
  const ev = (f, ...a) => p.evaluate(f, ...a);
  const start = (what, o) => ev((w, o) => T.start(w, o).then(() => null, (e) => String(e)), what, o || {});
  const state = () => ev(() => T.run.state()), raw = () => ev(() => T.raw());
  const shot = (n) => p.screenshot({ path: path.join(out, `${part}-${n}.png`) });
  const press = (m) => ev((m) => T.run.buttons(m), m);
  const loud = () => ev(() => { const w = T.frame.contentWindow; if (!w.tap) return -1; const d = new Float32Array(8192); w.tap.getFloatTimeDomainData(d); return Math.sqrt(d.reduce((s, v) => s + v * v, 0) / d.length); });
  const until = async (f, ms, what) => { const t = Date.now(); while (Date.now() - t < ms) { if (await ev(f)) return true; await sleep(100); } ok(false, 'in time: ' + what); return false; };
  const clock = () => until(() => T.raw().clock === 1, 20000, 'the title card is over');
  const list = () => ev(() => Desktop.games.mania.listSaves());
  const x = () => ev(() => { const w = T.frame.contentWindow, M = w.Module, at = M._malloc(16); M._web_map_player(at); const v = new Int32Array(M.HEAPU8.buffer, at, 2); const r = [v[0], v[1]]; M._free(at); return r; });
  const rest = async () => { for (let a = await x(), i = 0; i < 40; i++) { await sleep(200); const b = await x(); if (a[0] === b[0] && a[1] === b[1]) return; a = b; } }; // stands still
  const picture = () => ev(() => { const c = document.createElement('canvas'); c.width = 160; c.height = 90; const g = c.getContext('2d'); g.drawImage(T.run.canvas, 0, 0, 160, 90); return g.getImageData(0, 0, 160, 90).data.reduce((h, v) => (h * 31 + v) | 0, 7); });

  // game time, not wall time: a software-rendered Chrome is slower than 60 frames a second
  const frames = async (n) => { const to = (await raw()).frame + n; await p.waitForFunction((to) => T.raw().frame >= to, { timeout: 60000, polling: 20 }, to); };

  const parts = {
    async saves() {
      ok((await list()).every((s) => s === null), 'no saves: 8 empty slots');
      // a file with made-up records: slot 2 = Knuckles in Press Garden 2, slot 4 finished, Encore bank 1 and bank 5
      await ev(() => {
        const rec = (d, base, o) => { const v = new DataView(d.buffer); for (const [k, x] of Object.entries(o)) v.setInt32(base + Number(k), x, true); };
        const m = new Uint8Array(0x10000 / 4), e = new Uint8Array(0x1400);
        rec(m, 0x800, { 0x58: 1, 0x5c: 3, 0x60: 4, 0x64: 7, 0x68: 12340, 0x70: 0b101, 0x104: 0x5d000000 | (5 << 8) | 9 });
        rec(m, 0x1000, { 0x58: 2, 0x5c: 0, 0x60: 12, 0x64: 9, 0x70: 127 });
        rec(m, 11 * 0x400, { 0x58: 1, 0x5c: 6, 0x60: 2, 0x64: 3, 0x110: 1 | (16 << 8) });
        rec(e, 2 * 0x400, { 0x58: 1, 0x5c: 6, 0x60: 0, 0x64: 3, 0x100: 0x5e000000 | 8 | (2 << 8) | (1 << 20) });
        T.files.set('SaveData.bin', m); T.files.set('SaveDataEncore.bin', e);
      });
      const s = await list();
      console.log(JSON.stringify(s, null, 0));
      ok(s[2] && s[2].zone === '4' && s[2].act === 2 && s[2].char === '2' && s[2].lives === 7 && s[2].emeralds === 2 && s[2].cart === 'Mania Mode', 'a Mania Mode save');
      ok(s[4] && s[4].done && s[4].emeralds === 7 && s[4].char === '3', 'a finished save');
      ok(s[1] && s[1].cart === 'Encore Mode' && s[1].char === '0' && s[1].buddy === '5', 'an Encore save');
      ok(s[5] && s[5].cart === 'Encore Mode' && s[5].char === '4' && s[5].buddy === '1', 'an Encore save of the second file');
      await ev(async () => { await Desktop.games.mania.deleteSave(5); await Desktop.games.mania.deleteSave(2); });
      const t = await list();
      ok(!t[5] && !t[2] && t[1] && t[4], 'deleting two leaves the others');
      ok(await start({ newGame: 0, char: '4' }, { plus: 0 }) !== null && await ev(() => /Plus/.test(T.failed)), 'Mighty without Plus is refused', await ev(() => T.failed));
      ok(await start({ newGame: 0, char: '0', cart: 'Encore Mode' }, { plus: 0 }) !== null, 'Encore without Plus is refused');
      ok(await start({ continue: 7 }) !== null, 'continuing an empty slot is refused', await ev(() => T.failed));
      ok(!(await list())[0], 'a refused start wrote nothing');
    },
    async play() {
      ok(await start({ newGame: 0, char: '3' }, { zoom: 0, shape: '16:9' }) === null, 'new game in slot 1');
      await shot('1-first'); await clock();
      let s = await state(); console.log(JSON.stringify(s), JSON.stringify(await raw()));
      ok(s.inLevel && s.zone === '0' && s.act === 1 && s.char === '3' || s.char === '0', 'starts in Green Hill 1, no intro');
      await shot('2-level');
      const from = await x(); await press(RIGHT); await frames(80); const to = await x(); await press(0);
      ok(to[0] > from[0] + 120, 'RIGHT walks', [from, to]);
      await rest(); const ground = (await x())[1]; await press(A); await frames(14); const high = (await x())[1]; await press(0);
      ok(high < ground - 20, 'A jumps', [ground, high]);
      await rest(); const real = await x(); await p.keyboard.down('ArrowRight'); await frames(40); await p.keyboard.up('ArrowRight'); await p.mouse.click(600, 300); await p.keyboard.press('Enter'); await sleep(200);
      const after = await x(); ok(JSON.stringify(after) === JSON.stringify(real), 'the page keyboard and mouse do nothing', [real, after]);
      await sleep(500); const v = await loud(); ok(v > 0.0005, 'there is sound', v);
      // our pause
      await press(START); await sleep(500); s = await raw(); ok(s.clock === 1 && !s.paused, 'Start opens no pause menu of the game'); await press(0); await shot('3-after-start');
      await press(RIGHT); await sleep(300); await ev(() => T.run.pause(true)); await sleep(400);
      const a = [await picture(), (await raw()).frame, await x()], audio = await ev(() => T.frame.contentWindow.ManiaEngine.audio().currentTime); await shot('4-paused'); await sleep(1500);
      const c = [await picture(), (await raw()).frame, await x()];
      ok(JSON.stringify(a) === JSON.stringify(c), 'pause freezes picture and game', [a, c]);
      ok(await ev((t) => { const k = T.frame.contentWindow.ManiaEngine.audio(); return k.state === 'suspended' && k.currentTime - t < 0.05; }, audio), 'pause stops the sound');
      await press(0); await ev(() => T.run.pause(false)); await frames(30); await sleep(500);
      ok( await loud() > 0.0005, 'resume: picture and sound go on');
      // live options
      const size = async () => { await frames(5); const r = await raw(); return [r.width, r.height]; };
      ok(await ev(() => T.run.set('zoom', 1)) && (await size())[1] === 288, 'zoom 1', await size()); await shot('5-zoom1');
      ok(await ev(() => T.run.set('zoom', 2)) && (await size())[1] === 352, 'zoom 2', await size()); await shot('6-zoom2');
      ok(await ev(() => T.run.set('shape', '4:3')) && (await size())[0] === 472, '4:3', await size()); await shot('7-43');
      ok(await ev(() => T.run.set('shape', 'fill')), 'fill', await size()); await shot('8-fill');
      await ev(() => { T.run.set('zoom', 0); T.run.set('shape', '16:9'); });
      ok(JSON.stringify(await ev(() => ['music', 'sfx', 'jump', 'bossZoom', 'flightAssist', 'flightCancel'].map((n) => { const w = T.frame.contentWindow.Module; T.run.set(n, { music: 50, sfx: 60, jump: 20 }[n] ?? 1); return w._web_get_option({ music: 0, sfx: 1, jump: 2, bossZoom: 3, flightAssist: 4, flightCancel: 5 }[n]); }))) === '[40,60,20,1,0,1]', 'volumes, boss zoom, flight assist and cancel reach the engine');
      ok(await ev(() => T.run.set('looseCamera', 1) && !T.run.set('sidekick', 1) && !T.run.set('plus', 1)), 'loose camera is live; what Mania has not says so');
      await ev(() => T.run.set('music', 0)); await ev(() => T.run.set('sfx', 0)); await frames(30); await sleep(400); ok(await loud() < 0.0005, 'volumes at 0 are silent', await loud());
      // swap, fast forward, restart
      await sleep(500); s = await state(); ok(s.canSwap, 'a swap is offered', s.char); await ev(() => T.run.action('swap', true)); await frames(40); ok((await state()).char === '1', 'swap: now Tails', await state()); await shot('9-swap');
      const t0 = await raw(); await sleep(1000); const t1 = await raw(); console.log('frames a second in this Chrome:', t1.frame - t0.frame);
      await press(RIGHT); await frames(90); await press(0); ok(await ev(() => T.run.restartLevel()), 'restart level'); await frames(30); await clock(); const back = await x(); ok(back[0] < 400, 'restart: at the start again', back); await shot('10-restart');
      await ev(() => T.stop());
      const l = await list(); console.log(JSON.stringify(l[0]), JSON.stringify(await ev(() => T.writes)));
      ok(l[0] && l[0].zone === '0' && l[0].cart === 'Mania Mode', 'after stop the slot is on the host'); ok(l.slice(1).every((e) => !e), 'and no other');
      ok(await start({ continue: 0 }) === null, 'continue'); await clock(); s = await state(); ok(s.inLevel && s.zone === '0', 'continue: in the level', s); await shot('11-continue'); await ev(() => T.stop());
    },
    async level() {
      await start({ newGame: 5, char: '2' }, {}); await clock(); ok((await state()).char === '2', 'new game in slot 6, Knuckles'); await shot('1-slot6'); await ev(() => T.stop());
      const l = await list(); ok(l[5] && l[5].char === '2' && l.filter(Boolean).length === 1, 'slot 6 is saved, alone', l[5]);
      const before = await ev(() => { T.writes.length = 0; return [...T.files].map(([n, b]) => [n, b.reduce((h, v) => (h * 31 + v) | 0, 7)]); });
      for (const [zone, act, char, name] of [[2, 2, '1', 'Studiopolis Zone 2'], [7, 1, '2', 'Mirage Saloon'], [6, 1, '0', 'Hydrocity'], [11, 2, '3', 'Titanic Monarch'], [12, 1, '0', 'Egg Reverie']]) {
        ok(await start({ level: { zone, act }, char }, { music: 0 }) === null, `level ${zone}-${act}`, await ev(() => T.failed));
        await frames(170); const s = await state(), r = await raw();
        console.log(name); ok(s.zone === String(zone) && s.act === act && s.char === char.replace('3', '0'), `it is ${r.folder}/${r.id}`, s); await shot(`2-level-${zone}-${act}`); await ev(() => T.stop());
      }
      ok(JSON.stringify(before) === JSON.stringify(await ev(() => [...T.files].map(([n, b]) => [n, b.reduce((h, v) => (h * 31 + v) | 0, 7)]))) && await ev(() => T.writes.length === 0), 'the levels wrote nothing');
    },
    async encore() {
      const P = { plus: 1 };
      ok(await start({ newGame: 0, char: '0', cart: 'Encore Mode' }, P) === null, 'Encore in slot 1', await ev(() => T.failed)); await clock(); let r = await raw(), s = await state();
      ok(r.category === 'Encore Mode' && s.zone === '0' && r.buddy && r.swap === 2, 'Encore, Green Hill 1, with a partner', [r, s]); await shot('1-encore'); await frames(20); await ev(() => T.run.action('swap', true)); await frames(40); ok((await state()).char === '4', 'swap: Mighty'); await shot('2-swap'); await ev(() => T.stop());
      ok(await start({ newGame: 6, char: '0', buddy: '5', cart: 'Encore Mode' }, P) === null, 'Encore in slot 7 with Ray'); await clock(); await frames(20); await ev(() => T.run.action('swap', true)); await frames(40); ok((await state()).char === '5', 'swap: Ray'); await shot('3-ray'); await ev(() => T.stop());
      ok(await start({ newGame: 1, char: '4' }, P) === null, 'Mania Mode with Mighty'); await clock(); ok((await state()).char === '4' && (await raw()).category === 'Mania Mode', 'Mighty in Mania Mode'); await shot('4-mighty'); await ev(() => T.stop());
      ok(await start({ newGame: 2, char: '2', buddy: '1', cart: 'Encore Mode' }, P) === null, 'Encore levels with Knuckles and Tails'); await clock(); s = await state(); r = await raw(); ok(s.char === '2' && r.category === 'Encore Mode' && r.swap === 1, 'free swap there', s); await shot('5-kt'); await ev(() => T.stop());
      const l = await list(); console.log(JSON.stringify(l), await ev(async () => new TextDecoder().decode(await Host.read('mania', 'slots.json'))));
      ok(l[0].cart === 'Encore Mode' && l[0].buddy === '4' && l[6].cart === 'Encore Mode' && l[6].buddy === '5' && l[1].cart === 'Mania Mode' && l[1].char === '4' && l[2].char === '2', 'all four are listed');
      ok(await start({ continue: 6 }, P) === null, 'continue the Encore game in slot 7'); await clock(); r = await raw(); ok(r.category === 'Encore Mode' && r.swap === 2 && r.buddy, 'it is Encore', r); await shot('6-continue'); await ev(() => T.stop());
      ok(await start({ level: { zone: 5, act: 1 }, char: '5', cart: 'Encore Mode' }, P) === null, 'an Encore level with Ray'); await sleep(2500); r = await raw(); ok(r.category === 'Encore Mode' && r.folder === 'SSZ1', r.name); await shot('7-level'); await ev(() => T.stop());
    },
    async twice() {
      const cdp = await b.target().createCDPSession(), mem = async () => { const { processInfo } = await cdp.send('SystemInfo.getProcessInfo'); let kb = 0; for (const q of processInfo) if (q.type === 'renderer') { try { kb += Number(/VmRSS:\s+(\d+)/.exec(fs.readFileSync(`/proc/${q.id}/status`))[1]); } catch (e) {} } return Math.round(kb / 1024); };
      const gc = async () => { const c = await p.createCDPSession(); await c.send('HeapProfiler.collectGarbage'); await sleep(1500); await c.send('HeapProfiler.collectGarbage'); await c.detach(); await sleep(1500); };
      const idle0 = await mem(), idle = [], busy = [];
      for (let i = 0; i < 5; i++) {
        ok(await start({ newGame: i % 2, char: '3' }, { music: 0 }) === null, `run ${i + 1}`); await clock(); await press(RIGHT); await sleep(2500); await press(0); busy.push(await mem()); if (i === 1) await shot('second'); await ev(() => T.stop()); await gc(); idle.push(await mem());
      }
      console.log('renderer MB: before', idle0, 'running', busy, 'after each', idle);
      ok(idle[4] - idle[0] < 150 && busy[4] - busy[1] < 200, 'memory does not grow from run to run');
      ok((await p.frames()).length === 1, 'no frame is left');
    },
    async end() {
      // the game's own way back to its menu: a save with one life, lost to the first enemies, then Game Over
      await ev(() => { const m = new Uint8Array(0x10000), v = new DataView(m.buffer); for (const [k, x] of [[0x58, 1], [0x5c, 1], [0x60, 0], [0x64, 1], [0x6c, 50000]]) v.setInt32(3 * 0x400 + k, x, true); T.files.set('SaveData.bin', m); });
      ok(await start({ continue: 3 }, { music: 0 }) === null, 'a save with one life'); await clock(); ok((await state()).lives === 1, 'one life');
      const seen = new Set(), t = Date.now();
      await ev(() => T.run.action('ff', true));
      for (let i = 0; !(await ev(() => T.ended)) && Date.now() - t < 150000; i++) { seen.add((await raw()).folder); await press(i % 50 < 40 ? RIGHT : LEFT); await sleep(100); if (i % 100 === 99) await shot('progress-' + i); }
      const r = await raw();
      ok(await ev(() => T.ended) === 'menu', 'the end is reported', r); ok(r.level === 1 && r.paused === 1 && !(await state()).inLevel, 'parked before the menu scene was loaded', [...seen]); await sleep(500); await shot('ended');
      await ev(() => T.stop()); console.log(JSON.stringify((await list())[3]));
    },
    async skip() {
      // the Angel Island cutscene (the start skips it, so it is loaded by hand)
      const scene = () => ev(() => { const M = T.frame.contentWindow.Module, c = JSON.parse(M.UTF8ToString(M._web_map_scenes())).findIndex((x) => x.name === 'Cutscenes'); M._web_map_return(c, 0); });
      for (const mode of [0, 1, 2]) {
        ok(await start({ newGame: 0, char: '3' }, { music: 0, skip: mode }) === null, 'start, skip ' + mode); await clock(); await scene(); await until(() => T.raw().folder === 'AIZ', 20000, 'Angel Island');
        if (mode === 2) { ok(await until(() => T.raw().folder === 'GHZ', 20000, 'skipped by itself'), 'auto: skipped'); }
        else {
          await until(() => T.raw().skip === 1, 20000, 'the cutscene can be skipped'); const s = await state(); ok(s.canSkip === (mode === 1), 'canSkip', s.canSkip); await shot('cutscene-' + mode);
          await press(START); await frames(20); await press(0); await frames(60); ok((await raw()).folder === 'AIZ', 'Start alone does not skip');
          await ev(() => T.run.action('skip', true)); await frames(120); ok((await raw()).folder === (mode === 1 ? 'GHZ' : 'AIZ'), 'skip', (await raw()).folder);
        }
        await ev(() => T.stop());
      }
    },
  };
  try { await parts[part](); } catch (e) { ok(false, 'test stopped: ' + (e.stack || e)); try { console.log(await ev(() => T.frame && T.frame.contentWindow.ManiaEngine.log.slice(-25).join('\n'))); await shot('error'); } catch (x) {} }
  ok(errors.length === 0, 'no page errors', errors.slice(0, 6));
  console.log(bad ? `${bad} FAILED` : 'ALL OK');
  clearTimeout(dog); await b.close(); server.close(); process.exit(bad ? 1 : 0);
})();
