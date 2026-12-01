// SPDX-License-Identifier: MIT
// #20: the game must fill the canvas (keeping its aspect, letterboxed) at any devicePixelRatio and after a resize.
// usage: [MENU=1] node tests/web-scale-test.js <url> <outdir>   (MENU=1: measure on the main menu)
//   For each deviceScaleFactor (1, 1.25, 1.5, 1.67, 2): load the page, Play, wait, screenshot the canvas and measure the
//   bounding box of the non-black pixels; then resize the window during play and measure again.
//   Pass: the box covers the canvas in one direction (>= 97%) and is centred (letterbox / pillarbox only).
'use strict';
const fs = require('fs');
const puppeteer = require('puppeteer');
const [url, out] = process.argv.slice(2);
fs.mkdirSync(out, { recursive: true });
setTimeout(() => { console.log('WATCHDOG: timed out'); process.exit(3); }, 600000);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function measure(page, name) {
  const canvas = await page.$('#canvas');
  const png = await canvas.screenshot({ path: `${out}/${name}.png` });
  const info = await page.evaluate(async (b64) => {
    const img = new Image();
    img.src = 'data:image/png;base64,' + b64;
    await img.decode();
    const c = document.createElement('canvas');
    c.width = img.width; c.height = img.height;
    const g = c.getContext('2d'); g.drawImage(img, 0, 0);
    const d = g.getImageData(0, 0, c.width, c.height).data;
    let x0 = c.width, y0 = c.height, x1 = -1, y1 = -1;
    const m = 4; // skip a thin edge: the element screenshot can catch the page's border colour there
    for (let y = m; y < c.height - m; y++)
      for (let x = m; x < c.width - m; x++) {
        const i = (y * c.width + x) * 4;
        if (d[i] + d[i + 1] + d[i + 2] > 30) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
      }
    const cv = document.getElementById('canvas'), r = cv.getBoundingClientRect();
    return { shot: [c.width, c.height], bbox: [x0, y0, x1 + 1, y1 + 1], backing: [cv.width, cv.height],
             css: [Math.round(r.width), Math.round(r.height)], dpr: devicePixelRatio };
  }, Buffer.from(png).toString('base64'));
  const [W, H] = info.shot, [x0, y0, x1, y1] = info.bbox;
  const fx = (x1 - x0) / (W - 8), fy = (y1 - y0) / (H - 8);
  const centred = Math.abs(x0 - (W - x1)) <= W * 0.02 + 4 && Math.abs(y0 - (H - y1)) <= H * 0.02 + 4;
  const ok = (fx >= 0.97 || fy >= 0.97) && centred;
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}: dpr ${info.dpr} canvas css ${info.css} backing ${info.backing} content ${(fx * 100).toFixed(0)}% x ${(fy * 100).toFixed(0)}% bbox ${info.bbox}`);
  return ok;
}

(async () => {
  let fails = 0;
  for (const dsf of [1, 1.25, 1.5, 1.67, 2]) {
    const browser = await puppeteer.launch({
      headless: 'new',
      args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'],
    });
    const page = await browser.newPage();
    await page.setViewport({ width: 1280, height: 900, deviceScaleFactor: dsf });
    page.on('pageerror', (e) => console.log('pageerror: ' + e.message));
    await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
    await page.waitForFunction('window.__s123Ready === true', { timeout: 90000 });
    await page.click('#play');
    await sleep(2500);
    if (process.env.MENU) { // skip the intro to the native main menu (3D menus, as in the bug report)
      await page.keyboard.down('Enter'); await sleep(150); await page.keyboard.up('Enter');
    }
    await sleep(+(process.env.WAIT_MS || 6500)); // WAIT_MS: when to measure (e.g. 0 = on the Sega logo)
    if (!(await measure(page, `dpr${dsf}`))) fails++;
    if (dsf === 1.67) {
      await page.setViewport({ width: 900, height: 900, deviceScaleFactor: dsf }); // narrower window during play
      await sleep(2500);
      if (!(await measure(page, `dpr${dsf}-resized-narrow`))) fails++;
      await page.setViewport({ width: 1700, height: 700, deviceScaleFactor: dsf }); // wider and lower
      await sleep(2500);
      if (!(await measure(page, `dpr${dsf}-resized-wide`))) fails++;
    }
    await browser.close();
  }
  console.log(fails ? `FAILED: ${fails}` : 'ALL PASS');
  process.exit(fails ? 1 : 0);
})().catch((e) => { console.log('HARNESS ERROR: ' + e.message); process.exit(2); });
