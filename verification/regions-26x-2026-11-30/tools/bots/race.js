const { Rcon, bot, inv, sleep, waitFor } = require('./lib'); const { Vec3 } = require('vec3');
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263'); const say = async c => { const o = await r.cmd(c); console.log(`RCON> ${c}\n${o.trim()}`); return o; };
  const names = ['RunRia', 'RunRoy']; const bots = [];
  for (const [i, n] of names.entries()) { const b = bot(n, i ? 'zh_cn' : 'en_us', 25881); bots.push(b); await b.ready; await sleep(4500); }
  for (const [i, n] of names.entries()) { await r.cmd(`clear ${n}`); await r.cmd(`give ${n} lapis_lazuli ${i + 1}`); await r.cmd(`tp ${n} ${4 + i} -60 ${105 + i} -90 0`); }
  await sleep(1500); bots.forEach(b => console.log('before', b.tag, inv(b)));
  for (const b of bots) { b.chat('/regions game race join'); await sleep(500); }
  await say('regions game race status');
  for (const b of bots) { b.chat('/regions game race ready'); await sleep(500); }
  const started = await waitFor(async () => bots[0].log.some(m => /start|开始|Go|出发/i.test(m) && !/sign|报名/.test(m)), 30000);
  await sleep(1500); bots.forEach(b => console.log('in race', b.tag, inv(b), b.entity.position.floored()));
  const walk = async (b, x) => { await b.lookAt(new Vec3(x, b.entity.position.y + 1.6, 106.5), true); b.setControlState('sprint', true); b.setControlState('forward', true);
    await waitFor(async () => b.entity.position.x >= x, 40000, 100); b.clearControlStates(); };
  const runA = walk(bots[0], 80); await sleep(3000); const runB = walk(bots[1], 80); await Promise.all([runA, runB]);
  await sleep(4000); await say('regions game race status'); await say('regions game race result');
  await sleep(2000); bots.forEach(b => console.log('after', b.tag, inv(b), b.entity.position.floored()));
  bots.forEach(b => b.quit()); await sleep(600); process.exit(0);
})().catch(e => { console.error('FAIL', e); process.exit(1); });
