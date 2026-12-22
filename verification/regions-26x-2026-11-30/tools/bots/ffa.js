const { Rcon, bot, inv, sleep, waitFor } = require('./lib');
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263'); await r.connect(); const say = async c => { const o = await r.cmd(c); console.log(`RCON> ${c}\n${o.trim()}`); return o; };
  const names = ['FfaAnna', 'FfaBen', 'FfaCara']; const locs = ['en_us', 'zh_cn', 'en_us'];
  const bots = []; for (const [i, n] of names.entries()) { const b = bot(n, locs[i], 25881); bots.push(b); await b.ready; await sleep(4500); } await sleep(1500);
  for (const [i, n] of names.entries()) { await r.cmd(`clear ${n}`); await r.cmd(`give ${n} emerald ${i + 1}`); await r.cmd(`tp ${n} ${10 + i * 5} -60 15`); }
  console.log('STAGE setup done'); await sleep(1200); bots.forEach(b => console.log('before', b.tag, inv(b)));
  for (const b of bots) { b.chat('/regions game ffa join'); await sleep(400); }
  for (const b of bots) { b.chat('/regions game ffa ready'); await sleep(400); }
  await waitFor(async () => bots[0].log.some(m => /begins|has started|开始|Fight!/.test(m)), 40000); await sleep(1000);
  bots.forEach(b => console.log('in match', b.tag, inv(b)));
  await say('regions game ffa status');
  await say('damage FfaBen 30 minecraft:player_attack by FfaCara'); await sleep(2500);
  bots[1].chat('/regions game ffa join'); await sleep(800);
  await say('damage FfaAnna 30 minecraft:lava'); await sleep(4000);
  await say('regions game ffa status'); await say('regions game ffa result');
  await sleep(3000); bots.forEach(b => console.log('after', b.tag, inv(b)));
  await say('execute positioned 20 -60 20 run kill @e[type=minecraft:item,distance=..40]');
  bots.forEach(b => b.quit()); await sleep(800); process.exit(0);
})().catch(e => { console.error('FAIL', e); process.exit(1); });
