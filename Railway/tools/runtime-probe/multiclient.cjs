// Three new, offline-authenticated identities on the already offline localhost test server.
const path = require('path');
const fs = require('fs');
const crypto = require('crypto');
const output = path.resolve(__dirname, '../../build/protocol-probe');
const mc = require(path.join(output, 'node_modules/minecraft-protocol'));
const identities = Array.from({length: 3}, () => 'RWProbe' + crypto.randomBytes(3).toString('hex'));
fs.writeFileSync(path.join(output, 'multi-identities.txt'), identities.join(' ') + '\n');
const clients = identities.map(username => {
  const client = mc.createClient({host: '127.0.0.1', port: 25565, username, auth: 'offline', version: '26.1'});
  client.on('login', () => console.log(JSON.stringify({event: 'login', username})));
  client.on('position', packet => { if (packet.teleportId !== undefined) client.write('teleport_confirm', {teleportId: packet.teleportId}); });
  client.on('update_health', packet => { if (packet.health <= 0) client.write('client_command', {actionId: 'perform_respawn'}); });
  client.on('error', error => console.error(username + ': ' + error.message));
  client.on('end', reason => console.log(JSON.stringify({event: 'end', username, reason})));
  return client;
});
const close = () => clients.forEach(client => client.end('Railway test complete'));
process.on('SIGINT', close);
setTimeout(close, 180000);
