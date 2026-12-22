const { Rcon, bot, inv, sleep, waitFor } = require('./lib');
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263'); const say = async c => { const o = await r.cmd(c); console.log(`RCON> ${c}\n${o.trim()}`); return o; };
  const A = bot('EdgeAda', 'en_us', 25881); await A.ready; await sleep(4500); const B = bot('EdgeBen', 'zh_cn', 25881); await B.ready; await sleep(1500);
  const setup = async () => { for (const [n, item] of [['EdgeAda', 'diamond 2'], ['EdgeBen', 'gold_ingot 3']]) { await r.cmd(`clear ${n}`); await r.cmd(`give ${n} ${item}`); }
    await r.cmd('tp EdgeAda 112 -60 12'); await r.cmd('tp EdgeBen 128 -60 28'); await sleep(1200);
    A.log.length = 0; B.log.length = 0; A.chat('/regions game duel join'); await sleep(500); B.chat('/regions game duel join'); await sleep(500);
    A.chat('/regions game duel ready'); await sleep(500); B.chat('/regions game duel ready'); };
  const roundBegins = n => waitFor(async () => A.log.some(m => new RegExp(`Round ${n}/3 begins`).test(m)), 40000, 200);
  const done = () => waitFor(async () => A.log.some(m => /restored/.test(m)), 40000, 250);
  console.log('\n===== BO3: kill, timeout, kill');
  await setup(); await roundBegins(1); await sleep(500);
  await say('damage EdgeBen 40 minecraft:player_attack by EdgeAda');
  await roundBegins(2); console.log('-- round 2: let it time out (8s)');
  await roundBegins(3); await sleep(500); await say('damage EdgeBen 40 minecraft:player_attack by EdgeAda');
  await done(); await sleep(1500); await say('regions game duel result'); console.log('after BO3 A', inv(A), '| B', inv(B));
  console.log('\n===== leave mid-match');
  await sleep(2000); await setup(); await roundBegins(1); await sleep(800); B.chat('/regions game duel leave');
  await done(); await sleep(1500); await say('regions game duel result'); console.log('after leave A', inv(A), '| B', inv(B));
  console.log('\n===== reload mid-match');
  await sleep(2000); await setup(); await roundBegins(1); await sleep(800); await say('regions reload');
  await sleep(4000); await say('regions game duel status'); await say('regions game duel result'); console.log('after reload A', inv(A), '| B', inv(B));
  A.quit(); B.quit(); await sleep(600); process.exit(0);
})().catch(e => { console.error('FAIL', e); process.exit(1); });
