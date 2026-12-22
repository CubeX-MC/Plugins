const { Rcon, bot, sleep } = require('./lib');
const RAW = /MemorySection|\b(gui|labels|game|command|errors|help)\.[a-z0-9_-]+\.[a-z0-9_.-]+|<[a-z_-]+>/;
const DANGER = /delete|删除|archive|归档|withdraw|撤回|remove|移除|publish|发布|rollback|回滚|freeze|冻结|end|结束|cleanup|清理|disable|禁用|apply|应用|套用|confirm|确认/i;
function text(item) {
  if (!item) return null;
  const parts = [];
  const flat = j => { if (j == null) return ''; if (typeof j === 'string') { try { return flat(JSON.parse(j)); } catch { return j; } }
    if (Array.isArray(j)) return j.map(flat).join('');
    if (j.type && 'value' in j) return flat(j.value);
    let s = flat(j.text) + flat(j.translate) + (j[''] ? flat(j['']) : ''); if (j.extra) s += flat(j.extra); return s; };
  const comps = item.components || [];
  for (const c of comps) { if (c.type === 'custom_name' || c.type === 'item_name') parts.push(flat(c.data)); if (c.type === 'lore') (c.data || []).forEach(l => parts.push(flat(l))); }
  if (!parts.length && item.customName) parts.push(flat(item.customName));
  if (!parts.length && item.name && !item.components) parts.push(item.name);
  return parts.join(' | ');
}
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263');
  const who = process.argv[2] || 'GuiAdmin', loc = process.argv[3] || 'en_us', cmd = '/' + (process.argv[4] || 'regions gui'), depth = +(process.argv[5] || 2);
  const b = bot(who, loc, 25881); await b.ready; await sleep(1500);
  if (who.startsWith('GuiAdmin')) await r.cmd(`op ${who}`); else await r.cmd(`deop ${who}`);
  await r.cmd(`tp ${who} 60 -60 60`); await sleep(800);
  const findings = new Set(); let pages = 0; const seenTitles = new Set();
  const open = () => new Promise(res => { const t = setTimeout(() => res(null), 3000); b.once('windowOpen', w => { clearTimeout(t); res(w); }); });
  const snapshot = w => { const title = text({ customName: w.title }) || JSON.stringify(w.title); const items = [];
    for (let s = 0; s < w.inventoryStart; s++) { const t = text(w.slots[s]); if (t) items.push([s, t]); } return { title, items }; };
  const check = (where, str) => { if (RAW.test(str)) findings.add(`${where} :: ${str.slice(0, 160)}`); };
  async function visit(path, d) {
    const first0 = open(); b.chat(cmd); let w = await first0; if (!w) { findings.add(`${path.join('>')} :: menu did not open`); return; }
    for (const s of path) { const p = open(); b.clickWindow(s, 0, 0).catch(() => {}); w = await p; if (!w) return; }
    const snap = snapshot(w); pages++; check(`[${path.join('>')}] title`, snap.title);
    const key = snap.title + '|' + snap.items.length; const first = !seenTitles.has(key); seenTitles.add(key);
    if (first) console.log(`PAGE ${path.join('>') || 'root'} "${snap.title}" items=${snap.items.length}`);
    for (const [s, t] of snap.items) check(`[${path.join('>')}] slot ${s}`, t);
    b.closeWindow(w); await sleep(250);
    if (!first || d >= depth) return;
    for (const [s, t] of snap.items) { if (DANGER.test(t)) continue; await visit([...path, s], d + 1); }
  }
  await visit([], 0);
  console.log(`pages visited: ${pages}, distinct: ${seenTitles.size}`); console.log(findings.size ? 'FINDINGS:\n' + [...findings].join('\n') : 'FINDINGS: none');
  b.quit(); await sleep(500); process.exit(0);
})().catch(e => { console.error('FAIL', e); process.exit(1); });
