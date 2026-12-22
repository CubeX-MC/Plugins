const { Rcon, bot, sleep } = require('./lib');
(async () => { const r = new Rcon(25882, 'RegionsSmoke263');
  const a = bot('WarZed', 'zh_cn', 25881); await a.ready; await sleep(4500); const b = bot('WarYan', 'en_us', 25881); await b.ready; await sleep(1500);
  await r.cmd('tp WarZed 420 -60 20'); await r.cmd('tp WarYan 421 -60 20'); await sleep(1500);
  a.chat('/regions game war join'); await sleep(1500); b.chat('/regions game war join'); await sleep(1500); b.chat('/regions game war status'); await sleep(1500);
  a.quit(); b.quit(); await sleep(500); process.exit(0); })();
