// SPDX-License-Identifier: MIT
// sonic123 level map (#10): the map view shared by the in-game overlay (index.html, Map button / M / gamepad Back) and the
// standalone map page (map.html). A port of the Sonic CD app's map view. The engine (engines/rsdkv4/RSDKv4/S123Map.cpp) draws
// everything from the player's own Data.rsdk; this file only shows it:
//  - the foreground in 256 px chunks with mip levels when zoomed out, kept in an LRU cache that never drops a chunk drawn in the
//    current frame (no flicker), a few chunk renders per frame
//  - a still backdrop drawn by the engine's own parallax code, dimmed
//  - objects drawn by their own scripts ("stamps", deduplicated in the engine), in toggleable groups; checkpoints, giant rings
//    and the act's goal are circled and labelled so they stay findable when zoomed out
//  - the player (and Tails following him) as the game draws him, with a pulsing ring; the water level tinted
// Usage: const v = new S123MapView({ M: Module, standalone, onClose, extraBar }); await v.open(); ... v.close()
(function () {
  'use strict';
  const CHUNK = 256, MAX_BITMAPS = 160, BACK_W = 424, BACK_H = 240, BUDGET = 6;
  const GROUPS = [
    ['rings', 'Rings', true], ['monitors', 'Item boxes', true], ['enemies', 'Enemies', true], ['springs', 'Springs', true],
    ['checkpoints', 'Checkpoints', true], ['goals', 'Giant rings / goal', true], ['hazards', 'Hazards', true],
    ['breakable', 'Breakables', true], ['gimmicks', 'Gimmicks', true], ['logic', 'Logic (invisible)', false],
  ];
  const MARK = { checkpoints: '#7cc4ff', goals: '#ffd84a' };
  let groupsJson = null;

  const css = `
  .s1m { position: fixed; inset: 0; z-index: 50; background: #0b1020; color: #e8ecf8; font: 14px/1.35 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
         overflow: hidden; overscroll-behavior: none; -webkit-user-select: none; user-select: none; touch-action: none; }
  .s1m canvas.view { position: absolute; inset: 0; display: block; cursor: grab; touch-action: none; }
  .s1m canvas.back { pointer-events: none; }
  .s1m .bar { position: absolute; left: 0; right: 0; top: 0; display: flex; align-items: center; gap: 6px; padding: calc(6px + env(safe-area-inset-top)) 8px 6px;
              background: rgba(21,28,51,.94); border-bottom: 1px solid #26304f; flex-wrap: wrap; }
  .s1m .bar .title { font-weight: 700; padding: 0 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 50vw; }
  .s1m .bar .grow { flex: 1; }
  .s1m .bar .hint { color: #93a0c4; font-size: 12px; white-space: nowrap; }
  .s1m button { background: #151c33; color: #e8ecf8; border: 1px solid #26304f; border-radius: 8px; padding: 6px 11px; font: inherit; font-weight: 600; min-height: 36px; cursor: pointer; }
  .s1m button:hover { border-color: #93a0c4; }
  .s1m button.icon { width: 40px; font-size: 18px; padding: 0; }
  .s1m .menu { position: absolute; left: 8px; z-index: 2; display: none; flex-direction: column; gap: 6px; padding: 8px; background: rgba(21,28,51,.98);
               border: 1px solid #26304f; border-radius: 10px; max-height: 70vh; overflow: auto; }
  .s1m .menu.open { display: flex; }
  .s1m .menu button { text-align: left; min-width: 190px; }
  .s1m .menu button.on { background: #3b82f6; color: #fff; border-color: #3b82f6; }
  .s1m .status { position: absolute; left: 8px; bottom: calc(8px + env(safe-area-inset-bottom)); background: rgba(21,28,51,.92); border: 1px solid #26304f;
                 border-radius: 8px; padding: 6px 9px; color: #93a0c4; font-size: 12px; max-width: calc(100% - 16px); }
  .s1m .status b { color: #e8ecf8; }
  `;
  function injectCss() {
    if (document.getElementById('s1m-css')) return;
    const s = document.createElement('style');
    s.id = 's1m-css';
    s.textContent = css;
    document.head.appendChild(s);
  }
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };

  async function loadGroups() {
    if (groupsJson) return groupsJson;
    let j = {};
    try { j = await fetch('object-groups.json').then((r) => r.json()); } catch (e) { j = {}; }
    groupsJson = {};
    for (const k of Object.keys(j)) if (Array.isArray(j[k])) groupsJson[k] = new Set(j[k]);
    return groupsJson;
  }

  class S123MapView {
    constructor(opts) {
      injectCss();
      this.M = opts.M;
      this.standalone = !!opts.standalone;
      this.onClose = opts.onClose || (() => {});
      this.root = el('div', 's1m');
      this.root.tabIndex = -1;
      // the dimmed backdrop is its own canvas under the view, drawn once (scaling it every frame is the costliest part of a frame)
      this.backCanvas = el('canvas', 'view back');
      this.root.appendChild(this.backCanvas);
      this.canvas = el('canvas', 'view');
      this.g = this.canvas.getContext('2d');
      this.root.appendChild(this.canvas);
      this.show = {};
      for (const [k, , on] of GROUPS) this.show[k] = on;
      this.show.backdrop = true;
      this.show.water = true;
      this.show.labels = false;
      this.cam = { x: 0, y: 0, z: 1 };
      this.cache = new Map(); this.lastUsed = new Map(); this.bitmapCount = 0; this.frameNo = 0; this.usedThisFrame = 0;
      this.stamps = new Map(); // id -> {ox, oy, w, h, bmp}
      this.info = null; this.objects = []; this.backdrop = null; this.players = [];
      this.fling = { vx: 0, vy: 0, t: 0 };
      this.perf = { frames: 0 };
      this.pad = { last: 0, prev: [1, 3, 8] }; // a button held when the map opens (Back) counts only after it is released
      this.buildUi(opts.extraBar);
      (opts.parent || document.body).appendChild(this.root);
      this.alloc();
      this.bindInput();
      this.resize();
      this.onResize = () => this.resize();
      addEventListener('resize', this.onResize);
      this.drawQueued = false;
    }

    alloc() {
      const M = this.M;
      this.buf = M._malloc(CHUNK * CHUNK * 4);
      this.sprBuf = M._malloc(512 * 240 * 4);
      this.backBuf = M._malloc(BACK_W * BACK_H * 4);
    }

    buildUi(extraBar) {
      const bar = el('div', 'bar');
      this.burger = el('button', 'icon', '☰');
      this.burger.title = 'Object groups, backdrop, labels';
      this.burger.onclick = () => this.toggleMenu();
      bar.appendChild(this.burger);
      if (extraBar) bar.appendChild(extraBar);
      this.titleEl = el('div', 'title', 'Map');
      if (extraBar) this.titleEl.style.display = 'none'; // the standalone page has its act picker there
      bar.appendChild(this.titleEl);
      bar.appendChild(el('div', 'grow'));
      bar.appendChild(el('span', 'hint', this.standalone ? 'drag / wheel / pinch' : 'drag / wheel / pinch · M or Esc returns'));
      if (!this.standalone) {
        const me = el('button', 'icon', '◎');
        me.title = 'Find me (C)';
        me.onclick = () => this.centerOnPlayer();
        bar.appendChild(me);
        const close = el('button', 'icon', '✕');
        close.title = 'Back to the game (M / Esc)';
        close.onclick = () => this.close();
        close.id = 's1m-close';
        bar.appendChild(close);
      }
      this.bar = bar;
      this.root.appendChild(bar);
      const menu = el('div', 'menu');
      for (const [k, label] of GROUPS) menu.appendChild(this.chip(label, k));
      menu.appendChild(this.chip('Backdrop', 'backdrop'));
      menu.appendChild(this.chip('Water level', 'water'));
      menu.appendChild(this.chip('Labels', 'labels'));
      if (!this.standalone) {
        const me = el('button', '', 'Find me');
        me.onclick = () => { this.toggleMenu(false); this.centerOnPlayer(); };
        menu.appendChild(me);
      }
      this.menu = menu;
      this.root.appendChild(menu);
      this.statusEl = el('div', 'status', 'Opening map…');
      this.root.appendChild(this.statusEl);
    }

    chip(label, key) {
      const b = el('button', this.show[key] ? 'on' : '', label);
      b.dataset.key = key;
      b.onclick = () => { this.show[key] = !this.show[key]; b.classList.toggle('on', this.show[key]); if (key === 'backdrop') this.drawBackdrop(); this.scheduleDraw(); };
      return b;
    }

    toggleMenu(force) {
      const open = force === undefined ? !this.menu.classList.contains('open') : force;
      this.menu.classList.toggle('open', open);
      this.menu.style.top = (this.bar.offsetHeight + 6) + 'px';
    }

    status(html) { this.statusEl.innerHTML = html; }

    // ---- open: the engine is parked by the caller (s123_map_pause / the standalone page's load) ---------------------------
    async open() {
      const t0 = performance.now();
      this.groups = await loadGroups();
      const M = this.M;
      const inf = this.info = JSON.parse(M.UTF8ToString(M._s123_map_open()));
      this.perf.open = performance.now() - t0;
      this.titleEl.textContent = stageTitle(inf.zone, inf.act);
      this.player = inf.player;
      this.players = [];
      if (!this.standalone) {
        for (const [k, p] of [[1, inf.sidekick], [0, inf.player]]) { // sidekick first: the player is drawn on top
          if (!p || !p.ok) continue;
          const e = { x: p.x, y: p.y, dir: p.dir, main: k === 0, stamp: null, bmp: null };
          if (p.stamp) {
            const [ox, oy, w, h] = p.stamp;
            M._s123_map_player_stamp(k, this.sprBuf);
            const px = new Uint8ClampedArray(M.HEAPU8.buffer, this.sprBuf, w * h * 4).slice();
            e.stamp = { ox, oy, w, h };
            e.bmp = await createImageBitmap(new ImageData(px, w, h));
          }
          this.players.push(e);
        }
      }
      this.fg = inf.layers.find((l) => l.index === 0) || inf.layers[0];
      this.objects = inf.objects.map(([name, x, y, slot, prop, state, drawOrder], i) => ({
        i, name, x, y, slot, prop, state, drawOrder, group: this.groupOf(name, drawOrder), stamp: -2,
      })).filter((o) => o.group !== 'hidden');
      this.byIndex = new Map(inf.objects.map((_, i) => [i, null]));
      for (const o of this.objects) this.byIndex.set(o.i, o);
      this.fitStart();
      this.renderBackdrop();
      this.status('Drawing objects…');
      this.scheduleDraw();
      await this.captureStamps();
      if (!this.closed) this.summary();
      return inf;
    }

    groupOf(name, drawOrder) {
      const G = this.groups;
      const has = (k) => G[k] && G[k].has(name);
      if (has('hidden')) return 'hidden';
      for (const k of ['rings', 'monitors', 'checkpoints', 'goals', 'springs', 'enemies', 'hazards', 'breakable', 'logic']) if (has(k)) return k;
      if (/Spring/i.test(name)) return 'springs';
      if (/Spike/i.test(name)) return 'hazards';
      if (/Break|Crumbl|Collaps|Smash/i.test(name)) return 'breakable';
      if (/^(Boss|Eggman|Robotnik)/i.test(name)) return 'enemies';
      return 'gimmicks';
    }

    summary() {
      const c = {};
      for (const o of this.objects) c[o.group] = (c[o.group] || 0) + 1;
      const boxes = this.objects.filter((o) => o.name === 'Monitor').length;
      let s = `<b>${esc(this.titleEl.textContent)}</b> · ${c.rings || 0} rings · ${boxes} item boxes · ${c.enemies || 0} enemies · ` +
        `${c.checkpoints || 0} checkpoints`;
      const giant = this.objects.filter((o) => o.name === 'SpecialRing').length;
      if (giant) s += ` · ${giant} giant ring${giant > 1 ? 's' : ''}`;
      if (this.info.water >= 0) s += ' · water';
      this.status(s);
    }

    // ---- stamps: objects drawn by their own scripts, in batches so the page stays responsive ------------------------------
    async captureStamps() {
      const M = this.M, n = this.byIndex.size;
      const t0 = performance.now();
      let first = 0, made = 0;
      while (first < n) {
        if (this.closed) return;
        const r = JSON.parse(M.UTF8ToString(M._s123_map_capture(first, 48)));
        if (!r.done) break;
        first += r.done;
        for (const [id, ox, oy, w, h] of r.stamps) {
          M._s123_map_stamp(id, this.sprBuf);
          const px = new Uint8ClampedArray(M.HEAPU8.buffer, this.sprBuf, w * h * 4).slice();
          const st = { ox, oy, w, h, bmp: null };
          this.stamps.set(id, st);
          made++;
          createImageBitmap(new ImageData(px, w, h)).then((b) => { if (!this.closed) { st.bmp = b; this.scheduleDraw(); } else b.close(); });
        }
        for (const [i, sid] of r.objs) {
          const o = this.byIndex.get(i);
          if (!o) continue;
          o.stamp = sid;
          if (sid < 0 && o.group === 'gimmicks') o.group = 'logic';
        }
        this.scheduleDraw();
        await sleep(0);
      }
      this.perf.capture = performance.now() - t0;
      this.perf.objects = n;
      this.perf.stamps = made;
    }

    // ---- backdrop -----------------------------------------------------------------------------------------------------
    renderBackdrop() {
      const M = this.M;
      const p = this.player && this.player.ok ? this.player : this.startPoint();
      const t0 = performance.now();
      M._s123_map_backdrop(Math.round(p.x - BACK_W / 2), Math.round(p.y - BACK_H / 2), BACK_W, BACK_H, this.backBuf);
      this.perf.backdrop = performance.now() - t0;
      const px = new Uint8ClampedArray(M.HEAPU8.buffer, this.backBuf, BACK_W * BACK_H * 4).slice();
      createImageBitmap(new ImageData(px, BACK_W, BACK_H)).then((b) => {
        if (this.closed) { b.close(); return; }
        if (this.backdrop) this.backdrop.close();
        this.backdrop = b;
        this.drawBackdrop();
      });
    }

    startPoint() {
      const rings = this.objects.filter((o) => o.name === 'Ring').sort((a, b) => a.x - b.x);
      const o = rings[0] || this.objects[0];
      return o ? { x: o.x, y: o.y } : { x: this.fg ? this.fg.w / 2 : 0, y: this.fg ? this.fg.h / 2 : 0 };
    }

    // ---- caches -------------------------------------------------------------------------------------------------------
    clearCaches() {
      for (const v of this.cache.values()) if (v && v !== 'pending') v.close();
      this.cache.clear(); this.lastUsed.clear(); this.bitmapCount = 0;
      for (const s of this.stamps.values()) if (s.bmp) s.bmp.close();
      this.stamps.clear();
      if (this.backdrop) { this.backdrop.close(); this.backdrop = null; }
      for (const p of this.players) if (p.bmp) p.bmp.close();
      this.players = [];
    }

    evict() {
      const cap = Math.max(MAX_BITMAPS, this.usedThisFrame * 2);
      if (this.bitmapCount <= cap) return;
      for (const [k, v] of this.cache) {
        if (this.bitmapCount <= cap * 0.8) break;
        if (this.lastUsed.get(k) === this.frameNo) continue; // never a chunk drawn in this frame (the zoomed-out flicker)
        if (v && v !== 'pending') { v.close(); this.bitmapCount--; }
        this.cache.delete(k);
        this.lastUsed.delete(k);
      }
    }

    chunk(layer, cx, cy, L, key) {
      const M = this.M;
      this.cache.set(key, 'pending');
      const t0 = performance.now();
      M._s123_map_render(layer, (cx * CHUNK) << L, (cy * CHUNK) << L, CHUNK, CHUNK, L, this.buf);
      const dt = performance.now() - t0;
      const pf = this.perf.chunks || (this.perf.chunks = {});
      const e = pf[L] || (pf[L] = { n: 0, ms: 0 });
      e.n++; e.ms += dt;
      const px = new Uint8ClampedArray(M.HEAPU8.buffer, this.buf, CHUNK * CHUNK * 4);
      let any = false;
      for (let i = 3; i < px.length; i += 4) if (px[i]) { any = true; break; }
      if (!any) { this.cache.set(key, null); return null; }
      const copy = px.slice();
      createImageBitmap(new ImageData(copy, CHUNK, CHUNK)).then((bmp) => {
        if (!this.closed && this.cache.get(key) === 'pending') { this.cache.set(key, bmp); this.bitmapCount++; this.scheduleDraw(); } else bmp.close();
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
      for (const c of [this.canvas, this.backCanvas]) {
        c.width = Math.round(innerWidth * dpr);
        c.height = Math.round(innerHeight * dpr);
        c.style.width = innerWidth + 'px';
        c.style.height = innerHeight + 'px';
      }
      this.drawBackdrop();
      this.scheduleDraw();
    }

    drawBackdrop() {
      const cv = this.backCanvas, g = cv.getContext('2d');
      g.fillStyle = '#05070f';
      g.fillRect(0, 0, cv.width, cv.height);
      if (this.show.backdrop && this.backdrop) {
        const k = Math.max(cv.width / BACK_W, cv.height / BACK_H);
        g.imageSmoothingEnabled = true;
        g.drawImage(this.backdrop, (cv.width - BACK_W * k) / 2, (cv.height - BACK_H * k) / 2, BACK_W * k, BACK_H * k);
        g.fillStyle = 'rgba(5,7,15,0.45)';
        g.fillRect(0, 0, cv.width, cv.height);
      }
    }

    draw() {
      if (this.closed) return; // buffers are freed
      const t0 = performance.now();
      const g = this.g, cv = this.canvas, dpr = devicePixelRatio || 1;
      const padActive = this.pollPad();
      this.stepFling();
      g.setTransform(1, 0, 0, 1, 0, 0);
      g.clearRect(0, 0, cv.width, cv.height);
      if (!this.info) return;
      const s = this.cam.z * dpr;
      const L = Math.max(0, Math.min(6, Math.floor(Math.log2(1 / s) + 1e-6)));
      g.imageSmoothingEnabled = s * (1 << L) < 1;
      g.imageSmoothingQuality = 'low'; // the mip levels are already box-filtered
      this.budget = BUDGET;
      this.frameNo++;
      this.usedThisFrame = 0;
      if (this.fg) this.drawLayer(this.fg, s, L);
      this.evict();
      this.drawWater(s);
      this.drawObjects(s);
      this.drawPlayers(s);
      this.perf.frames++;
      this.perf.drawMs = (this.perf.drawMs || 0) + performance.now() - t0;
      if (this.fling.vx || this.fling.vy || this.pulse || padActive) this.scheduleDraw();
    }

    drawLayer(l, s, L) {
      const g = this.g, cv = this.canvas;
      const size = CHUNK << L;
      const offX = -this.cam.x * s, offY = -this.cam.y * s;
      const mx = Math.ceil(l.w / size) - 1, my = Math.ceil(l.h / size) - 1;
      const x0 = Math.max(0, Math.floor(-offX / s / size)), x1 = Math.min(mx, Math.floor((cv.width - offX) / s / size));
      const y0 = Math.max(0, Math.floor(-offY / s / size)), y1 = Math.min(my, Math.floor((cv.height - offY) / s / size));
      // centre-out order so the middle of the screen fills in first
      const cxm = (x0 + x1) / 2, cym = (y0 + y1) / 2, list = [];
      for (let cy = y0; cy <= y1; cy++) for (let cx = x0; cx <= x1; cx++) list.push([cx, cy, (cx - cxm) ** 2 + (cy - cym) ** 2]);
      list.sort((a, b) => a[2] - b[2]);
      for (const [cx, cy] of list) {
        const key = `${l.index}:${L}:${cx}:${cy}`;
        let c = this.cache.get(key);
        this.lastUsed.set(key, this.frameNo);
        this.usedThisFrame++;
        if (c === undefined) {
          // fall back to a coarser level that is already there while this one renders
          if (this.budget-- <= 0) { this.drawFallback(l, cx, cy, L, s, offX, offY); this.scheduleDraw(); continue; }
          c = this.chunk(l.index, cx, cy, L, key);
        } else if (c && c !== 'pending') { this.cache.delete(key); this.cache.set(key, c); }
        if (c && c !== 'pending') {
          const dx0 = Math.round(offX + cx * size * s), dy0 = Math.round(offY + cy * size * s);
          const dx1 = Math.round(offX + (cx + 1) * size * s), dy1 = Math.round(offY + (cy + 1) * size * s);
          g.drawImage(c, dx0, dy0, dx1 - dx0, dy1 - dy0);
        } else if (c === 'pending') this.drawFallback(l, cx, cy, L, s, offX, offY);
      }
    }

    drawFallback(l, cx, cy, L, s, offX, offY) {
      for (let up = 1; up <= 3 && L + up <= 6; up++) {
        const P = L + up, f = 1 << up, pcx = Math.floor(cx / f), pcy = Math.floor(cy / f);
        const c = this.cache.get(`${l.index}:${P}:${pcx}:${pcy}`);
        if (!c || c === 'pending') continue;
        this.lastUsed.set(`${l.index}:${P}:${pcx}:${pcy}`, this.frameNo);
        const sub = CHUNK / f, sx = (cx - pcx * f) * sub, sy = (cy - pcy * f) * sub, size = CHUNK << L;
        const dx0 = Math.round(offX + cx * size * s), dy0 = Math.round(offY + cy * size * s);
        const dx1 = Math.round(offX + (cx + 1) * size * s), dy1 = Math.round(offY + (cy + 1) * size * s);
        this.g.drawImage(c, sx, sy, sub, sub, dx0, dy0, dx1 - dx0, dy1 - dy0);
        return;
      }
    }

    drawWater(s) {
      const w = this.info.water;
      if (!this.show.water || !(w >= 0) || !this.fg) return;
      const g = this.g;
      g.setTransform(s, 0, 0, s, -this.cam.x * s, -this.cam.y * s);
      g.fillStyle = 'rgba(40,110,255,0.22)';
      g.fillRect(0, w, this.fg.w, this.fg.h - w);
      g.fillStyle = 'rgba(150,200,255,0.8)';
      g.fillRect(0, w - 1 / this.cam.z, this.fg.w, 2 / this.cam.z);
    }

    drawObjects(s) {
      const g = this.g, z = this.cam.z;
      g.setTransform(s, 0, 0, s, -this.cam.x * s, -this.cam.y * s);
      const vx0 = this.cam.x - 160, vy0 = this.cam.y - 160, vx1 = this.cam.x + innerWidth / z + 160, vy1 = this.cam.y + innerHeight / z + 160;
      const labels = [];
      for (const o of this.objects) {
        if (!this.show[o.group]) continue;
        if (o.x < vx0 || o.x > vx1 || o.y < vy0 || o.y > vy1) continue;
        const st = o.stamp >= 0 ? this.stamps.get(o.stamp) : null;
        if (st && st.bmp) {
          g.imageSmoothingEnabled = s < 1;
          g.drawImage(st.bmp, o.x + st.ox, o.y + st.oy);
        } else if (o.stamp === -2 || !st) {
          g.fillStyle = colorFor(o.name);
          g.beginPath(); g.arc(o.x, o.y, 3.5 / z, 0, Math.PI * 2); g.fill();
        }
        if (o.group === 'breakable') {
          const bx = st ? o.x + st.ox : o.x - 16, by = st ? o.y + st.oy : o.y - 16, bw = st ? st.w : 32, bh = st ? st.h : 32;
          g.fillStyle = 'rgba(255,150,40,.18)'; g.fillRect(bx, by, bw, bh);
          g.setLineDash([6 / z, 4 / z]); g.lineWidth = 2 / z; g.strokeStyle = 'rgba(255,150,40,.9)'; g.strokeRect(bx, by, bw, bh); g.setLineDash([]);
        }
        const col = MARK[o.group];
        if (col) {
          // keep checkpoints, giant rings and the goal findable at any zoom
          const r = Math.max(o.group === 'goals' ? 40 : 26, 9 / z);
          g.lineWidth = 3 / z; g.strokeStyle = col;
          g.beginPath(); g.arc(o.x, o.y - (st ? st.h / 4 : 0), r, 0, Math.PI * 2); g.stroke();
          if (z < 0.5) { g.fillStyle = col; g.beginPath(); g.arc(o.x, o.y, 5 / z, 0, Math.PI * 2); g.fill(); }
          if (z >= 0.3 || o.group === 'goals') labels.push([o, markLabel(o), col]);
        } else if (this.show.labels && z >= 0.75) labels.push([o, o.name, '#fff']);
      }
      g.font = `${13 / z}px system-ui, sans-serif`;
      g.textBaseline = 'bottom';
      for (const [o, text, col] of labels) {
        g.fillStyle = col; g.strokeStyle = 'rgba(0,0,0,.85)'; g.lineWidth = 3 / z;
        const tx = o.x + 16 / z, ty = o.y - 18 / z;
        g.strokeText(text, tx, ty); g.fillText(text, tx, ty);
      }
    }

    drawPlayers(s) {
      this.pulse = false;
      if (this.standalone || !this.players.length) return;
      const g = this.g, z = this.cam.z;
      g.setTransform(s, 0, 0, s, -this.cam.x * s, -this.cam.y * s);
      for (const p of this.players) {
        if (p.main) { // pulsing ring where he is
          const ph = (performance.now() % 1200) / 1200;
          const r = Math.max(22, 18 / z) * (1 + ph * 0.6);
          g.lineWidth = 3 / z;
          g.strokeStyle = `rgba(255,220,80,${1 - ph})`;
          g.beginPath(); g.arc(p.x, p.y, r, 0, Math.PI * 2); g.stroke();
          this.pulse = true;
        }
        if (p.bmp) {
          const k = Math.max(1, 0.5 / z), st = p.stamp; // stays visible zoomed far out
          g.imageSmoothingEnabled = false;
          g.drawImage(p.bmp, p.x + st.ox * k, p.y + st.oy * k, st.w * k, st.h * k);
        } else {
          const a = 12 / z, dir = p.dir ? -1 : 1;
          g.fillStyle = p.main ? '#ff5050' : '#ffb050';
          g.beginPath(); g.moveTo(p.x + dir * a, p.y); g.lineTo(p.x - dir * a * 0.7, p.y - a * 0.8); g.lineTo(p.x - dir * a * 0.3, p.y);
          g.lineTo(p.x - dir * a * 0.7, p.y + a * 0.8); g.closePath(); g.fill();
        }
      }
    }

    // ---- camera -------------------------------------------------------------------------------------------------------
    fitStart() {
      if (!this.standalone && this.player && this.player.ok) { this.cam.z = 1.5; this.centerOnPlayer(); return; }
      const top = this.bar.offsetHeight, w = this.fg ? this.fg.w : 1000;
      const st = this.startPoint();
      this.cam.z = Math.min(1, Math.max(0.35, innerWidth / w));
      this.cam.x = st.x - innerWidth / this.cam.z / 3;
      this.cam.y = st.y - (top + (innerHeight - top) / 2) / this.cam.z;
    }

    centerOnPlayer() {
      if (!this.player || !this.player.ok) return;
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

    // gamepad (standard mapping): left stick / d-pad pan, LB / RB or LT / RT zoom, Y find me, B / Back close; returns true while
    // something is held (keeps the draw loop running)
    pollPad() {
      const pads = navigator.getGamepads ? [...navigator.getGamepads()].filter((p) => p && p.mapping === 'standard') : [];
      if (!pads.length) return false;
      const now = performance.now(), dt = Math.min(0.05, this.pad.last ? (now - this.pad.last) / 1000 : 0);
      this.pad.last = now;
      let ax = 0, ay = 0, zoom = 0, active = false;
      const pressed = [];
      for (const p of pads) {
        const b = (i) => !!(p.buttons[i] && p.buttons[i].pressed);
        const dz = (v) => (Math.abs(v) > 0.2 ? v : 0);
        ax += dz(p.axes[0] || 0) + (b(15) ? 1 : 0) - (b(14) ? 1 : 0);
        ay += dz(p.axes[1] || 0) + (b(13) ? 1 : 0) - (b(12) ? 1 : 0);
        zoom += (b(5) || b(7) ? 1 : 0) - (b(4) || b(6) ? 1 : 0);
        for (const i of [1, 3, 8]) if (b(i)) pressed.push(i);
      }
      const edge = (i) => pressed.includes(i) && !this.pad.prev.includes(i);
      if (!this.standalone && (edge(1) || edge(8))) { this.pad.prev = pressed; setTimeout(() => this.close(), 0); return false; }
      if (edge(3)) this.centerOnPlayer();
      this.pad.prev = pressed;
      if (ax || ay) { this.cam.x += ax * 900 * dt / this.cam.z; this.cam.y += ay * 900 * dt / this.cam.z; active = true; }
      if (zoom) { this.zoomAt(innerWidth / 2, innerHeight / 2, Math.exp(zoom * 1.6 * dt)); active = true; }
      return active || pressed.length > 0 || true; // poll while a pad is connected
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
        if (this.onView) this.onView();
      };
      cv.addEventListener('pointerup', up);
      cv.addEventListener('pointercancel', up);
      cv.addEventListener('wheel', (e) => { e.preventDefault(); this.zoomAt(e.clientX, e.clientY, Math.exp(-e.deltaY * 0.0015)); if (this.onView) this.onView(); }, { passive: false });
      cv.addEventListener('dblclick', (e) => this.zoomAt(e.clientX, e.clientY, 2));
    }

    // keyboard (called by the page): arrows pan, + / - zoom, C find me; returns true if used
    key(e) {
      const step = 120 / this.cam.z;
      switch (e.key) {
        case 'ArrowLeft': this.cam.x -= step; break;
        case 'ArrowRight': this.cam.x += step; break;
        case 'ArrowUp': this.cam.y -= step; break;
        case 'ArrowDown': this.cam.y += step; break;
        case '+': case '=': this.zoomAt(innerWidth / 2, innerHeight / 2, 1.25); return true;
        case '-': case '_': this.zoomAt(innerWidth / 2, innerHeight / 2, 0.8); return true;
        case 'c': case 'C': this.centerOnPlayer(); return true;
        default: return false;
      }
      this.scheduleDraw();
      return true;
    }

    close() {
      if (this.closed) return;
      this.closed = true;
      this.clearCaches();
      const M = this.M;
      M._s123_map_close();
      M._free(this.buf); M._free(this.sprBuf); M._free(this.backBuf);
      removeEventListener('resize', this.onResize);
      this.root.remove();
      this.onClose();
    }
  }

  function markLabel(o) {
    if (o.group === 'checkpoints') return 'Checkpoint';
    if (o.name === 'SpecialRing') return 'Giant ring';
    if (o.name === 'AnimalPrison') return 'Capsule';
    return 'Goal';
  }
  function colorFor(name) {
    let h = 0;
    for (const ch of name) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
    return `hsl(${h % 360} 85% 60%)`;
  }
  function esc(t) { return String(t).replace(/[&<>]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' })[c]); }
  function titleCase(s) { return String(s || '').toLowerCase().replace(/\b\w/g, (c) => c.toUpperCase()); }
  // "GREEN HILL ZONE", 2 -> "Green Hill Zone 2"
  function stageTitle(zone, act) { return titleCase(zone).trim() + (act ? ' ' + act : ''); }

  window.S123MapView = S123MapView;
  window.S123MapStageTitle = stageTitle;
})();
