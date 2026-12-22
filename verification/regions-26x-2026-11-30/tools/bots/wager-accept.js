const { bot, sleep } = require('./lib');
(async () => { const B = bot('DuelBob', 'zh_cn', 25881); await B.ready; await sleep(1500);
  B.chat('/contract accept 1592a7fa'); await sleep(3000); B.chat('/contract info 1592a7fa'); await sleep(2500); B.quit(); await sleep(500); process.exit(0); })();
