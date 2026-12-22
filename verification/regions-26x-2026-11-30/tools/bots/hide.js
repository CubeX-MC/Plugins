const { Rcon, bot, inv, sleep, waitFor } = require('./lib');
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263'); const say = async c => { const o = await r.cmd(c); console.log(`RCON> ${c}\n${o.trim()}`); return o; };
  const names = ['HidHal', 'HidHua', 'HidHex']; const bots = [];
  for (const [i, n] of names.entries()) { const b = bot(n, i === 1 ? 'zh_cn' : 'en_us', 25881); bots.push(b); await b.ready; await sleep(4500); }
  for (const [i, n] of names.entries()) { await r.cmd(`clear ${n}`); await r.cmd(`give ${n} amethyst_shard ${i + 1}`); await r.cmd(`tp ${n} ${220 + i * 6} -60 20`); }
  await sleep(1500); bots.forEach(b => console.log('before', b.tag, inv(b)));
  for (const b of bots) { b.chat('/regions game hide join'); await sleep(500); }
  for (const b of bots) { b.chat('/regions game hide ready'); await sleep(500); }
  await waitFor(async () => bots.some(b => b.inventory.items().some(i => i.name === 'wooden_sword')), 30000); await sleep(1500);
  bots.forEach(b => console.log('in round', b.tag, inv(b)));
  const seeker = bots.find(b => b.inventory.items().some(i => i.name === 'wooden_sword')); const hiders = bots.filter(b => b !== seeker);
  await say('regions game hide status');
  await say(`damage ${hiders[0].username} 1 minecraft:player_attack by ${seeker.username}`); await sleep(1000);
  console.log('hide phase hit (should not count yet?)'); await sleep(6000);
  await say(`damage ${hiders[0].username} 1 minecraft:player_attack by ${seeker.username}`); await sleep(1500);
  await say(`damage ${hiders[1].username} 1 minecraft:player_attack by ${seeker.username}`); await sleep(4000);
  await say('regions game hide status'); await say('regions game hide result');
  await sleep(2000); bots.forEach(b => console.log('after', b.tag, inv(b)));
  bots.forEach(b => b.quit()); await sleep(600); process.exit(0);
})().catch(e => { console.error('FAIL', e); process.exit(1); });
