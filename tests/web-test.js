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
    // default autoplay policy (as desktop Chrome): audio may only start from the Play click
    args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader',
           '--enable-unsafe-swiftshader', '--window-size=1100,900'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1100, height: 900 });
  // audio probe: record every AudioContext and tap whatever feeds ctx.destination with an analyser
  await page.evaluateOnNewDocument(() => {
    const A = window.__audio = { ctx: [], peak: 0, loudPolls: 0, polls: 0 };
    const Orig = window.AudioContext || window.webkitAudioContext;
    if (Orig) {
      const Wrapped = function (...a) { const c = new Orig(...a); A.ctx.push(c); return c; };
      Wrapped.prototype = Orig.prototype;
      window.AudioContext = window.webkitAudioContext = Wrapped;
    }
    const connect = AudioNode.prototype.connect;
    AudioNode.prototype.connect = function (dst, ...rest) {
      if (dst instanceof AudioDestinationNode && !this.__probe) {
        this.__probe = true;
        const an = this.context.createAnalyser(), buf = new Float32Array(2048);
        an.fftSize = 2048;
        connect.call(this, an);
        setInterval(() => {
          an.getFloatTimeDomainData(buf);
          let p = 0; for (const v of buf) p = Math.max(p, Math.abs(v));
          A.polls++; if (p > 0.002) A.loudPolls++; A.peak = Math.max(A.peak, p);
        }, 100);
      }
      return connect.call(this, dst, ...rest);
    };
  });
  page.on('console', (m) => { log.push('[' + m.type() + '] ' + m.text()); if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  page.on('requestfailed', (r) => errors.push('[reqfail] ' + r.url() + ' ' + (r.failure() && r.failure().errorText)));
  await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForFunction('window.__s123Ready === true', { timeout: 90000 });
  await page.screenshot({ path: `${out}/page.png` });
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
  const audio = await page.evaluate(() => ({
    contexts: __audio.ctx.map((c) => c.state + '@' + c.sampleRate),
    peak: +__audio.peak.toFixed(4), loudPolls: __audio.loudPolls, polls: __audio.polls,
  }));
  console.log('audio: ' + JSON.stringify(audio));
  if (process.env.REQUIRE_AUDIO && !(audio.contexts.some((c) => c.startsWith('running')) && audio.loudPolls > 0))
    errors.push('[audio] no running AudioContext with non-silent output');
  fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n');
  console.log(`shots: ${n}, saves synced to IndexedDB: ${saved}`);
  console.log('ERRORS: ' + (errors.length ? '\n' + errors.join('\n') : 'none'));
  await browser.close();
  process.exit(errors.length ? 1 : 0);
})().catch((e) => { console.log('HARNESS ERROR: ' + e.message); fs.writeFileSync(`${out}/console.txt`, log.join('\n') + '\n'); process.exit(2); });
