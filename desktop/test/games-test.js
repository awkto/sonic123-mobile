// SPDX-License-Identifier: MIT
// All five games through the shell: first start with the game files added, a new game in slot 1, playing, pause, every quick option live,
// the level map, save and quit, continue after the app was closed and opened again, a level start that must not touch a save, and
// switching between the games with the memory looked at. The same steps in headless Chrome and in the packaged app.
//   CHROME=<chrome> NODE_PATH=<puppeteer-core> node test/games-test.js http://localhost:8700/ <folder with game files> <screenshots> [parts]
//   NODE_PATH=<puppeteer-core> xvfb-run -a -s "-screen 0 1920x1080x24" node test/games-test.js <AppImage or program> <game files> <screenshots> [parts]
// parts: game ids, "rules" (what each game offers, Mighty / Ray / Encore, a CD slot's own rules, a failed start) and "switch", joined by commas (default: all; do them in one go: "switch" then runs with saves there). HOLD=<ms> between switches, PORT=<debugging port>. V=1 prints the console.
'use strict';
const pt = require('puppeteer-core'), fs = require('fs'), path = require('path'), os = require('os'), { spawn, execSync } = require('child_process');
const [what, games, out, parts] = process.argv.slice(2), WEB = /^http/.test(what), PORT = +process.env.PORT || 9333, MODE = WEB ? 'web' : 'app';
const FILE = { s1: 's1/Data.rsdk', s2: 's2/Data.rsdk', cd: 'cd/Data.rsdk', s3k: 's3k/Sonic_Knuckles_wSonic3.bin', mania: 'mania/Data.rsdk' };
const ALL = ['s1', 's2', 'cd', 's3k', 'mania'], todo = (parts || ALL.join() + ',rules,switch').split(',');
const FIRST = { s1: 'ghz', s2: 'ehz', cd: 'pp', s3k: 'aiz', mania: '0' }, LEVEL = { s1: [2, 2], s2: [1, 2], cd: [2, 3], s3k: [3, 2], mania: [4, 2] }; // [zone index, act]
fs.mkdirSync(out, { recursive: true });
const HOME = fs.mkdtempSync(path.join(os.tmpdir(), 'classics-'));
let bad = 0, b, p, child, errs = [];
const ok = (c, w) => { console.log((c ? 'PASS ' : 'FAIL ') + w); if (!c) bad++; return c; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const leave = (n) => { try { if (child) process.kill(-child.pid, 'SIGKILL'); } catch (e) { /* gone */ } try { if (b && b.process()) b.process().kill('SIGKILL'); } catch (e) { /* gone */ } fs.rmSync(HOME, { recursive: true, force: true }); process.exit(n); };
setTimeout(() => { console.log('FAIL watchdog'); leave(3); }, (+process.env.TIME || 300) * 1000);
const GL = ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--mute-audio', '--js-flags=--expose-gc'];

async function open() {
  if (WEB) {
    b = await pt.launch({ executablePath: process.env.CHROME, headless: true, userDataDir: HOME, protocolTimeout: 120000, args: GL });
    p = await b.newPage();
    await p.setViewport({ width: 1920, height: 1080 });
  } else {
    child = spawn(what, [...GL, '--remote-debugging-port=' + PORT, '--inspect=' + (PORT + 1)], { env: { ...process.env, SONIC_CLASSICS_HOME: HOME, APPIMAGE_EXTRACT_AND_RUN: '1', PATH: '/usr/bin:/bin', JAVA_HOME: '' }, detached: true, stdio: 'ignore' });
    child.over = new Promise((r) => child.on('exit', r));
    b = null;
    for (let i = 0; i < 200 && !b; i++) { await sleep(200); b = await pt.connect({ browserURL: 'http://127.0.0.1:' + PORT, defaultViewport: null, protocolTimeout: 120000 }).catch(() => null); }
    for (p = null; !p; await sleep(100)) p = (await b.pages()).find((q) => q.url().startsWith('app://'));
  }
  p.on('pageerror', (e) => errs.push('page: ' + e.message));
  p.on('console', (m) => { if (process.env.V) console.log('  | ' + m.text().slice(0, 300)); if (m.type() === 'error' && !/404/.test(m.text())) errs.push(m.text()); });
  if (WEB) await p.goto(what + '?data=none/'); // nothing on the server: the files are the ones added
  await until(async () => p.evaluate(() => !!(window.Desktop && Desktop.shell)), 20000, 'the shell is up');
  await sleep(600);
}
async function close() {
  if (WEB) return b.close();
  await p.evaluate(() => { DesktopHost.quit(); }).catch(() => {});
  if (!ok(await Promise.race([child.over.then(() => true), sleep(8000).then(() => false)]), 'the app closes')) process.kill(-child.pid, 'SIGKILL');
  await sleep(500);
}
async function main(expr) { // in Electron's main process
  const t = await (await fetch(`http://127.0.0.1:${PORT + 1}/json`)).json(), ws = new WebSocket(t[0].webSocketDebuggerUrl);
  await new Promise((r) => { ws.onopen = r; });
  await new Promise((res) => { ws.onmessage = res; ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression: `(() => { const E = process.mainModule.require('electron'); return ${expr}; })()` } })); });
  ws.close();
}
const until = async (f, ms, w) => { const t = Date.now(); while (Date.now() - t < ms) { if (await f()) return true; await sleep(100); } ok(false, 'in time: ' + w); return false; };
const scr = () => p.evaluate(() => Desktop.shell.state.scr), text = () => p.evaluate(() => document.getElementById('app').textContent);
const click = (s) => p.evaluate((s) => { const e = document.querySelector(s); if (!e) throw new Error('no ' + s); e.click(); }, s);
const shot = (n) => p.screenshot({ path: `${out}/${MODE}-${n}.png` }), pic = async () => Buffer.from(await p.screenshot()).toString('base64');
const st = () => p.evaluate(() => { const r = Desktop.shell.run(); return r && r.run ? r.run.state() : null; });
/** all save files of a game, as one string */
const files = (g) => p.evaluate(async (g) => { const o = {}; for (const n of (await Host.list(g)).sort()) { const v = await Host.read(g, n); let h = 0; for (const x of v) h = h * 31 + x | 0; o[n] = v.length + ':' + h; } return JSON.stringify(o); }, g);
const goHome = async () => { for (let i = 0; i < 5 && (await scr()) !== 'home'; i++) { await p.keyboard.press('Escape'); await sleep(200); } };
const game = async (g) => { await goHome(); await p.keyboard.press(String(ALL.indexOf(g) + 1)); await sleep(300); };
const playing = async (w) => {
  const good = await until(async () => { const s = await scr(); return s === 'play' || s === 'load' && /Back to the menu/.test(await text()); }, 90000, w);
  if (!good || (await scr()) !== 'play') { ok(false, w + ': ' + await text()); return false; }
  return until(async () => { const s = await st(); return s && s.inLevel; }, 40000, w + ': in a level');
};
const quit = async () => { if ((await scr()) === 'play') { await p.keyboard.press('Escape'); await until(async () => (await scr()) === 'pause', 4000, 'pause'); } await click('[data-run=saves]'); await until(async () => ['saves', 'levels'].includes(await scr()), 15000, 'back in the menu'); };

