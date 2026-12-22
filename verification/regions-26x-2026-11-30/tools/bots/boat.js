const { Rcon, bot, inv, sleep, waitFor } = require('./lib');
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263'); const say = async c => { const o = await r.cmd(c); console.log(`RCON> ${c}\n${o.trim()}`); return o; };
  const b = bot('BoatBea', 'en_us', 25881); await b.ready; await sleep(1500);
  await r.cmd('clear BoatBea'); await r.cmd('give BoatBea prismarine_shard 2'); await say('tp BoatBea 5 -60 206'); await sleep(1500);
  b.chat('/regions game boat join'); await sleep(600);
  await say('summon minecraft:oak_boat 5 -60 206 {Tags:["rgboat"]}'); await sleep(500); await say('ride BoatBea mount @e[tag=rgboat,limit=1]'); await sleep(1500);
  b.chat('/regions game boat ready'); await sleep(3000);
  await say('regions game boat status'); console.log('in race', inv(b), 'vehicle', !!b.vehicle);
  b.chat('/regions game boat leave'); await sleep(3000);
  await say('regions game boat status'); await say('regions game boat result');
  await say('kill @e[tag=rgboat]'); await sleep(1500); console.log('after', inv(b));
  b.quit(); await sleep(600); process.exit(0);
})().catch(e => { console.error('FAIL', e); process.exit(1); });
