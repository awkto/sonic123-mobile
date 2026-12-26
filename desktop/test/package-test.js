// SPDX-License-Identifier: MIT
// The packaged app under Xvfb: first start without data, game files from a folder, menu pictures, a new game, closing the window while
// playing, the save as a file, a second start that continues, slot 6, window modes, a second instance.
// NODE_PATH=<puppeteer-core> xvfb-run -a node test/package-test.js <AppImage or unpacked program> <folder with game files> <folder for screenshots>
'use strict';
const pt = require('puppeteer-core'), fs = require('fs'), path = require('path'), os = require('os'), { spawn, execFileSync } = require('child_process');
const [app, games, out] = process.argv.slice(2), HOME = fs.mkdtempSync(path.join(os.tmpdir(), 'classics-')), DBG = 9333, INS = 9334;
fs.mkdirSync(out, { recursive: true });
let bad = 0, child;
const ok = (c, w) => { console.log((c ? 'PASS ' : 'FAIL ') + w); if (!c) bad++; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const bye = (n) => { try { process.kill(-child.pid, 'SIGKILL'); } catch (e) { /* gone */ } process.exit(n); };
setTimeout(() => { console.log('WATCHDOG'); bye(3); }, 230000);
const args = ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--mute-audio', '--remote-debugging-port=' + DBG, '--inspect=' + INS];
const env = { ...process.env, SONIC_CLASSICS_HOME: HOME, APPIMAGE_EXTRACT_AND_RUN: '1', PATH: '/usr/bin:/bin', JAVA_HOME: '' };
/** starts the app and returns its page */
async function start() {
  child = spawn(app, args, { env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
  child.over = new Promise((r) => child.on('exit', (c) => { child.dead = true; r(c); }));
  let log = ''; child.stderr.on('data', (d) => { log += d; }); child.log = () => log;
  let b;
  for (let i = 0; i < 200 && !b; i++) { await sleep(200); b = await pt.connect({ browserURL: 'http://127.0.0.1:' + DBG, defaultViewport: null }).catch(() => null); }
  let p; for (let i = 0; i < 100 && !p; i++) { p = (await b.pages()).find((q) => q.url().startsWith('app://')); await sleep(100); }
  p.on('pageerror', (e) => ok(false, 'page: ' + e.message)); p.on('console', (m) => { if (m.type() === 'error' && !/404/.test(m.text())) console.log('  console: ' + m.text()); });
  for (let i = 0; i < 100 && !(await p.evaluate(() => window.Desktop && Desktop.shell && Desktop.shell.state.scr)); i++) await sleep(100);
  await sleep(800);
  return p;
}
/** runs code in the main process */
async function main(expr) {
  const t = await (await fetch(`http://127.0.0.1:${INS}/json`)).json(), ws = new WebSocket(t[0].webSocketDebuggerUrl);
  await new Promise((r) => { ws.onopen = r; });
  const r = await new Promise((res) => { ws.onmessage = (m) => res(JSON.parse(m.data)); ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression: `(() => { const E = process.mainModule.require('electron'); return ${expr}; })()`, returnByValue: true } })); });
  ws.close();
  if (r.result.exceptionDetails) throw new Error(JSON.stringify(r.result.exceptionDetails));
  return r.result.result.value;
}
(async () => {
  let p = await start();
  const scr = () => p.evaluate(() => Desktop.shell.state.scr), until = async (f, ms, w) => { const t = Date.now(); while (Date.now() - t < ms) { if (await f()) return true; await sleep(150); } ok(false, 'in time: ' + w); return false; };
  const click = (s) => p.evaluate((s) => { const e = document.querySelector(s); if (!e) throw new Error('no ' + s); e.click(); }, s), shot = (n) => p.screenshot({ path: `${out}/pkg-${n}.png` });
  const st = () => p.evaluate(() => { const r = Desktop.shell.run(); return r && r.run ? r.run.state() : null; });
  const inLevel = () => until(async () => { const s = await st(); return s && s.inLevel; }, 60000, 'in a level');
  const save = (n) => { try { return fs.readFileSync(path.join(HOME, 'saves', 's1', n)); } catch (e) { return null; } };

  ok(await scr() === 'setup', 'first start: asks for the game files'); await shot('first');
  ok(await p.evaluate(() => typeof require === 'undefined' && typeof process === 'undefined' && !!window.DesktopHost), 'no Node in the page, only DesktopHost');
  await main(`(E.dialog.showOpenDialog = async () => ({ canceled: false, filePaths: [${JSON.stringify(path.join(games, 's2', 'Data.rsdk'))}] }), 1)`);
  await click('[data-pick=s1]'); await until(() => p.evaluate(() => /not of Sonic 1/.test(document.body.textContent)), 5000, 'the wrong game is refused'); await shot('wrong');
  await main(`(E.dialog.showOpenDialog = async () => ({ canceled: false, filePaths: [${JSON.stringify(games)}] }), 1)`);
  await click('[data-pickdir]');
  await until(() => p.evaluate(() => /menu pictures (are made|:)/.test(document.body.textContent) || /The menu pictures: /.test(document.body.textContent)), 100000, 'pictures'); await shot('added');
  console.log('  ' + await p.evaluate(() => [...document.querySelectorAll('.note')].map((e) => e.textContent).join()));
  for (const g of ['s1', 's2', 'cd', 's3k', 'mania']) ok(fs.existsSync(path.join(HOME, 'data', g)) && fs.existsSync(path.join(HOME, 'art', g, 'title.png')), g + ': file and pictures are there');
  await p.evaluate(() => { location.hash = ''; }); await click('#app .btn.go, #app [data-go=home]'); await sleep(600); await shot('home');
  ok(await main('E.BrowserWindow.getAllWindows()[0].isFullScreen()'), 'full screen by default');
  await p.keyboard.press('F11'); await sleep(700); ok(!(await main('E.BrowserWindow.getAllWindows()[0].isFullScreen()')), 'F11: a window');
  await p.keyboard.press('s'); await sleep(200); await p.keyboard.press('1'); await p.keyboard.press('Enter'); await inLevel(); await sleep(6000); await shot('play');
  // the window closed while playing: saved, and gone
  await main('(E.BrowserWindow.getAllWindows()[0].close(), 1)');
  ok(await Promise.race([child.over.then(() => true), sleep(6000).then(() => false)]), 'closing the window ends the app');
  const a = save('SData.bin'); ok(a && a[16] === 1 && a[4] === 3, 'saves/s1/SData.bin has slot 1');
  ok(fs.existsSync(path.join(HOME, 'saves', 'shell', 'settings.json')), 'the settings are a file'); ok(!fs.readdirSync(path.join(HOME, 'saves', 's1')).some((f) => /tmp$/.test(f)), 'no temporary files left');

  p = await start();
  ok(!(await main('E.BrowserWindow.getAllWindows()[0].isFullScreen()')), 'still a window after a restart');
  ok(await p.evaluate(() => /Continue/.test(document.querySelector('.main').textContent)), 'Continue is offered'); await shot('second');
  await p.keyboard.press('Enter'); await inLevel(); ok((await st()).lives === 3, 'slot 1 continues'); await sleep(1500);
  await p.keyboard.press('Escape'); await sleep(300); await shot('pause'); await click('[data-run=saves]'); await until(async () => (await scr()) === 'saves', 8000, 'menu');
  await p.keyboard.press('6'); await p.keyboard.press('Enter'); await inLevel(); await p.keyboard.press('Escape'); await sleep(300); await click('[data-run=saves]'); await until(async () => (await scr()) === 'saves', 8000, 'menu');
  const m = save('SData-5-8.bin'); ok(m && m[32 + 16] === 1 && m[16] === 0, 'slot 6 is in SData-5-8.bin'); ok(save('SData.bin').equals(a), 'slot 1 is untouched');
  // a second start only brings the first to the front
  const t = Date.now(), two = spawn(app, args.slice(0, 5), { env, stdio: 'ignore' }), code = await Promise.race([new Promise((r) => two.on('exit', r)), sleep(20000).then(() => 'still there')]);
  ok(code !== 'still there', `a second instance leaves (${code}, ${Date.now() - t} ms)`); ok(!child.dead, 'the first goes on');
  // names from the page never leave the game's folder
  const esc = await p.evaluate(async () => { const r = []; for (const n of ['../x', '/etc/x', 'a/../../x', '..', 'C:x', 'a\\b']) r.push(await DesktopHost.write('s1', n, new Uint8Array(1)).then(() => n, () => 0)); r.push(await DesktopHost.read('../data', 'x').then(() => 'game', () => 0)); r.push((await fetch('app://classics/data/..%2f..%2f..%2f..%2f..%2f..%2fetc/passwd')).status === 404 ? 0 : 'passwd'); return r.filter(Boolean); });
  ok(!esc.length, 'names cannot leave the folder ' + esc);
  await p.evaluate(() => DesktopHost.quit()).catch(() => {}); ok(await Promise.race([child.over.then(() => true), sleep(6000).then(() => false)]), 'quit');
  console.log('  ' + HOME); console.log(bad ? bad + ' FAILED' : 'all good');
  bye(bad ? 1 : 0);
})().catch((e) => { console.log('ERROR ' + e.stack + '\n' + (child && child.log && child.log().slice(-1500))); bye(2); });
