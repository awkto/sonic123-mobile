// SPDX-License-Identifier: MIT
// The player's game files: which game a file belongs to, copying it into the data folder, searching a folder.
'use strict';
const fs = require('fs'), fsp = fs.promises, path = require('path'), crypto = require('crypto');

const FILE = { s1: 'Data.rsdk', s2: 'Data.rsdk', cd: 'Data.rsdk', mania: 'Data.rsdk', s3k: 'Sonic_Knuckles_wSonic3.bin' };
const NAME = { s1: 'Sonic 1', s2: 'Sonic 2', cd: 'Sonic CD', s3k: 'Sonic 3 & Knuckles', mania: 'Sonic Mania' };

/** RSDKv4 / v5 packs list their files by the MD5 of the lower-case path */
function hasFile(table, name) {
  const h = crypto.createHash('md5').update(name.toLowerCase()).digest(), k = Buffer.alloc(16);
  for (let i = 0; i < 16; i += 4) k.writeUInt32LE(h.readUInt32BE(i), i);
  for (let o = 0; o + 24 <= table.length; o += 24) if (table.compare(k, 0, 16, o, o + 16) === 0 || table.compare(h, 0, 16, o, o + 16) === 0) return true;
  return false;
}

/** the game a file belongs to, or null */
async function identify(file) {
  let f;
  try { f = await fsp.open(file, 'r'); } catch (e) { return null; }
  try {
    const size = (await f.stat()).size, h = Buffer.alloc(0x200);
    if (size < 1 << 20) return null;
    await f.read(h, 0, h.length, 0);
    const magic = h.toString('latin1', 0, 6);
    if (magic === 'RSDKvB') {
      const t = Buffer.alloc(h.readUInt16LE(6) * 24);
      await f.read(t, 0, t.length, 8);
      return hasFile(t, 'Data/Stages/Zone12/Act1.bin') || hasFile(t, 'Data/Animations/Tails2P.ani') || hasFile(t, 'Data/Sprites/EHZ/Objects.gif') ? 's2' : 's1';
    }
    if (magic === 'RSDKv5') return 'mania';
    if (size === 0x400000 && h.toString('latin1', 0x100, 0x104) === 'SEGA' && /KNUCKLES/.test(h.toString('latin1', 0x120, 0x150))) return 's3k';
    // RSDKv3 (Sonic CD) has no magic: the size of its folder table, the number of folders, then names xor-ed with their length
    const head = h.readUInt32LE(0), dirs = h.readUInt16LE(4), n = h[6];
    if (head > 64 && head < 1 << 16 && dirs > 0 && dirs < 1024 && n > 4 && n < 64 && Buffer.from(h.subarray(7, 7 + n).map((b) => b ^ (0xFF - n))).toString('latin1').startsWith('Data/')) return 'cd';
    return null;
  } catch (e) { return null; } finally { await f.close(); }
}

/** copies a file into the data folder (written next to its place, then renamed) */
async function add(dir, id, file) {
  const to = path.join(dir, id, FILE[id]);
  if (path.resolve(file) === path.resolve(to)) return;
  await fsp.mkdir(path.dirname(to), { recursive: true });
  await fsp.copyFile(file, to + '.part');
  await fsp.rename(to + '.part', to);
}

/** the games' files below a folder: {id: path}, the first of each */
async function search(root) {
  const found = {}, todo = [[root, 0]];
  let seen = 0;
  while (todo.length && seen < 200000) {
    const [d, deep] = todo.shift();
    let l;
    try { l = await fsp.readdir(d, { withFileTypes: true }); } catch (e) { continue; }
    for (const e of l) {
      seen++;
      const p = path.join(d, e.name);
      if (e.isDirectory()) { if (deep < 6) todo.push([p, deep + 1]); }
      else if (/\.(rsdk|bin|md|gen|smd)$/i.test(e.name)) { const id = await identify(p); if (id && !found[id]) found[id] = p; }
    }
  }
  return found;
}

module.exports = { FILE, NAME, identify, add, search };
