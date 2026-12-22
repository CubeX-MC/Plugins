const { Rcon, bot, sleep } = require('./lib');
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263'); const say = async c => { const o = await r.cmd(c); console.log(`RCON> ${c}\n${o.trim()}`); return o; };
  const A = bot('FunAmy', 'zh_cn', 25881); await A.ready; await sleep(4500); const B = bot('FunBo', 'en_us', 25881); await B.ready; await sleep(1500);
  await say('effect clear FunAmy'); await say('attribute FunAmy minecraft:scale get');
  await say('tp FunAmy 320 -60 120'); await say('tp FunBo 321 -60 120'); await sleep(2500);
  await say('attribute FunAmy minecraft:scale get'); await say('data get entity FunAmy active_effects');
  await say('damage FunAmy 2 minecraft:player_attack by FunBo'); await sleep(500); console.log('A health in zone after PvP attempt:', A.health);
  await say('regions inspect FunAmy');
  await say('tp FunAmy 380 -60 120'); await sleep(2500);
  await say('attribute FunAmy minecraft:scale get'); await say('data get entity FunAmy active_effects');
  await say('regions inspect FunAmy');
  A.quit(); B.quit(); await sleep(600); process.exit(0);
})().catch(e => { console.error('FAIL', e); process.exit(1); });
