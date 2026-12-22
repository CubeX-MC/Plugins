const { Rcon, bot, inv, sleep, waitFor } = require('./lib');
(async () => { const r = new Rcon(25882, 'RegionsSmoke263');
  const A = bot('EdgeAda', 'en_us', 25881); await A.ready; await sleep(4500); const B = bot('EdgeBen', 'zh_cn', 25881); await B.ready; await sleep(1500);
  for (const [n, it] of [['EdgeAda', 'diamond 2'], ['EdgeBen', 'gold_ingot 3']]) { await r.cmd(`clear ${n}`); await r.cmd(`give ${n} ${it}`); }
  await r.cmd('tp EdgeAda 112 -60 12'); await r.cmd('tp EdgeBen 128 -60 28'); await sleep(1500);
  A.chat('/regions game duel join'); await sleep(500); B.chat('/regions game duel join'); await sleep(500); A.chat('/regions game duel ready'); await sleep(500); B.chat('/regions game duel ready');
  await waitFor(async () => A.log.some(m => /Round 1 begins|Round 1\/5 begins/.test(m)), 40000, 200); await sleep(800);
  console.log('round1 started; Ben leaves'); B.chat('/regions game duel leave');
  await waitFor(async () => A.log.some(m => /restored/.test(m)), 20000, 250); await sleep(1500);
  console.log((await r.cmd('regions game duel result')).trim()); console.log('after A', inv(A), '| B', inv(B));
  A.quit(); B.quit(); await sleep(500); process.exit(0); })();
