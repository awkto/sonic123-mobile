// SPDX-License-Identifier: MIT
// A whole session in headless Chrome: new game, play, pause, save and quit, continue, a second run, slot 6, a changed key.
// GAME=s1 CHROME=<chrome> NODE_PATH=<puppeteer-core> node test/run-test.js http://localhost:8700/ <folder for screenshots>
'use strict';
const pt = require('puppeteer-core'), fs = require('fs');
const [url, out] = process.argv.slice(2), GAME = process.env.GAME || 's1', only = process.env.ONLY;
fs.mkdirSync(out, { recursive: true });
let bad = 0;
const ok = (c, w) => { console.log((c ? 'PASS ' : 'FAIL ') + w); if (!c) bad++; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
setTimeout(() => { console.log('WATCHDOG'); process.exit(3); }, 170000);
(async () => {
  const b = await pt.launch({ executablePath: process.env.CHROME, headless: true, args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--mute-audio'] });
  const p = await b.newPage(), errs = [];
  await p.setViewport({ width: 1280, height: 720 });
  p.on('console', (m) => { if (m.type() === 'error' && !/404/.test(m.text())) errs.push(m.text()); if (process.env.LOG) console.log('  ' + m.text()); });
  p.on('pageerror', (e) => errs.push('page: ' + e.message));
  const shot = (n) => p.screenshot({ path: `${out}/${GAME}-${n}.png` });
  const scr = () => p.evaluate(() => Desktop.shell && Desktop.shell.state.scr);
  const until = async (f, ms, w) => { const t = Date.now(); while (Date.now() - t < ms) { if (await f()) return true; await sleep(100); } ok(false, 'in time: ' + w); return false; };
  const st = () => p.evaluate(() => { const r = Desktop.shell.run(); return r && r.run ? r.run.state() : null; });
  const click = (sel) => p.evaluate((s) => { const e = document.querySelector(s); if (!e) throw new Error('no ' + s); e.click(); }, sel);
  const x = () => p.evaluate(() => Desktop.shell.run().run.module._s123_info(12));
  const save = (n) => p.evaluate(async (g, n) => { const v = await Host.read(g, n); return v ? Array.from(v.slice(0, 128)) : null; }, GAME, n);
  const open = async (h) => { await p.goto('about:blank'); await p.goto(url + '#' + h); await until(scr, 20000, 'shell'); await sleep(400); };
  const playing = () => until(async () => (await scr()) === 'play', 60000, 'game starts');
  const level = () => until(async () => { const s = await st(); return s && s.inLevel; }, 20000, 'in a level');

  await open(GAME + '/home'); await shot('home');
  await open(GAME + '/saves/0'); await shot('new');
  await p.keyboard.press('Enter');
  await playing(); await level(); await sleep(5000); await shot('play');
  const x0 = await x();
  await p.keyboard.down('ArrowRight'); await sleep(1200); await p.keyboard.up('ArrowRight');
  const x1 = await x();
  ok(x1 > x0 + 30, `right moves the player (${x0} -> ${x1})`);
  await p.keyboard.press('Escape'); await until(async () => (await scr()) === 'pause', 3000, 'pause');
  await sleep(300); await shot('pause');
  const steps = () => p.evaluate(() => Desktop.shell.run().run.module._s123_info(0));
  const s0 = await steps(); await sleep(500); ok(s0 === await steps(), 'paused: the engine stands still');
  await p.keyboard.press('Escape'); await sleep(500); ok((await steps()) > s0, 'resume');
  await p.keyboard.press('Escape'); await sleep(300);
  await click('[data-run=saves]'); await until(async () => (await scr()) === 'saves', 8000, 'back in the menu'); await sleep(400); await shot('saved');
  let a = await save('SData.bin'); ok(a && a[16] === 1 && a[4] === 3, 'slot 1 is in SData.bin');
  ok(await p.evaluate(() => !document.querySelector('iframe')), 'the engine is gone');
  await p.keyboard.press('Enter'); await playing(); await level();
  ok((await st()).lives === 3, 'second run: slot 1 continues'); await shot('continue');
  await p.evaluate(() => Desktop.shell.run().run.pause(true)); await p.evaluate(() => Desktop.shell.run().run.pause(false));
  await p.keyboard.press('Escape'); await sleep(200); await click('[data-run=saves]'); await until(async () => (await scr()) === 'saves', 8000, 'menu');
  // slot 6 with another character
  await p.keyboard.press('6'); await click(`[data-set="${GAME}|ch"][data-v="2"]`); await click('[data-play]');
  await playing(); await level(); await sleep(600);
  ok((await st()).char === 'knuckles', 'slot 6: Knuckles');
  await p.keyboard.press('Escape'); await sleep(300); await click('[data-run=saves]'); await until(async () => (await scr()) === 'saves', 8000, 'menu');
  const m = await save('SData-5-8.bin'), a2 = await save('SData.bin');
  ok(m && m[32 + 16] === 1 && m[32] === 2 && m[16] === 0, 'slot 6 is record 2 of SData-5-8.bin'); ok(JSON.stringify(a) === JSON.stringify(a2), 'slots 1-4 are untouched');
  // another key for jump
  await open(GAME + '/controls'); await click('[data-bind="jump|0"]'); await shot('binding'); await p.keyboard.press('KeyJ'); await sleep(300); await shot('controls');
  ok(await p.evaluate(() => document.querySelector('[data-bind="jump|0"]').textContent === 'J'), 'jump is J now');
  await sleep(500);
  await open(GAME + '/saves/5'); await p.keyboard.press('Enter'); await playing(); await level(); await sleep(4500);
  const y = () => p.evaluate(() => Desktop.shell.run().run.module._s123_info(13));
  const y0 = await y(); await p.keyboard.down('KeyZ'); await sleep(250); const yz = await y(); await p.keyboard.up('KeyZ');
  await p.keyboard.down('KeyJ'); await sleep(250); const yj = await y(); await p.keyboard.up('KeyJ');
  ok(yz === y0 && yj < y0 - 10, `J jumps after a restart, Z does not (${y0} ${yz} ${yj})`);
  ok(!errs.length, 'no errors ' + errs.join(' | '));
  await b.close(); console.log(bad ? bad + ' FAILED' : 'all good'); process.exit(bad ? 1 : 0);
})().catch((e) => { console.log('ERROR ' + e.stack); process.exit(2); });
