// SPDX-License-Identifier: MIT
// #27: the full New game path through the original menus (no quick start): Play, then Enter through the title, the main
// menu, the save select and the player select, into the first stage. The stage must be on screen, not black.
// usage: node tests/web-newgame-test.js <url, e.g. http://.../?game=s1> <outdir>
//   (tools/web-test.sh: WEB_TEST=web-newgame-test.js tools/web-test.sh s1 <Data.rsdk> <out>)
//   Presses Enter every 4 s until the engine runs a regular stage (Module._s123_info: 15 game mode, 4 stage list, 11 stage
//   mode), then takes a canvas screenshot every second for 10 s and measures the share of non-black pixels.
//   Then pauses (Enter) and continues (Enter) and measures again.
//   Pass: no console errors, the stage's frames advance, and the last screenshots are not black (>= 30% lit pixels each).
'use strict';
const fs = require('fs');
const puppeteer = require('puppeteer');
const [url, out] = process.argv.slice(2);
fs.mkdirSync(out, { recursive: true });
setTimeout(() => { console.log('WATCHDOG: timed out'); process.exit(3); }, 300000);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const errors = [], log = [];
const ENGINE_MAINGAME = 1, STAGELIST_REGULAR = 1, STAGEMODE_NORMAL = [1, 5]; // RetroEngine.hpp, Scene.hpp (NORMAL, NORMAL_STEP)

async function press(page, key) { await page.keyboard.down(key); await sleep(150); await page.keyboard.up(key); }

async function lit(page, canvas, file) {
  const png = await canvas.screenshot({ path: file, encoding: 'binary' });
  return page.evaluate(async (b64) => {
    const img = new Image();
    img.src = 'data:image/png;base64,' + b64;
    await img.decode();
    const c = document.createElement('canvas');
    c.width = img.width; c.height = img.height;
    const g = c.getContext('2d'); g.drawImage(img, 0, 0);
    const d = g.getImageData(0, 0, c.width, c.height).data;
    let n = 0;
    for (let i = 0; i < d.length; i += 4) if (d[i] + d[i + 1] + d[i + 2] > 24) n++;
    return n / (d.length / 4);
  }, Buffer.from(png).toString('base64'));
}

(async () => {
  const browser = await puppeteer.launch({
    headless: 'new',
    args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--window-size=1100,900'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1100, height: 900 });
  page.on('console', (m) => { log.push('[' + m.type() + '] ' + m.text()); if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForFunction('window.__s123Ready === true', { timeout: 90000 });
  await page.click('#play');
  const canvas = await page.$('#canvas');
  const info = (n) => page.evaluate((n) => (window.Module && Module._s123_info ? Module._s123_info(n) : -1), n);
  const state = async () => ({ mode: await info(15), list: await info(4), pos: await info(5), stageMode: await info(11), frames: await info(1) });

  // through the menus: the first press skips the logos / title (#19), the rest select the default entries
  await sleep(6000);
  let s = await state(), presses = 0;
  while (!(s.mode === ENGINE_MAINGAME && s.list === STAGELIST_REGULAR) && presses < 12) {
    await press(page, 'Enter');
    presses++;
    await sleep(4000);
    s = await state();
    await canvas.screenshot({ path: `${out}/menu-${String(presses).padStart(2, '0')}.png` });
    console.log(`press ${presses}: ${JSON.stringify(s)}`);
  }
  if (!(s.mode === ENGINE_MAINGAME && s.list === STAGELIST_REGULAR)) errors.push('[menu] no regular stage after ' + presses + ' presses');
  else {
    // the title card is over after a few seconds; the picture must be there the whole time after it
    const f0 = await info(1);
    const shares = [];
    for (let i = 1; i <= 10; i++) {
      await sleep(1000);
      const share = await lit(page, canvas, `${out}/stage-${String(i).padStart(2, '0')}.png`);
      shares.push(+share.toFixed(3));
    }
    s = await state();
    console.log(`stage: ${JSON.stringify(s)}, lit share per second: ${shares.join(' ')}`);
    if (s.frames <= f0) errors.push('[stage] frames do not advance');
    if (!STAGEMODE_NORMAL.includes(s.stageMode)) errors.push('[stage] stage mode ' + s.stageMode + ', not running');
    const dark = shares.slice(-5).filter((v) => v < 0.3).length;
    if (dark) errors.push(`[stage] black picture: ${dark} of the last 5 screenshots under 30% lit pixels (${shares.join(' ')})`);

    // pause (Enter) and continue (Enter): the picture must still be there afterwards
    await press(page, 'Enter');
    await sleep(3000);
    const paused = await lit(page, canvas, `${out}/paused.png`);
    await press(page, 'Enter');
    await sleep(4000);
    const resumed = await lit(page, canvas, `${out}/resumed.png`);
    s = await state();
    console.log(`pause: lit ${paused.toFixed(3)}, after continue: lit ${resumed.toFixed(3)}, ${JSON.stringify(s)}`);
    if (resumed < 0.3) errors.push(`[stage] black picture after pause and continue (${resumed.toFixed(3)})`);
  }
  fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n');
  console.log('ERRORS: ' + (errors.length ? '\n' + errors.join('\n') : 'none'));
  await browser.close();
  process.exit(errors.length ? 1 : 0);
})().catch((e) => { console.log('HARNESS ERROR: ' + e.message); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(2); });
