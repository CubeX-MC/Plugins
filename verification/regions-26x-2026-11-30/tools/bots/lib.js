const net = require('net'); const mineflayer = require('mineflayer');
const strip = s => s.replace(/\u00a7./g, '');
class Rcon {
  constructor(port, pw) { this.port = port; this.pw = pw; this.id = 10; }
  async connect() {
    this.sock = net.createConnection(this.port, '127.0.0.1'); this.buf = Buffer.alloc(0); this.waiters = [];
    this.sock.on('data', d => { this.buf = Buffer.concat([this.buf, d]); this.drain(); });
    await new Promise((r, j) => { this.sock.once('connect', r); this.sock.once('error', j); });
    await this.send(1, 3, this.pw);
  }
  drain() { while (this.buf.length >= 4) { const n = this.buf.readInt32LE(0); if (this.buf.length < 4 + n) return;
      const id = this.buf.readInt32LE(4); const body = this.buf.slice(12, 4 + n - 2).toString('utf8'); this.buf = this.buf.slice(4 + n);
      const w = this.waiters.find(x => x.id === id || id === -1); if (w) w.parts.push(body); const end = this.waiters.find(x => x.endId === id);
      if (end) { this.waiters.splice(this.waiters.indexOf(end), 1); end.resolve(strip(end.parts.join(''))); } else if (w && w.endId === undefined) { this.waiters.splice(this.waiters.indexOf(w), 1); w.resolve(body); } } }
  pkt(id, type, body) { const b = Buffer.from(body, 'utf8'); const p = Buffer.alloc(14 + b.length); p.writeInt32LE(10 + b.length, 0); p.writeInt32LE(id, 4); p.writeInt32LE(type, 8); b.copy(p, 12); return p; }
  send(id, type, body) { return new Promise(r => { this.waiters.push({ id, parts: [], resolve: r }); this.sock.write(this.pkt(id, type, body)); }); }
  async cmd(c) { for (let attempt = 0; attempt < 3; attempt++) { const fresh = new Rcon(this.port, this.pw);
      try { await Promise.race([fresh.connect(), new Promise((_, j) => setTimeout(() => j(new Error('connect timeout')), 5000))]);
        const out = await Promise.race([fresh.rawCmd(c), new Promise(r => setTimeout(() => r(null), 15000))]); if (out !== null) return out; }
      catch (e) { } finally { if (fresh.sock) fresh.sock.destroy(); } }
    return '[rcon failed after 3 attempts]'; }
  rawCmd(c) { const id = ++this.id; const endId = id + 100000; return new Promise(r => { this.waiters.push({ id, endId, parts: [], resolve: r }); this.sock.write(this.pkt(id, 2, c)); this.sock.write(this.pkt(endId, 0, '')); }); }
}
const sleep = ms => new Promise(r => setTimeout(r, ms));
function bot(name, locale, port) {
  const b = mineflayer.createBot({ host: '127.0.0.1', port, username: name, auth: 'offline', version: process.env.MCV || '26.1', locale, checkTimeoutInterval: 120000 });
  b.once('login', () => { b.settings.locale = locale; try { b.setSettings({}); } catch (e) {} }); b.log = []; b.tag = name;
  b.on('messagestr', m => { b.log.push(m); console.log(`  [${name}] ${m}`); });
  b.on('kicked', r => console.log(`  [${name}] KICKED ${JSON.stringify(r)}`)); b.on('error', e => console.log(`  [${name}] ERROR ${e.message}`));
b.ready = new Promise(r => b.once('spawn', r)); return b;
}
function inv(b) { const items = b.inventory.items().map(i => `${i.name}x${i.count}`); const slots = b.inventory.slots; const armor = [5,6,7,8,45].map(s => slots[s] ? slots[s].name : '-'); return `items=[${items.join(',')}] armor/off=[${armor.join(',')}]`; }
async function waitFor(fn, ms = 30000, step = 250) { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(step); } return null; }
module.exports = { Rcon, bot, inv, sleep, waitFor, strip };
