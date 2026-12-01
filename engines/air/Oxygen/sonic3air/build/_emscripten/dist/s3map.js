// SPDX-License-Identifier: MIT
// sonic123: level map (#10) for the Sonic 3 A.I.R. web build. The engine side is sonic3air/sonic123/Map.cpp
// (sonic123_map* C functions): opening pauses the game and takes a snapshot of the act; this file shows it:
//  - the act's foreground in 256 px chunks, with mip levels when zoomed out, kept in an LRU cache that never drops
//    a chunk drawn in the current frame (no flicker), a few chunk renders per frame; the cache survives closing and
//    reopening while the act's layout stays the same (engine "key")
//  - a still, dimmed backdrop (the background layout around the background camera)
//  - rings that are still there, objects (item boxes with their item, starposts, giant rings, springs, enemies,
//    bosses, hazards, gimmicks) in toggleable groups; loaded objects look as the game draws them right now
//  - the player as the game draws him, with a pulsing ring
// Pan: drag / arrows / gamepad stick, zoom: wheel / pinch / + - / gamepad shoulders, fling, double click zooms in.
// Usage: const v = new S3MapView({ M: Module, onClose }); await v.open(); ... v.close()
(function () {
  'use strict';
  const CHUNK = 256, MAX_BITMAPS = 160, BUDGET = 6;
  const GROUPS = [
    ['rings', 'Rings', true, '#ffd84a'], ['monitors', 'Item boxes', true, '#7cc4ff'], ['giantrings', 'Giant rings', true, '#ffe070'],
    ['checkpoints', 'Starposts', true, '#6ea8ff'], ['springs', 'Springs', true, '#ff6b6b'], ['enemies', 'Enemies', true, '#ff8a3d'],
    ['bosses', 'Bosses / capsules', true, '#e05cff'], ['hazards', 'Hazards', true, '#c8c8d8'], ['gimmicks', 'Gimmicks', true, '#8ae09a'],
    ['logic', 'Logic (invisible)', false, '#888898'],
  ];
  const GROUP_COLOR = Object.fromEntries(GROUPS.map((g) => [g[0], g[3]]));
  const STORE = 's3map.show';
  // Chunk bitmaps, kept between openings while the act's layout does not change
  const shared = { key: null, cache: new Map(), lastUsed: new Map(), bitmapCount: 0 };

  const css = `
  .s3m { position: fixed; inset: 0; z-index: 9500; background: #0b0b10; color: #e8e8f0; font: 14px/1.35 system-ui, -apple-system, Segoe UI, Roboto, sans-serif;
         overflow: hidden; overscroll-behavior: none; -webkit-user-select: none; user-select: none; touch-action: none; }
  .s3m canvas.view { position: absolute; inset: 0; display: block; cursor: grab; touch-action: none; }
  .s3m .bar { position: absolute; left: 0; right: 0; top: 0; display: flex; align-items: center; gap: 6px; padding: calc(6px + env(safe-area-inset-top)) 56px 6px 8px;
              background: rgba(21,21,29,.92); border-bottom: 1px solid #2a2a38; }
  .s3m .bar .title { font-weight: 700; padding: 0 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .s3m .bar .grow { flex: 1; }
  .s3m .bar .close { position: absolute; right: 8px; top: calc(6px + env(safe-area-inset-top)); }
  .s3m button { background: #22222e; color: #e8e8f0; border: 1px solid #2a2a38; border-radius: 8px; padding: 6px 10px; font: inherit; min-height: 34px; cursor: pointer; }
  .s3m button.icon { width: 40px; font-size: 18px; padding: 0; }
  .s3m .menu { position: absolute; left: 8px; z-index: 2; display: none; flex-direction: column; gap: 6px; padding: 8px; background: rgba(21,21,29,.97);
               border: 1px solid #2a2a38; border-radius: 10px; max-height: 70vh; overflow: auto; }
  .s3m .menu.open { display: flex; }
  .s3m .menu button { text-align: left; min-width: 200px; }
  .s3m .menu button .dot { display: inline-block; width: 10px; height: 10px; border-radius: 5px; margin-right: 8px; vertical-align: middle; }
  .s3m .menu button.on { background: #8c96e6; color: #0c0c14; border-color: #8c96e6; font-weight: 600; }
  .s3m .status { position: absolute; left: 8px; bottom: calc(8px + env(safe-area-inset-bottom)); background: rgba(21,21,29,.9); border: 1px solid #2a2a38;
                 border-radius: 8px; padding: 6px 9px; color: #b0b0c8; font-size: 12px; max-width: calc(100% - 16px); }
  .s3m .status b { color: #e8e8f0; }
  `;
  function injectCss() {
    if (document.getElementById('s3m-css')) return;
    const s = document.createElement('style');
    s.id = 's3m-css';
    s.textContent = css;
    document.head.appendChild(s);
  }
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };
  const heap = (M) => M.HEAPU8 || window.HEAPU8;
  const utf8 = (M, p) => (M.UTF8ToString || window.UTF8ToString)(p);

  class S3MapView {
    constructor(opts) {
      injectCss();
      this.M = opts.M;
      this.onClose = opts.onClose || (() => {});
      this.root = el('div', 's3m');
      this.root.tabIndex = -1;
      this.canvas = el('canvas', 'view');
      this.g = this.canvas.getContext('2d');
      this.root.appendChild(this.canvas);
      this.show = {};
      for (const [k, , on] of GROUPS) this.show[k] = on;
      this.show.backdrop = true;
      this.show.labels = false;
      try { Object.assign(this.show, JSON.parse(localStorage.getItem(STORE) || '{}')); } catch (e) { /* defaults */ }
      this.cam = { x: 0, y: 0, z: 1 };
      this.frameNo = 0; this.usedThisFrame = 0;
      this.stamps = new Map(); // id -> {ox, oy, w, h, bmp}
      this.info = null; this.objects = []; this.rings = []; this.backdrop = null;
      this.fling = { vx: 0, vy: 0, t: 0 };
      this.perf = {};
      this.buildUi();
      document.body.appendChild(this.root);
      this.buf = this.M._malloc(CHUNK * CHUNK * 4);
      this.bindInput();
      // the gamepad is read on a timer too (the draw loop only runs while something moves)
      this.padTimer = setInterval(() => { if (!this.closed && !this.drawQueued) { this.pollPad(); if (this.padActive) this.scheduleDraw(); } }, 50);
      this.resize();
      this.onResize = () => this.resize();
      addEventListener('resize', this.onResize);
      this.drawQueued = false;
      // buttons already held when the map opens (e.g. the Select that opened it) are not presses
      this.padPrev = [];
      for (const p of (navigator.getGamepads ? navigator.getGamepads() : [])) if (p) this.padPrev[p.index] = p.buttons.map((x) => x.pressed);
    }

    buildUi() {
      const bar = el('div', 'bar');
      const burger = el('button', 'icon', '☰');
      burger.title = 'Object groups, backdrop, labels';
      burger.onclick = () => this.toggleMenu();
      bar.appendChild(burger);
      this.titleEl = el('div', 'title', 'Map');
      bar.appendChild(this.titleEl);
      bar.appendChild(el('div', 'grow'));
      const close = el('button', 'icon close', '✕');
      close.title = 'Back to the game (M / Esc)';
      close.onclick = () => this.close();
      bar.appendChild(close);
      this.bar = bar;
      this.root.appendChild(bar);
      const menu = el('div', 'menu');
      for (const [k, label, , color] of GROUPS) menu.appendChild(this.chip(label, k, color));
      menu.appendChild(this.chip('Backdrop', 'backdrop'));
      menu.appendChild(this.chip('Names', 'labels'));
      const me = el('button', '', 'Find me');
      me.onclick = () => { this.toggleMenu(false); this.centerOnPlayer(); };
      menu.appendChild(me);
      this.menu = menu;
      this.root.appendChild(menu);
      this.statusEl = el('div', 'status', 'Opening map…');
      this.root.appendChild(this.statusEl);
    }

    chip(label, key, color) {
      const b = el('button', this.show[key] ? 'on' : '');
      if (color) { const d = el('span', 'dot'); d.style.background = color; b.appendChild(d); }
      b.appendChild(document.createTextNode(label));
      b.dataset.key = key;
      b.onclick = () => {
        this.show[key] = !this.show[key];
        b.classList.toggle('on', this.show[key]);
        try { localStorage.setItem(STORE, JSON.stringify(this.show)); } catch (e) { /* not stored */ }
        this.scheduleDraw();
      };
      return b;
    }

    toggleMenu(force) {
      const open = force === undefined ? !this.menu.classList.contains('open') : force;
      this.menu.classList.toggle('open', open);
      this.menu.style.top = (this.bar.offsetHeight + 6) + 'px';
    }

    status(html) { this.statusEl.innerHTML = html; }

    // ---- open: ask the engine to pause and take its snapshot (done between two game frames) -------------------------
    async open() {
      const M = this.M, t0 = performance.now();
      M._sonic123_mapOpen();
      let st = 1;
      for (let i = 0; i < 300 && st === 1 && !this.closed; i++) { await sleep(16); st = M._sonic123_mapState(); }
      if (st !== 2) {
        this.status(st === 3 ? 'The map is only available in a level.' : 'Could not open the map.');
        return null;
      }
      this.perf.open = performance.now() - t0;
      const inf = JSON.parse(utf8(M, M._sonic123_mapInfo()));
      this.perf.info = performance.now() - t0;
      this.info = inf;
      this.titleEl.textContent = `${inf.name} Zone${inf.zoneApparent < 13 || inf.zoneApparent === 0x16 ? ' ' + (inf.actApparent + 1) : ''}`;
      if (shared.key !== inf.key) this.clearChunks(); // another act, or the layout changed
      shared.key = inf.key;
      this.player = inf.player;
      this.objects = inf.objects.map(([x, y, n, g, state, stamp, type, sub, flip]) => ({
        x, y, name: inf.names[n], group: inf.groups[g], state, stamp, type, sub, flip,
      }));
      this.rings = inf.rings;
      await this.loadStamps();
      this.renderBackdrop();
      this.cam.z = 2;
      this.centerOnPlayer();
      this.summary();
      this.perf.ready = performance.now() - t0;
      this.scheduleDraw();
      return inf;
    }

    async loadStamps() {
      const M = this.M, list = this.info.stamps;
      const sbuf = M._malloc(512 * 512 * 4);
      const jobs = [];
      for (const [id, ox, oy, w, h] of list) {
        M._sonic123_mapStamp(id, sbuf);
        const px = new Uint8ClampedArray(heap(M).buffer, sbuf, w * h * 4).slice();
        const st = { ox, oy, w, h, bmp: null };
        this.stamps.set(id, st);
        jobs.push(createImageBitmap(new ImageData(px, w, h)).then((b) => { st.bmp = b; }));
      }
      M._free(sbuf);
      await Promise.all(jobs);
    }

    summary() {
      const live = this.objects.filter((o) => o.state !== 2);
      const c = {};
      for (const o of live) c[o.group] = (c[o.group] || 0) + 1;
      const inf = this.info;
      this.status(`<b>${this.titleEl.textContent}</b> · rings ${inf.ringsTotal - inf.ringsTaken} of ${inf.ringsTotal} left · ` +
        `${c.monitors || 0} item boxes · ${c.giantrings || 0} giant rings · ${c.enemies || 0} enemies · ${c.checkpoints || 0} starposts`);
    }

    // ---- backdrop: the background layout around the background camera, one still view ---------------------------------
    renderBackdrop() {
      const M = this.M, inf = this.info;
      const [bw, bh, bx, by] = inf.bg;
      if (!bw || !bh) return;
      const W = Math.min(CHUNK, inf.screen[0] + 16), H = Math.min(CHUNK, inf.screen[1] + 16);
      M._sonic123_mapRender(1, bx & ~15, by & ~15, W, H, 0, this.buf);
      const px = new Uint8ClampedArray(heap(M).buffer, this.buf, W * H * 4).slice();
      const r = (inf.backdrop >> 16) & 255, gg = (inf.backdrop >> 8) & 255, b = inf.backdrop & 255;
      for (let i = 0; i < px.length; i += 4) if (!px[i + 3]) { px[i] = r; px[i + 1] = gg; px[i + 2] = b; px[i + 3] = 255; }
      this.backW = W; this.backH = H;
      createImageBitmap(new ImageData(px, W, H)).then((bmp) => { if (this.closed) bmp.close(); else { this.backdrop = bmp; this.scheduleDraw(); } });
    }

    // ---- chunk cache --------------------------------------------------------------------------------------------------
    clearChunks() {
      for (const v of shared.cache.values()) if (v && v !== 'pending') v.close();
      shared.cache.clear(); shared.lastUsed.clear(); shared.bitmapCount = 0;
    }

    evict() {
      const cap = Math.max(MAX_BITMAPS, this.usedThisFrame * 2);
      if (shared.bitmapCount <= cap) return;
      for (const [k, v] of shared.cache) {
        if (shared.bitmapCount <= cap * 0.8) break;
        if (shared.lastUsed.get(k) === this.frameNo) continue; // never a chunk drawn in this frame (the zoomed-out flicker)
        if (v && v !== 'pending') { v.close(); shared.bitmapCount--; }
        shared.cache.delete(k);
        shared.lastUsed.delete(k);
      }
    }

    chunk(cx, cy, L, key) {
      const M = this.M;
      shared.cache.set(key, 'pending');
      const t0 = performance.now();
      M._sonic123_mapRender(0, (cx * CHUNK) << L, (cy * CHUNK) << L, CHUNK, CHUNK, L, this.buf);
      const dt = performance.now() - t0;
      const pf = this.perf.chunks || (this.perf.chunks = {});
      const e = pf[L] || (pf[L] = { n: 0, ms: 0 });
      e.n++; e.ms += dt;
      const px = new Uint8ClampedArray(heap(M).buffer, this.buf, CHUNK * CHUNK * 4);
      let any = false;
      for (let i = 3; i < px.length; i += 4) if (px[i]) { any = true; break; }
      if (!any) { shared.cache.set(key, null); return null; }
      const copy = px.slice(), forKey = shared.key;
      createImageBitmap(new ImageData(copy, CHUNK, CHUNK)).then((bmp) => {
        if (shared.key === forKey && shared.cache.get(key) === 'pending') { shared.cache.set(key, bmp); shared.bitmapCount++; this.scheduleDraw(); } else bmp.close();
      });
      return 'pending';
    }

    // ---- drawing ------------------------------------------------------------------------------------------------------
    scheduleDraw() {
      if (this.drawQueued || this.closed) return;
      this.drawQueued = true;
      requestAnimationFrame(() => { this.drawQueued = false; this.draw(); });
    }

    resize() {
      const dpr = devicePixelRatio || 1;
      this.canvas.width = Math.round(innerWidth * dpr);
      this.canvas.height = Math.round(innerHeight * dpr);
      this.canvas.style.width = innerWidth + 'px';
      this.canvas.style.height = innerHeight + 'px';
      this.scheduleDraw();
    }

    draw() {
      if (this.closed) return;
      const g = this.g, cv = this.canvas, dpr = devicePixelRatio || 1;
      this.pollPad();
      this.stepFling();
      g.setTransform(1, 0, 0, 1, 0, 0);
      g.fillStyle = '#0b0b10';
      g.fillRect(0, 0, cv.width, cv.height);
      if (!this.info) { this.scheduleDraw(); return; }
      const s = this.cam.z * dpr;
      if (this.show.backdrop && this.backdrop) {
        const k = Math.max(cv.width / this.backW, cv.height / this.backH);
        g.imageSmoothingEnabled = true;
        g.drawImage(this.backdrop, (cv.width - this.backW * k) / 2, (cv.height - this.backH * k) / 2, this.backW * k, this.backH * k);
        g.fillStyle = 'rgba(11,11,16,0.55)';
        g.fillRect(0, 0, cv.width, cv.height);
      }
      const L = Math.max(0, Math.min(6, Math.floor(Math.log2(1 / s) + 1e-6)));
      g.imageSmoothingEnabled = s * (1 << L) < 1;
      g.imageSmoothingQuality = 'high';
      this.budget = BUDGET;
      this.missing = 0; // chunks not drawn at the wanted level in this frame (tests wait for 0)
      this.frameNo++;
      this.usedThisFrame = 0;
      this.drawLayer(s, L);
      this.evict();
      this.drawObjects(s);
      this.drawPlayer(s);
      if (this.fling.vx || this.fling.vy || this.pulse || this.padActive) this.scheduleDraw();
    }

    drawLayer(s, L) {
      const g = this.g, cv = this.canvas, inf = this.info;
      const size = CHUNK << L;
      const offX = -this.cam.x * s, offY = -this.cam.y * s;
      const mx = Math.ceil(inf.w / size) - 1, my = Math.ceil(inf.h / size) - 1;
      const x0 = Math.max(0, Math.floor(-offX / s / size)), x1 = Math.min(mx, Math.floor((cv.width - offX) / s / size));
      const y0 = Math.max(0, Math.floor(-offY / s / size)), y1 = Math.min(my, Math.floor((cv.height - offY) / s / size));
      // centre-out order so the middle of the screen fills in first
      const cxm = (x0 + x1) / 2, cym = (y0 + y1) / 2, list = [];
      for (let cy = y0; cy <= y1; cy++) for (let cx = x0; cx <= x1; cx++) list.push([cx, cy, (cx - cxm) ** 2 + (cy - cym) ** 2]);
      list.sort((a, b) => a[2] - b[2]);
      for (const [cx, cy] of list) {
        const key = `${L}:${cx}:${cy}`;
        let c = shared.cache.get(key);
        shared.lastUsed.set(key, this.frameNo);
        this.usedThisFrame++;
        if (c === undefined) {
          // a coarser level that is already there fills the hole while this one renders
          if (this.budget-- <= 0) { this.missing++; this.drawFallback(cx, cy, L, s, offX, offY); this.scheduleDraw(); continue; }
          c = this.chunk(cx, cy, L, key);
        } else if (c && c !== 'pending') { shared.cache.delete(key); shared.cache.set(key, c); }
        if (c && c !== 'pending') {
          const dx0 = Math.round(offX + cx * size * s), dy0 = Math.round(offY + cy * size * s);
          const dx1 = Math.round(offX + (cx + 1) * size * s), dy1 = Math.round(offY + (cy + 1) * size * s);
          g.drawImage(c, dx0, dy0, dx1 - dx0, dy1 - dy0);
        } else if (c === 'pending') { this.missing++; this.drawFallback(cx, cy, L, s, offX, offY); }
      }
    }

    drawFallback(cx, cy, L, s, offX, offY) {
      for (let up = 1; up <= 3 && L + up <= 6; up++) {
        const P = L + up, f = 1 << up, pcx = Math.floor(cx / f), pcy = Math.floor(cy / f);
        const c = shared.cache.get(`${P}:${pcx}:${pcy}`);
        if (!c || c === 'pending') continue;
        shared.lastUsed.set(`${P}:${pcx}:${pcy}`, this.frameNo);
        const sub = CHUNK / f, sx = (cx - pcx * f) * sub, sy = (cy - pcy * f) * sub, size = CHUNK << L;
        const dx0 = Math.round(offX + cx * size * s), dy0 = Math.round(offY + cy * size * s);
        const dx1 = Math.round(offX + (cx + 1) * size * s), dy1 = Math.round(offY + (cy + 1) * size * s);
        this.g.drawImage(c, sx, sy, sub, sub, dx0, dy0, dx1 - dx0, dy1 - dy0);
        return;
      }
    }

    drawObjects(s) {
      const g = this.g, z = this.cam.z;
      g.setTransform(s, 0, 0, s, -this.cam.x * s, -this.cam.y * s);
      const vx0 = this.cam.x - 160, vy0 = this.cam.y - 160, vx1 = this.cam.x + innerWidth / z + 160, vy1 = this.cam.y + innerHeight / z + 160;
      const labels = [];
      const ring = this.stamps.get(this.info.ringStamp);
      g.imageSmoothingEnabled = s < 1;
      if (this.show.rings) {
        for (const [x, y] of this.rings) {
          if (x < vx0 || x > vx1 || y < vy0 || y > vy1) continue;
          if (ring && ring.bmp && z >= 0.12) g.drawImage(ring.bmp, x + ring.ox, y + ring.oy);
          else { g.fillStyle = GROUP_COLOR.rings; g.fillRect(x - 3 / z, y - 3 / z, 6 / z, 6 / z); }
        }
      }
      for (const o of this.objects) {
        if (o.state === 2 || !this.show[o.group]) continue;
        if (o.x < vx0 || o.x > vx1 || o.y < vy0 || o.y > vy1) continue;
        const col = GROUP_COLOR[o.group] || '#fff';
        if (o.group === 'giantrings') {
          // the way into the special stages: a big ring that stays findable at any zoom
          const k = Math.max(3, 0.7 / z);
          if (ring && ring.bmp) { g.imageSmoothingEnabled = false; g.drawImage(ring.bmp, o.x - (ring.w * k) / 2, o.y - (ring.h * k) / 2, ring.w * k, ring.h * k); g.imageSmoothingEnabled = s < 1; }
          g.lineWidth = 3 / z; g.strokeStyle = col;
          g.beginPath(); g.arc(o.x, o.y, Math.max(30, 14 / z), 0, Math.PI * 2); g.stroke();
          if (z >= 0.15) labels.push([o, 'Giant ring', col]);
          continue;
        }
        const st = o.stamp >= 0 ? this.stamps.get(o.stamp) : null;
        if (st && st.bmp && z >= 0.12) {
          g.drawImage(st.bmp, o.x + st.ox, o.y + st.oy);
        } else {
          g.fillStyle = col;
          g.beginPath(); g.arc(o.x, o.y, (o.group === 'gimmicks' || o.group === 'logic' ? 3 : 4.5) / z, 0, Math.PI * 2); g.fill();
        }
        if (o.group === 'checkpoints') {
          g.lineWidth = 2.5 / z; g.strokeStyle = col;
          g.beginPath(); g.arc(o.x, o.y - 8, Math.max(22, 8 / z), 0, Math.PI * 2); g.stroke();
          if (z >= 0.3) labels.push([o, 'Starpost', col]);
        } else if (o.group === 'bosses' && z >= 0.15) labels.push([o, o.name, col]);
        else if (this.show.labels && z >= 0.75) labels.push([o, o.name, '#fff']);
      }
      g.font = `${13 / z}px system-ui, sans-serif`;
      g.textBaseline = 'bottom';
      for (const [o, text, col] of labels) {
        g.fillStyle = col; g.strokeStyle = 'rgba(0,0,0,.85)'; g.lineWidth = 3 / z;
        const tx = o.x + 16 / z, ty = o.y - 18 / z;
        g.strokeText(text, tx, ty); g.fillText(text, tx, ty);
      }
    }

    drawPlayer(s) {
      this.pulse = false;
      const p = this.player;
      if (!p || !p.ok) return;
      const g = this.g, z = this.cam.z;
      g.setTransform(s, 0, 0, s, -this.cam.x * s, -this.cam.y * s);
      const ph = (performance.now() % 1200) / 1200;
      const r = Math.max(22, 18 / z) * (1 + ph * 0.6);
      g.lineWidth = 3 / z;
      g.strokeStyle = `rgba(255,220,80,${1 - ph})`;
      g.beginPath(); g.arc(p.x, p.y, r, 0, Math.PI * 2); g.stroke();
      this.pulse = true;
      const st = this.stamps.get(p.stamp);
      if (st && st.bmp) {
        const k = Math.max(1, 0.5 / z);
        g.imageSmoothingEnabled = false;
        g.drawImage(st.bmp, p.x + st.ox * k, p.y + st.oy * k, st.w * k, st.h * k);
      } else {
        const a = 12 / z, dir = p.dir ? -1 : 1;
        g.fillStyle = '#ff5050';
        g.beginPath(); g.moveTo(p.x + dir * a, p.y); g.lineTo(p.x - dir * a * 0.7, p.y - a * 0.8); g.lineTo(p.x - dir * a * 0.3, p.y);
        g.lineTo(p.x - dir * a * 0.7, p.y + a * 0.8); g.closePath(); g.fill();
      }
    }

    // ---- camera -------------------------------------------------------------------------------------------------------
    centerOnPlayer() {
      if (!this.player) return;
      this.fling.vx = this.fling.vy = 0;
      this.cam.x = this.player.x - innerWidth / 2 / this.cam.z;
      this.cam.y = this.player.y - innerHeight / 2 / this.cam.z;
      this.scheduleDraw();
    }

    zoomAt(sx, sy, f) {
      const wx = this.cam.x + sx / this.cam.z, wy = this.cam.y + sy / this.cam.z;
      this.cam.z = Math.min(8, Math.max(0.015, this.cam.z * f));
      this.cam.x = wx - sx / this.cam.z;
      this.cam.y = wy - sy / this.cam.z;
      this.scheduleDraw();
    }

    stepFling() {
      const f = this.fling;
      if (!f.vx && !f.vy) return;
      const now = performance.now(), dt = Math.min(0.05, (now - f.t) / 1000);
      f.t = now;
      this.cam.x += f.vx * dt; this.cam.y += f.vy * dt;
      const decay = Math.exp(-3.2 * dt);
      f.vx *= decay; f.vy *= decay;
      if (Math.abs(f.vx) * this.cam.z < 20 && Math.abs(f.vy) * this.cam.z < 20) f.vx = f.vy = 0;
    }

    // gamepad: stick / d-pad pan, shoulders zoom, Y find me, B / Back closes
    pollPad() {
      this.padActive = false;
      const pads = navigator.getGamepads ? navigator.getGamepads() : [];
      for (const p of pads) {
        if (!p) continue;
        const b = (i) => !!(p.buttons[i] && p.buttons[i].pressed);
        const prev = this.padPrev[p.index] || [];
        const edge = (i) => b(i) && !prev[i];
        let dx = (p.axes[0] || 0), dy = (p.axes[1] || 0);
        if (Math.abs(dx) < 0.2) dx = 0;
        if (Math.abs(dy) < 0.2) dy = 0;
        if (b(14)) dx = -1; if (b(15)) dx = 1; if (b(12)) dy = -1; if (b(13)) dy = 1;
        if (dx || dy) { this.cam.x += dx * 14 / this.cam.z; this.cam.y += dy * 14 / this.cam.z; this.padActive = true; }
        if (b(4) || b(6)) { this.zoomAt(innerWidth / 2, innerHeight / 2, 0.96); this.padActive = true; }
        if (b(5) || b(7)) { this.zoomAt(innerWidth / 2, innerHeight / 2, 1.04); this.padActive = true; }
        if (edge(3)) this.centerOnPlayer();
        if (edge(1) || edge(8)) { this.padPrev[p.index] = p.buttons.map((x) => x.pressed); setTimeout(() => this.close(), 0); return; }
        this.padPrev[p.index] = p.buttons.map((x) => x.pressed);
        if (p.buttons.some((x) => x.pressed)) this.padActive = true;
      }
    }

    bindInput() {
      const cv = this.canvas, ptrs = new Map();
      let track = [];
      cv.addEventListener('pointerdown', (e) => {
        cv.setPointerCapture(e.pointerId);
        ptrs.set(e.pointerId, { x: e.clientX, y: e.clientY });
        this.fling.vx = this.fling.vy = 0;
        track = [[performance.now(), e.clientX, e.clientY]];
        this.toggleMenu(false);
      });
      cv.addEventListener('pointermove', (e) => {
        const p = ptrs.get(e.pointerId);
        if (!p) return;
        if (ptrs.size === 1) {
          this.cam.x -= (e.clientX - p.x) / this.cam.z;
          this.cam.y -= (e.clientY - p.y) / this.cam.z;
          track.push([performance.now(), e.clientX, e.clientY]);
          if (track.length > 6) track.shift();
        } else if (ptrs.size === 2) {
          const [a, b] = [...ptrs.values()];
          const d0 = Math.hypot(a.x - b.x, a.y - b.y);
          p.x = e.clientX; p.y = e.clientY;
          const [a2, b2] = [...ptrs.values()];
          const d1 = Math.hypot(a2.x - b2.x, a2.y - b2.y);
          if (d0 > 0) this.zoomAt((a2.x + b2.x) / 2, (a2.y + b2.y) / 2, d1 / d0);
          track = [];
        }
        p.x = e.clientX; p.y = e.clientY;
        this.scheduleDraw();
      });
      const up = (e) => {
        ptrs.delete(e.pointerId);
        if (ptrs.size === 0 && track.length >= 2) { // fling: keep gliding with the release speed
          const [t0, x0, y0] = track[0], [t1, x1, y1] = track[track.length - 1];
          const dt = (t1 - t0) / 1000;
          if (dt > 0 && performance.now() - t1 < 80) {
            this.fling.vx = -(x1 - x0) / dt / this.cam.z;
            this.fling.vy = -(y1 - y0) / dt / this.cam.z;
            this.fling.t = performance.now();
            this.scheduleDraw();
          }
        }
        track = [];
      };
      cv.addEventListener('pointerup', up);
      cv.addEventListener('pointercancel', up);
      cv.addEventListener('wheel', (e) => { e.preventDefault(); this.zoomAt(e.clientX, e.clientY, Math.exp(-e.deltaY * 0.0015)); }, { passive: false });
      cv.addEventListener('dblclick', (e) => this.zoomAt(e.clientX, e.clientY, 2));
    }

    // keyboard (called by the page): arrows pan, + / - zoom, F find me; returns true if used
    key(e) {
      const step = 120 / this.cam.z;
      switch (e.key) {
        case 'ArrowLeft': this.cam.x -= step; break;
        case 'ArrowRight': this.cam.x += step; break;
        case 'ArrowUp': this.cam.y -= step; break;
        case 'ArrowDown': this.cam.y += step; break;
        case '+': case '=': this.zoomAt(innerWidth / 2, innerHeight / 2, 1.25); return true;
        case '-': case '_': this.zoomAt(innerWidth / 2, innerHeight / 2, 0.8); return true;
        case 'f': case 'F': this.centerOnPlayer(); return true;
        default: return false;
      }
      this.scheduleDraw();
      return true;
    }

    close() {
      if (this.closed) return;
      this.closed = true;
      for (const s of this.stamps.values()) if (s.bmp) s.bmp.close();
      this.stamps.clear();
      if (this.backdrop) this.backdrop.close();
      const M = this.M;
      M._sonic123_mapClose();
      M._free(this.buf);
      removeEventListener('resize', this.onResize);
      clearInterval(this.padTimer);
      this.root.remove();
      this.onClose();
    }
  }

  window.S3MapView = S3MapView;
})();
