// SPDX-License-Identifier: MIT
// Serves app/ for tests in a browser: node test/serve.js [port] [data folder with s1/Data.rsdk ...]
'use strict';
const http = require('http'), fs = require('fs'), path = require('path');
const root = path.join(__dirname, '..', 'app'), port = +process.argv[2] || 8700, data = process.argv[3];
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.json': 'application/json', '.wasm': 'application/wasm', '.png': 'image/png', '.jpg': 'image/jpeg' };
http.createServer((q, r) => {
  const p = decodeURIComponent(new URL(q.url, 'http://x').pathname);
  const base = data && p.startsWith('/data/') ? path.resolve(data) : root;
  const f = path.join(base, base === root ? (p === '/' ? 'index.html' : p) : p.slice(6));
  if (!f.startsWith(base) || !fs.existsSync(f) || !fs.statSync(f).isFile()) { r.writeHead(404); return r.end(); }
  r.writeHead(200, { 'Content-Type': TYPES[path.extname(f)] || 'application/octet-stream', 'Content-Length': fs.statSync(f).size, 'Cache-Control': 'no-store' });
  if (q.method === 'HEAD') return r.end();
  fs.createReadStream(f).pipe(r);
}).listen(port, () => console.log('http://localhost:' + port + '/'));
