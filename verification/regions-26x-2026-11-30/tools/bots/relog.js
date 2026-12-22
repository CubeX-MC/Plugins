const { Rcon, bot, inv, sleep } = require('./lib');
(async () => { const r = new Rcon(25882, 'RegionsSmoke263');
  const A = bot('DuelAlice', 'en_us', 25881); await A.ready; await sleep(4500); const B = bot('DuelBob', 'zh_cn', 25881); await B.ready; await sleep(3000);
  console.log('after restart A', inv(A), A.entity.position.floored(), '| B', inv(B), B.entity.position.floored());
  console.log((await r.cmd('regions game duel result')).trim()); A.quit(); B.quit(); await sleep(500); process.exit(0); })();
