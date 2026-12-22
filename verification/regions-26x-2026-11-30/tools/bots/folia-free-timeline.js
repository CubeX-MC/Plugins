const { Rcon, bot, sleep } = require('./lib');
(async () => {
  const r = new Rcon(25892, 'RegionsSmoke263');
  const A = bot('FunAmy', 'zh_cn', 25891); await A.ready; await sleep(3000);
  const view = () => { const s = A.entity.attributes['generic.scale'] || A.entity.attributes['minecraft:scale']; return `scale=${s ? s.value : '?'} effects=${JSON.stringify(Object.values(A.entity.effects || {}).map(e => e.id))}`; };
  const sample = async label => { for (let i = 0; i < 12; i++) { console.log(label, (i * 0.5).toFixed(1) + 's', view(), A.entity.position.floored()); await sleep(500); } };
  console.log('start', view(), A.entity.position.floored());
  for (const [label, pos] of [['IN ', '320 -60 120'], ['OUT', '380 -60 120'], ['IN2', '320 -60 120'], ['OUT2', '380 -60 120']]) {
    await r.cmd(`tp FunAmy ${pos}`); await sample(label);
    console.log(label, 'server:', (await r.cmd('regions inspect FunAmy')).replace(/\n/g, ' | '));
  }
  A.quit(); await sleep(500); process.exit(0);
})();
