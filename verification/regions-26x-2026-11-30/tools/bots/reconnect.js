const { bot, inv, sleep } = require('./lib');
(async () => { const A = bot('DuelAlice', 'en_us', 25881), B = bot('DuelBob', 'zh_cn', 25881); await Promise.all([A.ready, B.ready]); await sleep(5000);
  console.log('after relog: A', inv(A), '| B', inv(B)); A.quit(); B.quit(); await sleep(800); process.exit(0); })();