async function setup() {
  ok(await scr() === 'setup', 'first start: asks for the game files'); await shot('first');
  if (WEB) for (const g of ALL.filter((x) => todo.includes('switch') || todo.includes('rules') || todo.includes(x))) {
    const [c] = await Promise.all([p.waitForFileChooser(), p.click(`[data-pick=${g}]`)]);
    await c.accept([path.join(games, FILE[g])]);
    await until(() => p.evaluate((g) => document.querySelector(`[data-pick=${g}]`).textContent === 'Change', g), 60000, g + ' is added');
  } else {
    await main(`(E.dialog.showOpenDialog = async () => ({ canceled: false, filePaths: [${JSON.stringify(games)}] }), 1)`);
    await click('[data-pickdir]');
    await until(async () => /pictures are made|menu pictures: /.test(await text()), 150000, 'pictures');
    ok(!/menu pictures: /.test(await text()), 'files added, pictures made');
    for (const g of ALL) ok(fs.existsSync(path.join(HOME, 'art', g, 'title.png')), g + ' has its pictures');
  }
  await shot('added'); await click('#first'); await sleep(500);
  ok(await scr() === 'home', 'Done: home');
}

async function first(g) {
  await game(g); await shot(g + '-home'); await p.keyboard.press('s'); await sleep(200); await p.keyboard.press('1'); await sleep(200); await shot(g + '-new'); await p.keyboard.press('Enter');
  if (!await playing(g + ' new game')) { await shot(g + '-failed'); await p.keyboard.press('Escape'); await sleep(1000); return false; }
  const s0 = await st(); ok(s0.zone === FIRST[g] && s0.act === 1, `${g}: new game starts in ${s0.zone} ${s0.act}`);
  await sleep(7000);
  await p.keyboard.press('Enter'); await sleep(1500); // the skip key: a cutscene at the start
  await p.keyboard.down('ArrowRight'); await sleep(1500); await p.keyboard.down('KeyZ'); await sleep(200); const a = await pic(); await p.keyboard.up('KeyZ'); await sleep(500); await p.keyboard.up('ArrowRight');
  ok(a !== await pic(), g + ': the picture moves'); await shot(g + '-play');
  await p.keyboard.press('Escape'); ok(await until(async () => (await scr()) === 'pause', 4000, 'pause'), g + ': Escape pauses'); await sleep(900);
  const one = await pic(); await sleep(700); ok(one === await pic(), g + ': paused, nothing moves'); await shot(g + '-pause');
  // every option of the pause menu, all values and back: none may be refused
  const rows = await p.evaluate(async () => {
    const r = [], names = [...new Set([...document.querySelectorAll('.pr [data-set]')].map((e) => e.dataset.set))], t = document.getElementById('toast');
    for (const n of names) {
      const at = document.querySelector(`.pr [data-set="${n}"].on`).dataset.v, all = [...document.querySelectorAll(`.pr [data-set="${n}"]`)].map((e) => e.dataset.v);
      t.textContent = ''; t.className = '';
      for (const v of [...all, at]) { document.querySelector(`.pr [data-set="${n}"][data-v="${v}"]`).click(); await new Promise((z) => setTimeout(z, 60)); }
      r.push(n.split('|')[1] + (t.className ? ' REFUSED' : ''));
    }
    for (const e of document.querySelectorAll('.pr input[type=range]')) { const v = e.value; for (const x of [0, 50, v]) { e.value = x; e.dispatchEvent(new Event('input', { bubbles: true })); await new Promise((z) => setTimeout(z, 60)); } r.push(e.dataset.sl + (t.className ? ' REFUSED' : '')); }
    return r;
  });
  ok(rows.length > 4 && !rows.some((r) => /REFUSED/.test(r)), `${g}: live options ${rows.join(', ')}`);
  await click('[data-set="all|zoom"][data-v="1"]'); await p.keyboard.press('Escape'); await until(async () => (await scr()) === 'play', 3000, 'resume'); await sleep(1500); await shot(g + '-zoom');
  const r1 = await pic(); await sleep(400); ok(r1 !== await pic(), g + ': goes on after the pause');
  await p.keyboard.press('Escape'); await sleep(400); await click('[data-set="all|zoom"][data-v="0"]');
  const hasMap = await p.evaluate(() => !!document.querySelector('[data-run=map]')); ok(hasMap === (g !== 'mania'), `${g}: level map ${hasMap ? 'offered' : 'not offered'}`);
  if (hasMap) {
    await click('[data-run=map]'); ok(await until(async () => ((await st()) || {}).mapOpen, 15000, 'map'), g + ': the map opens'); await sleep(2500); await shot(g + '-map');
    await p.keyboard.press('Escape'); ok(await until(async () => (await scr()) === 'pause' && p.evaluate(() => !!document.querySelector('[data-run=resume]')), 6000, 'map closed'), g + ': Escape closes it, back in the pause menu');
  }
  await p.keyboard.press('Escape'); await sleep(500); await quit(); await sleep(300); await shot(g + '-saved');
  const e = await p.evaluate(() => { const e = Desktop.shell.state; return { slot: e.slot, used: !document.querySelectorAll('.slot')[0].classList.contains('empty'), frames: document.querySelectorAll('iframe').length }; });
  ok(e.used && e.slot === 0 && !e.frames, `${g}: saved in slot 1, the engine is gone ${JSON.stringify(e)}`);
  return true;
}
async function again(g) {
  await game(g); ok(/Continue/.test(await text()), g + ': Continue is offered after a restart'); await p.keyboard.press('Enter');
  if (!await playing(g + ' continue')) { await shot(g + '-failed2'); await p.keyboard.press('Escape'); await sleep(1000); return; }
  const s = await st(); ok(s.zone === FIRST[g] && s.act === 1 && s.lives >= 2, `${g}: continues in ${s.zone} ${s.act}, ${s.lives} lives`); await sleep(4000); await shot(g + '-continue');
  await quit(); await sleep(300);
  // one level start, which writes nothing
  const before = await files(g), [z, a] = LEVEL[g];
  await click('[data-go=levels]'); await sleep(200); await click(`[data-z="${z}"][data-act="${a}"]`); await sleep(200); await shot(g + '-levels');
  if (g === 'cd') ok((await p.evaluate(() => [...document.querySelectorAll('[data-per]')].map((e) => e.dataset.per).join())) === 'good,bad', 'cd: act 3 has two futures only');
  const want = await p.evaluate((g, z) => GAMES.find((x) => x.id === g).zones[z].id, g, z); await click('[data-play]');
  if (!await playing(g + ' level')) return;
  const l = await st(); ok(l.zone === want && l.act === a, `${g}: level start ${l.zone} ${l.act}${l.period ? ' ' + l.period : ''}`); await sleep(6000); await shot(g + '-level');
  await quit(); ok(before === await files(g), g + ': the level start wrote no save'); await goHome();
}
async function rules() {
  const set = (k, v) => click(`[data-set="${k}"][data-v="${v}"]`), has = (q) => p.evaluate((q) => !!document.querySelector(q), q), off = (q) => p.evaluate((q) => document.querySelector(q).disabled, q);
  const keys = async (g) => { await game(g); await p.keyboard.press('c'); await sleep(200); return p.evaluate(() => [...document.querySelectorAll('[data-bind$="|0"]')].map((e) => e.dataset.bind.split('|')[0]).join(' ')); };
  for (const [g, no] of [['s1', 'swap super pocket'], ['s2', 'super pocket'], ['cd', 'swap super pocket'], ['s3k', 'pocket'], ['mania', 'map']]) { const k = (await keys(g)).split(' '); ok(!no.split(' ').some((x) => k.includes(x)) && k.includes('pause') && (g === 'mania' || k.includes('map')), `${g}: keys ${k.join(' ')}`); }
  for (const [g, no] of [['s1', 'sidekick'], ['cd', 'sidekick'], ['mania', 'sidekick'], ['s3k', 'soundtrack']]) { await game(g); await p.keyboard.press('o'); await sleep(200); ok(!(await has(`[data-set$="|${no}"]`)), `${g}: no row ${no}`); await shot(g + '-options'); }
  await game('s3k'); await p.keyboard.press('o'); await sleep(200); ok(!(await has('[data-set="all|zoom"][data-v="2"]')), 's3k: one zoom step');
  await p.keyboard.press('Escape'); await sleep(200); await p.keyboard.press('s'); await p.keyboard.press('3'); await sleep(200); await set('s3k|cart', 1); await sleep(200);
  ok(await off('[data-set="s3k|ch"][data-v="2"]') && !(await off('[data-set="s3k|ch"][data-v="3"]')) && await has('[data-set="s3k|ch"][data-v="1"].on'), 's3k: Sonic & Knuckles has Sonic and Knuckles'); await set('s3k|cart', 2);
  // Mania: Ray, Encore, and neither without Plus
  await game('mania'); await p.keyboard.press('s'); await p.keyboard.press('2'); await sleep(200); await set('mania|ch', 5); await shot('mania-ray-new'); await click('[data-play]');
  if (await playing('Ray')) { ok((await st()).char === '5', 'Ray plays'); await sleep(5000); await shot('mania-ray'); await quit(); }
  await p.keyboard.press('3'); await sleep(200); await set('mania|ch', 1); await set('mania|cart', 1); await click('[data-play]');
  if (await playing('Encore')) { await sleep(5000); await shot('mania-encore'); await quit(); }
  ok(/Encore Mode/.test(await p.evaluate(() => document.querySelectorAll('.slot')[2].textContent)), 'the slot says Encore Mode'); await shot('mania-slots');
  await click('[data-play]'); if (await playing('Encore continued')) await quit();
  await click('[data-go=options]'); await sleep(200); await set('mania|plus', 0); await click('[data-go=saves]'); await sleep(200); await p.keyboard.press('4'); await sleep(200);
  ok(await off('[data-set="mania|ch"][data-v="4"]') && await off('[data-set="mania|ch"][data-v="5"]') && await off('[data-set="mania|cart"][data-v="1"]'), 'without Plus: no Mighty, Ray, Encore');
  // a start that fails is said once: Encore's slot without Plus
  await p.evaluate(() => { window.fails = 0; new MutationObserver((l) => { for (const m of l) for (const n of m.addedNodes) if (n.classList && n.classList.contains('load') && /Back to the menu/.test(n.textContent)) window.fails++; }).observe(document.getElementById('app'), { childList: true }); });
  const before = errs.length; await p.keyboard.press('3'); await sleep(200); await click('[data-play]'); await until(async () => /Back to the menu/.test(await text()), 30000, 'the message'); await sleep(1000);
  ok(await p.evaluate(() => window.fails) === 1, 'a failed start is said once: ' + await text()); await shot('failed'); errs.length = before;
  await p.keyboard.press('Escape'); await until(async () => (await scr()) === 'saves', 12000, 'back from the message'); ok(!(await has('iframe')), 'its engine page is gone');
  await click('[data-go=options]'); await sleep(200); await set('mania|plus', 1);
  // Sonic CD: two slots with their own rules, continued
  const side = () => p.evaluate(async () => new TextDecoder().decode(await Host.read('cd', 'TimeFlashSaves.ini')));
  await game('cd'); await p.keyboard.press('s'); await p.keyboard.press('6'); await sleep(200); await set('cd|Mode', 1); await set('cd:5|noBoss', 1); await click('[data-play]'); if (await playing('cd slot 6')) await quit();
  await p.keyboard.press('7'); await sleep(200); await set('cd|Mode', 4); await click('[data-play]'); if (await playing('cd slot 7')) await quit();
  for (const [n, m, nb] of [[6, 'free', 1], [7, 'original', 0]]) {
    await p.keyboard.press(String(n)); await sleep(200); ok(await has(`[data-set="cd:${n - 1}|noBoss"][data-v="${nb}"].on`), `cd slot ${n} shows its no boss rule`); await click('[data-play]');
    if (await playing('cd slot ' + n + ' continued')) { ok((await st()).mode === m, `cd slot ${n}: ${(await st()).mode}`); await p.keyboard.press('Escape'); await sleep(300); ok(!(await has('[data-set$="|noBoss"]')), 'no boss acts is not offered while playing'); await quit(); }
    const l = await p.evaluate(async (n) => (await Desktop.games.cd.listSaves())[n - 1], n); ok(l.mode === m && l.noBoss === nb, `cd slot ${n} keeps ${l.mode}, no boss ${l.noBoss}`);
  }
  if (process.env.V) console.log(await side());
  await goHome();
}
const memory = async () => {
  const c = await p.createCDPSession(); for (let i = 0; i < 3; i++) { await c.send('HeapProfiler.collectGarbage'); await sleep(200); }
  const d = await c.send('Memory.getDOMCounters'); await c.detach();
  const root = WEB ? b.process().pid : child.pid, ps = execSync('ps -eo pid=,ppid=,rss=,args= -ww').toString().trim().split('\n').map((l) => l.trim().split(/\s+/)), mine = new Set([String(root)]);
  for (let n = 0; n !== mine.size;) { n = mine.size; for (const q of ps) if (mine.has(q[1])) mine.add(q[0]); }
  const rend = ps.filter((q) => mine.has(q[0]) && q.includes('--type=renderer')).map((q) => +q[2] / 1024), all = ps.filter((q) => mine.has(q[0])).reduce((s, q) => s + q[2] / 1024, 0);
  return { documents: d.documents, renderer: Math.round(Math.max(0, ...rend)), all: Math.round(all) };
};
async function switching() {
  const list = [];
  await goHome(); list.push(['start', await memory()]);
  for (const g of [...ALL, ...ALL]) {
    const before = await files(g);
    await game(g); await p.keyboard.press('s'); await sleep(200); await click('[data-slot="-1"]'); await click('[data-play]');
    if (!await playing(g + ' no save')) break;
    await sleep(+process.env.HOLD || 1500); const run = await memory();
    await p.keyboard.press('Escape'); await sleep(300); await click('[data-run=home]'); await until(async () => (await scr()) === 'home', 15000, 'home'); await sleep(700);
    if (before !== await files(g)) ok(false, g + ': No save wrote a save');
    list.push([g, await memory(), run]);
  }
  for (const [g, m, r] of list) console.log(`  ${g.padEnd(6)} after: ${m.documents} documents, page ${m.renderer} MB, all ${m.all} MB${r ? `; running: page ${r.renderer} MB, all ${r.all} MB` : ''}`);
  if (!ok(list.length === 11, 'ten switches between the games')) return;
  ok(list.slice(1).every((x) => x[1].documents <= list[0][1].documents + 1), 'no engine page stays in memory');
  ok(list[10][1].renderer - list[5][1].renderer < 150, `the second round adds little: ${list[5][1].renderer} -> ${list[10][1].renderer} MB`);
}

(async () => {
  await open(); await setup();
  const done = [];
  for (const g of ALL) if (todo.includes(g) && await first(g)) done.push(g);
  if (done.length) { await close(); await open(); ok(await scr() === 'home', 'second start: home'); for (const g of done) await again(g); }
  if (todo.includes('rules')) await rules();
  if (todo.includes('switch')) await switching();
  ok(!errs.length, 'no errors ' + [...new Set(errs)].join(' | ').slice(0, 1500));
  await close(); console.log(bad ? bad + ' FAILED' : 'all good'); leave(bad ? 1 : 0);
})().catch(async (e) => { console.log('ERROR ' + e.stack); if (p) await shot('error').catch(() => {}); leave(2); });
