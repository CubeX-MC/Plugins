const { Rcon, bot, inv, sleep, waitFor } = require('./lib');
(async () => { const r = new Rcon(25882, 'RegionsSmoke263');
  const A = bot('DuelAlice', 'en_us', 25881); await A.ready; await sleep(4500); const B = bot('DuelBob', 'zh_cn', 25881); await B.ready; await sleep(1500);
  for (const [n, it] of [['DuelAlice', 'diamond 3'], ['DuelBob', 'gold_ingot 2']]) { await r.cmd(`clear ${n}`); await r.cmd(`give ${n} ${it}`); }
  await r.cmd('tp DuelAlice 112 -60 12'); await r.cmd('tp DuelBob 128 -60 28'); await sleep(1500);
  A.chat('/regions game duel join'); await sleep(500); B.chat('/regions game duel join'); await sleep(500); A.chat('/regions game duel ready'); await sleep(500); B.chat('/regions game duel ready');
  await waitFor(async () => A.log.some(m => /Fight!/.test(m)), 40000); await sleep(1000);
  console.log('mid-match A', inv(A), '| B', inv(B));
  r.sock && 0; const s = new Rcon(25882, 'RegionsSmoke263'); await s.connect(); s.sock.write(s.pkt(77, 2, 'stop')); await sleep(3000); process.exit(0); })();
