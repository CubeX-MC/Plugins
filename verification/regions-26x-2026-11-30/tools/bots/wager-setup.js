const { Rcon, bot, sleep } = require('./lib');
(async () => {
  const r = new Rcon(25882, 'RegionsSmoke263'); const say = async c => { const o = await r.cmd(c); console.log(`RCON> ${c}\n${o.trim()}`); return o; };
  const A = bot('DuelAlice', 'en_us', 25881); await A.ready; await sleep(4500); const B = bot('DuelBob', 'zh_cn', 25881); await B.ready; await sleep(4500); const C = bot('WagArb', 'en_us', 25881); await C.ready; await sleep(1500);
  for (const n of ['DuelAlice', 'DuelBob', 'WagArb']) await say(`cmi money set ${n} 1000`);
  A.chat('/contract wager DuelBob 100 1 WagArb DuelBet|bot duel bet'); await sleep(3000);
  const idLine = A.log.concat(B.log).find(m => /[0-9A-Z]{8,}|#\d+/.test(m)); console.log('ID LINE:', idLine);
  A.chat('/contract my'); await sleep(2500);
  await say('cmi money DuelAlice'); await say('cmi money DuelBob');
  A.quit(); B.quit(); C.quit(); await sleep(500); process.exit(0);
})();
