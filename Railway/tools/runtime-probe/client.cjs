// Optional headless protocol session. No Microsoft credentials or existing user identity.
const path = require('path');
const fs = require('fs');
const crypto = require('crypto');
const output = path.resolve(__dirname, '../../build/protocol-probe');
const mc = require(path.join(output, 'node_modules/minecraft-protocol'));
const username = 'RWProbe' + crypto.randomBytes(3).toString('hex');
fs.writeFileSync(path.join(output, 'identity.txt'), username + '\n');
const client = mc.createClient({host: '127.0.0.1', port: 25565, username, auth: 'offline', version: '26.1'});
client.on('login', packet => console.log(JSON.stringify({event: 'login', username, entityId: packet.entityId})));
client.on('position', packet => {
  if (packet.teleportId !== undefined) client.write('teleport_confirm', {teleportId: packet.teleportId});
});
client.on('update_health', packet => {
  if (packet.health <= 0) client.write('client_command', {actionId: 'perform_respawn'});
});
client.on('kick_disconnect', reason => console.log(JSON.stringify({event: 'kick', reason})));
client.on('error', error => { console.error(error.message); process.exitCode = 1; });
client.on('end', reason => { console.log(JSON.stringify({event: 'end', reason})); process.exit(); });
process.on('SIGINT', () => client.end('Railway test complete'));
const timeoutMs = Number(process.env.RW_PROBE_TIMEOUT_MS || 180000);
if (!Number.isFinite(timeoutMs) || timeoutMs < 10000 || timeoutMs > 1800000) throw new Error('Invalid RW_PROBE_TIMEOUT_MS');
setTimeout(() => client.end('Railway test timeout'), timeoutMs);
console.log(JSON.stringify({event: 'connecting', username}));
