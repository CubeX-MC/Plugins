// Build-only headless protocol session for the Folia passenger/fare probe.
// Connects to the isolated Folia server (port 25566), waits for the probe's RWCART chat
// message, then sends the real use_entity interaction packet for that cart.
const path = require('path');
const fs = require('fs');
const crypto = require('crypto');
const output = path.resolve(__dirname, '../../build/protocol-probe');
const mc = require(path.join(output, 'node_modules/minecraft-protocol'));
const port = Number(process.env.RW_FOLIA_PORT || 25566);
const username = 'RWFolia' + crypto.randomBytes(3).toString('hex');
fs.writeFileSync(path.join(output, 'folia-identity.txt'), username + '\n');

const client = mc.createClient({
  host: '127.0.0.1',
  port,
  username,
  auth: 'offline',
  version: '26.1',
});

let interacted = false;
function tryInteract(packet) {
  if (interacted) return;
  const serialized = JSON.stringify(packet);
  const match = serialized.match(/RWCART\s+(\d+)\s+(-?[\d.]+)\s+(-?[\d.]+)\s+(-?[\d.]+)/);
  if (!match) return;
  interacted = true;
  const payload = {
    target: Number(match[1]),
    hand: 'main_hand',
    // The 26.1 use_entity schema sends the clicked position relative to the entity,
    // not the world coordinate: (0,0,0) means the entity center.
    location: { x: 0, y: 0.5, z: 0 },
    sneaking: false,
  };
  client.write('use_entity', payload);
  console.log(JSON.stringify({ event: 'interact', payload }));
  // Repeat after the player's region handoff has fully settled; Folia may drop an
  // interaction that arrives in the same tick as the teleport packet.
  setTimeout(() => {
    if (!client.ended) {
      client.write('use_entity', payload);
      console.log(JSON.stringify({ event: 'interact-repeat', payload }));
    }
  }, 300);
}

client.on('login', packet => {
  console.log(JSON.stringify({ event: 'login', username, entityId: packet.entityId }));
});
client.on('position', packet => {
  console.log(JSON.stringify({ event: 'position', x: packet.x, y: packet.y, z: packet.z, teleportId: packet.teleportId }));
  if (packet.teleportId !== undefined) client.write('teleport_confirm', { teleportId: packet.teleportId });
});
client.on('packet', (data, meta) => {
  if (meta && (meta.name === 'system_chat' || meta.name === 'player_chat' || meta.name === 'chat')) {
    console.log(JSON.stringify({ event: 'chat', packet: data }));
    tryInteract(data);
  }
});
client.on('error', error => {
  console.error(JSON.stringify({ event: 'error', message: error.message }));
  process.exitCode = 1;
});
client.on('end', reason => {
  client.ended = true;
  console.log(JSON.stringify({ event: 'end', reason }));
  process.exit();
});
process.on('SIGINT', () => client.end('Railway Folia player probe complete'));
const timeoutMs = Number(process.env.RW_PROBE_TIMEOUT_MS || 600000);
setTimeout(() => client.end('Railway Folia player probe timeout'), timeoutMs);
console.log(JSON.stringify({ event: 'connecting', username, port }));
