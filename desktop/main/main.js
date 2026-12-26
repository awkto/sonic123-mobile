// SPDX-License-Identifier: MIT
// Electron main process: one window, the app:// protocol (the app/ folder, the player's game data and the art made from it), saves as
// real files, fullscreen. Everything the player owns is in the user data folder: saves/<game>/, data/<game>/, art/<game>/.
'use strict';
const { app, BrowserWindow, protocol, ipcMain, dialog, shell, session, Menu } = require('electron');
const fs = require('fs'), fsp = fs.promises, path = require('path'), { Readable } = require('stream'), { spawn } = require('child_process');
const data = require('./data');

app.setName('Sonic Classics');
if (process.env.SONIC_CLASSICS_HOME) app.setPath('userData', path.resolve(process.env.SONIC_CLASSICS_HOME)); // another place for everything (tests, a portable copy)
const HOME = app.getPath('userData'), APP = path.join(__dirname, '..', 'app'), ORIGIN = 'app://classics';
const dir = (kind, game) => path.join(HOME, kind, game);
const isGame = (g) => typeof g === 'string' && Object.hasOwn(data.FILE, g);

if (!app.requestSingleInstanceLock()) app.quit();
else {
  protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, codeCache: true } }]);
  app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required');
  app.whenReady().then(start);
}

let win = null, closing = false;
app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.on('window-all-closed', () => app.quit());

function start() {
  Menu.setApplicationMenu(null);
  protocol.handle('app', serve);
  session.defaultSession.setPermissionRequestHandler((w, permission, cb) => cb(permission === 'fullscreen'));
  win = new BrowserWindow({
    width: 1280, height: 720, minWidth: 640, minHeight: 360, useContentSize: true, backgroundColor: '#000000', show: false, title: 'Sonic Classics', icon: path.join(__dirname, '..', 'icon', 'icon.png'),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false, sandbox: true, backgroundThrottling: false, spellcheck: false }
  });
  win.once('ready-to-show', () => win.show());
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (e, url) => { if (!url.startsWith(ORIGIN + '/')) e.preventDefault(); });
  win.on('enter-full-screen', () => win.webContents.send('fullscreen', true));
  win.on('leave-full-screen', () => win.webContents.send('fullscreen', false));
  // the page writes the running game's save first and then calls quit; a page that does not answer does not keep the window open
  win.on('close', (e) => {
    if (closing || win.webContents.isCrashed()) return;
    e.preventDefault();
    win.webContents.send('closing');
    setTimeout(quit, 4000);
  });
  win.on('closed', () => { win = null; });
  win.loadURL(ORIGIN + '/index.html');
}
function quit() { closing = true; if (win) win.close(); else app.quit(); }

// ---------------------------------------------------------------- app://classics/
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.json': 'application/json', '.wasm': 'application/wasm', '.png': 'image/png', '.jpg': 'image/jpeg', '.ogg': 'audio/ogg' };
const CSP = "default-src 'self' blob: data:; script-src 'self' 'unsafe-inline' 'wasm-unsafe-eval' blob:; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'self'; form-action 'none'";
/** the file behind an address: data/ and art/ are the player's, the rest is the app's */
function locate(p) {
  const under = (root, rel) => { const f = path.resolve(root, '.' + path.sep + rel); return f === root || f.startsWith(root + path.sep) ? f : null; };
  if (p.startsWith('data/')) return [under(path.join(HOME, 'data'), p.slice(5))];
  if (p.startsWith('art/')) return [under(path.join(HOME, 'art'), p.slice(4)), under(APP, p)];
  return [under(APP, p || 'index.html')];
}
async function serve(req) {
  const u = new URL(req.url);
  if (u.host !== 'classics' || req.method !== 'GET' && req.method !== 'HEAD') return new Response(null, { status: 404 });
  let rel;
  try { rel = decodeURIComponent(u.pathname).replace(/^\/+/, ''); } catch (e) { return new Response(null, { status: 400 }); }
  for (const f of locate(rel)) {
    let st;
    try { st = f && await fsp.stat(f); } catch (e) { continue; }
    if (!st || !st.isFile()) continue;
    const headers = { 'Content-Type': TYPES[path.extname(f).toLowerCase()] || 'application/octet-stream', 'Content-Length': String(st.size), 'Cache-Control': 'no-cache', 'Content-Security-Policy': CSP, 'X-Content-Type-Options': 'nosniff' };
    return new Response(req.method === 'HEAD' ? null : Readable.toWeb(fs.createReadStream(f)), { headers });
  }
  return new Response(null, { status: 404 });
}

