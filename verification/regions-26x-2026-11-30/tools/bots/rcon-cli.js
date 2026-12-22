const { Rcon } = require('./lib');
(async () => { const [port, ...cmds] = process.argv.slice(2); const r = new Rcon(+port, 'RegionsSmoke263'); await r.connect();
  for (const c of cmds) { console.log('> ' + c); console.log((await r.cmd(c)).trim()); } process.exit(0); })().catch(e => { console.error('RCON FAIL', e.message); process.exit(1); });
