// SPDX-License-Identifier: MIT
// Headless Chrome check of the web build: load the page, press Play, take screenshots, fail on console errors.
// usage: node tests/web-test.js <url> <outdir> [seconds=30] [keys]
//   keys: "t:Key,t:Key" presses keys at t seconds after Play (e.g. "20:Enter,24:Enter"); Key = puppeteer key name.
// Needs puppeteer (npm i puppeteer). tools/web-test.sh serves dist-web/ with local data and runs this.
'use strict';
const fs = require('fs');
const puppeteer = require('puppeteer');
const [url, out, secsArg, keysArg] = process.argv.slice(2);
const secs = +(secsArg || 30);
const keys = (keysArg || '').split(',').filter(Boolean).map((k) => { const [t, key] = k.split(':'); return { t: +t, key }; });
fs.mkdirSync(out, { recursive: true });
const errors = [], log = [];
setTimeout(() => { console.log('WATCHDOG: timed out'); process.exit(3); }, (secs + 120) * 1000);

(async () => {
  const browser = await puppeteer.launch({
    headless: 'new',
    args: ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--use-gl=angle', '--use-angle=swiftshader',
           '--enable-unsafe-swiftshader', '--window-size=1100,900'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1100, height: 900 });
  page.on('console', (m) => { log.push('[' + m.type() + '] ' + m.text()); if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  page.on('requestfailed', (r) => errors.push('[reqfail] ' + r.url() + ' ' + (r.failure() && r.failure().errorText)));
  await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForFunction('window.__s123Ready === true', { timeout: 90000 });
  await page.click('#play');
  const canvas = await page.$('#canvas');
  const t0 = Date.now();
  let n = 0;
  for (let t = 1; t <= secs; t++) {
    await new Promise((r) => setTimeout(r, t * 1000 - (Date.now() - t0)));
    for (const k of keys) if (k.t === t) { await page.keyboard.down(k.key); await new Promise((r) => setTimeout(r, 150)); await page.keyboard.up(k.key); }
    if (t % 3 === 0) await canvas.screenshot({ path: `${out}/web-${String(++n).padStart(2, '0')}.png` });
  }
  const saved = await page.evaluate('window.__s123Saved | 0');
  fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n');
  console.log(`shots: ${n}, saves synced to IndexedDB: ${saved}`);
  console.log('ERRORS: ' + (errors.length ? '\n' + errors.join('\n') : 'none'));
  await browser.close();
  process.exit(errors.length ? 1 : 0);
})().catch((e) => { console.log('HARNESS ERROR: ' + e.message); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(2); });