// ---------------------------------------------------------------- what the page may ask for (app/host.js)
function on(name, fn) {
  ipcMain.handle('host:' + name, (e, ...a) => {
    if (!e.senderFrame || e.senderFrame.parent || !e.senderFrame.url.startsWith(ORIGIN + '/')) throw new Error('not allowed');
    return fn(...a);
  });
}
/** saves/<game>/<name>; names may have folders, never a way out of the game's own */
function saveFile(game, name) {
  if (!isGame(game) && game !== 'shell') throw new Error('unknown game');
  if (typeof name !== 'string' || name.length > 200 || !name.split('/').every((s) => /^[\w-][\w .-]*$/.test(s) && !/[. ]$/.test(s))) throw new Error('bad file name');
  return path.join(dir('saves', game), ...name.split('/'));
}
on('read', async (g, n) => { try { return await fsp.readFile(saveFile(g, n)); } catch (e) { if (e.code === 'ENOENT') return null; throw e; } });
let tmp = 0;
on('write', async (g, n, bytes) => {
  const f = saveFile(g, n), t = f + '.' + process.pid + '-' + ++tmp + '.tmp';
  if (!(bytes instanceof Uint8Array)) throw new Error('bytes expected');
  await fsp.mkdir(path.dirname(f), { recursive: true });
  const h = await fsp.open(t, 'w');
  try { await h.writeFile(bytes); await h.sync(); } finally { await h.close(); }
  await fsp.rename(t, f);
});
on('remove', async (g, n) => { await fsp.rm(saveFile(g, n), { force: true }); });
on('list', async (g) => {
  const root = path.dirname(saveFile(g, 'x')), out = [];
  const walk = async (d, pre) => {
    let l;
    try { l = await fsp.readdir(d, { withFileTypes: true }); } catch (e) { return; }
    for (const e of l) if (e.isDirectory()) await walk(path.join(d, e.name), pre + e.name + '/'); else if (!e.name.endsWith('.tmp')) out.push(pre + e.name);
  };
  await walk(root, '');
  return out;
});

const dataFile = (g) => path.join(dir('data', g), data.FILE[g]);
on('hasData', (g, extra) => isGame(g) && (extra === undefined || extra === null || /^[\w-]+\.bin$/.test(extra)) && fs.existsSync(extra ? path.join(dir('data', g), extra) : dataFile(g)));
on('pickData', async (g) => {
  if (!isGame(g)) return null;
  const r = await dialog.showOpenDialog(win, { title: data.NAME[g] + ': ' + data.FILE[g], properties: ['openFile'], filters: [{ name: 'Game file', extensions: g === 's3k' ? ['bin', 'md', 'gen'] : ['rsdk'] }, { name: 'All files', extensions: ['*'] }] });
  if (r.canceled || !r.filePaths[0]) return null;
  const id = await data.identify(r.filePaths[0]);
  if (!id) return { error: 'That is not a game file this app can use.' };
  if (id !== g) return { error: 'That is the file of ' + data.NAME[id] + ', not of ' + data.NAME[g] + '.' };
  try { await data.add(path.join(HOME, 'data'), id, r.filePaths[0]); } catch (e) { return { error: 'The file could not be copied: ' + e.message }; }
  return { added: [id] };
});
on('pickFolder', async () => {
  const r = await dialog.showOpenDialog(win, { title: 'A folder with your game files', properties: ['openDirectory'] });
  if (r.canceled || !r.filePaths[0]) return null;
  const found = await data.search(r.filePaths[0]);
  try { for (const id of Object.keys(found)) await data.add(path.join(HOME, 'data'), id, found[id]); } catch (e) { return { error: 'A file could not be copied: ' + e.message }; }
  return { added: Object.keys(found) };
});
on('openDataFolder', async () => { await fsp.mkdir(path.join(HOME, 'data'), { recursive: true }); await shell.openPath(path.join(HOME, 'data')); });

// ---------------------------------------------------------------- menu pictures: the art tool (art/), a Java program the packages carry with a small Java
const RES = app.isPackaged ? process.resourcesPath : path.join(__dirname, '..', 'art', 'build');
function java() {
  const exe = process.platform === 'win32' ? 'java.exe' : 'java';
  const own = [path.join(RES, 'jre', 'bin', exe), path.join(RES, process.platform === 'win32' ? 'jre-win' : 'jre-linux', 'bin', exe)].concat(process.env.JAVA_HOME ? [path.join(process.env.JAVA_HOME, 'bin', exe)] : [], (process.env.PATH || '').split(path.delimiter).filter(Boolean).map((d) => path.join(d, exe)));
  return own.find((f) => fs.existsSync(f)) || null;
}
const jar = () => [path.join(RES, 'art', 'art.jar'), path.join(RES, 'art.jar')].find((f) => fs.existsSync(f)) || null;
on('canMakeArt', () => !!(java() && jar()));
on('makeArt', async (ids) => {
  const bad = [];
  for (const id of (Array.isArray(ids) ? ids : []).filter(isGame)) {
    const out = dir('art', id), work = out + '.new';
    await fsp.rm(work, { recursive: true, force: true });
    await fsp.mkdir(work, { recursive: true });
    const air = work + '.air';
    if (id === 's3k') try { await fsp.writeFile(air, await fsp.readFile(path.join(APP, 'engine', 's3k', 'sonic3air.data'))); } catch (e) { bad.push(data.NAME[id]); continue; } // (a copy: Java cannot read into the app's archive)
    const code = await new Promise((res) => {
      const a = ['-Xmx1g', '-jar', jar(), id, dataFile(id), work];
      if (id === 's3k') a.push(air); // A.I.R.'s own menu pictures are in the web engine's data package
      const c = spawn(java(), a, { stdio: 'ignore', windowsHide: true });
      c.on('error', () => res(-1));
      c.on('exit', res);
    });
    if (code === 0) { await fsp.rm(out, { recursive: true, force: true }); await fsp.rename(work, out); }
    await fsp.rm(air, { force: true });
    if (code !== 0) { bad.push(data.NAME[id]); await fsp.rm(work, { recursive: true, force: true }); }
  }
  return bad.length ? 'none could be made for ' + bad.join(', ') : '';
});

on('setFullscreen', (v) => { if (win && win.isFullScreen() !== !!v) win.setFullScreen(!!v); });
on('quit', quit);
