# Railway test-server probe

This optional Java plugin is a test fixture, not a release dependency. It is never packaged into Railway.
Use a stopped, backed-up Paper **26.1.2 / Java 25** test server with Railway, Vault and CMI already installed.
Do not install it on production. Console `/rwprobe` runs the matrix; `/rwprobe quick` skips physics and runs economy/cleanup/portals.

```powershell
.\Railway\tools\runtime-probe\build.ps1 -TestServer 'C:\path\to\test server'
# Compile against the frozen 2026-10-17 candidate copy when present (build/verification-2026-10-17);
# pass -RailwayJar <path> to select another candidate and -Deploy to copy the probe into a stopped server.
# With that server stopped, copy Railway/build/runtime-probe.jar to its plugins directory.
# Start the server, then run rwprobe in its console.
```

For unattended Paper runs the probe reads `plugins/RailwayRuntimeProbe/autorun.txt` 60 ticks after enable,
executes each non-comment line as a console command, waits for the running probe to finish between lines,
then writes `autorun-complete.txt` and stops the server normally. Example used for the 2026-10-17 evidence:

```text
rwprobesections
rwprobemodes auto
```

`rwprobemodes auto` waits up to 6000 ticks for a connected protocol client whose name matches
`RWProbe[0-9a-f]{6}`, so start the protocol client after the sections probe has written
`plugins/RailwayRuntimeProbe/sections-done.txt`. A 900-second watchdog stops the server even if a probe hangs.

The script expects `jdk-25.0.2`, the server's `libraries`, and `plugins/Vault_cmi.jar`.
The probe uses separate void worlds `railway_probe_20261007` and `railway_probe_dest_20261007`,
ephemeral `__rw_probe_*` line/stop entries, and three newly generated CMI user UUIDs.
It never changes an existing user's balance. It restores in-memory spacing/display/control/account settings,
removes its line/stop entries, zeros/removes the new CMI accounts, and releases its chunk tickets.
World files remain as test artifacts; the probe intentionally has no recursive deletion code.

Coverage:

- NMS position capability on the actual CraftMinecart handle.
- Kinematic/Reactive/Leashed × 1/4/32 cars × 0.8/1.6/3.0 spacing, 100 ticks at 0.4 blocks/tick.
- Four-car consists on two bends and ascending/descending track, 300 ticks, ±0.35 arc-spacing tolerance.
- Native Kinematic lead on straight and bend/slope track.
- Console `rwprobe speeds`: 48 four-car `TrainInstance.update` runs. Three modes × caps 0.2/0.4/1.2/3.0/8.0 × safe mode on/off over a 60-block approach, cap 8 with update periods 2/5, plus six 1000-block approaches that must actually reach 8 blocks/tick. Global strategy identity prevents normal empty local virtualization from ending the fixture early. Output: `speed-results.csv`; includes braking/spacing/cleanup, and requires zero stop error, spacing error under 0.35, no retained owned entities, and displacement no greater than cap × period plus the 0.25-block arrival snap tolerance. Delayed updates are distinct from real low TPS.
- The speed command then checks all ten `Rail.Shape` values × both directions × three modes (60 cases), one low-speed cart/one update against independent geometry. Output: `shape-results.csv`; this does not establish continuous high-speed complex-track behavior.
- Console `rwprobe bends` starts at the three bend/slope cases, then runs native-lead, economy, cleanup and portal cases against the current release jar.
- CMI owner/system routing and repeat-operation idempotency, with a UUID-scoped test payer surrogate.
- 100 alternating leash/model creation-cleanup cycles, including delayed callbacks.
- Whole-consist cross-world transfer for 1/4/32 cars and minecart/Happy Ghast models; a real zombie passenger verifies remount/cleanup.
- Console `rwprobeplayer <identity>` checks a newly connected `RWProbe` plus six hex digits only: denied permission, real mount confirmation, base fare once, repeat confirmation, interval increment, cross-world player remount without additional billing, and immediate dismount cleanup for minecart/Happy Ghast. Test funding and the starting balance are restored.
- Console `rwprobejourney <identity>` runs three-stop `TrainInstance.update` journeys for three modes × 1/4 cars, actual intermediate/terminal stopping and incremental fares, duplicate arrival rejection, actual section samples and ETA save/load equality. ETA uses a separate test data directory and the original estimator is restored.
- The journey command then registers a four-car distance-priced ride with the real service heartbeat, reloads while the player is moving, and checks the actual mileage/fare, mount/index/checkpoint/ticket owner release, and a second reload without additional billing.
- Console `rwprobeeta <identity>` records 32 real three-stop rides: eight at 0.2 blocks/tick, then 24 at 0.8. Both sections are saved and loaded after every ride, including pending changed-regime samples. The final posterior must be within 0.8 seconds of the measured regime mean. Output: `eta-results.csv`; the original estimator is restored.
- Console `rwprobefares` injects explicit declines and exceptions before/after actual CMI withdrawal, owner deposit and refund on two new accounts. It checks real balances, durable stages, duplicate transactions and a newly loaded journal. Unknown results block a new charge. It also registers/removes a delegating highest-priority Vault provider and checks Railway's service-event refresh. Output: `fare-faults-paper-26.1.2.csv`. Failures are injected by a test decorator; they are not evidence of spontaneous CMI failures or of graphical boarding.
- Console `rwprobemulti <A> <B> <C>` uses three newly connected probe identities on one Happy Ghast in a four-car Reactive train. A/B board at the first stop, A exits and C boards at the middle stop; final fares are 5/8/5. Live pricing is changed after C boards to verify frozen journey prices. B/C must remain mounted across a whole-consist world transfer. Funding, permissions, game modes, locations and the model's original multi-passenger setting are restored. Output: `multi-player-paper-26.1.2.csv`.
- Console `rwprobedispatch <identity>` runs local/global × three modes × 1/4 cars. It observes the actual production service heartbeat, virtual materialization/local requests, spawner, mount listener, navigation and incremental fares; the observer never calls `TrainInstance.update`. It also verifies two Railway chunk-ticket owners, wrong/first/final owner release, and preservation of another plugin ticket and admin force-loading. Output: `dispatch-paper-26.1.2.csv`. No actual simultaneous two-line collision stress is implied.
- Console `rwprobeloop <identity>` runs three modes with four cars for two complete rectangular circuits, three physical stops and four corners. Each of six arrivals adds exactly one interval fare (total 20); duplicate arrivals do not add fare or samples. Each line's three section keys must have exactly two complete samples; save/new-estimator load preserves ETA. Output: `loop-paper-26.1.2.csv`; independent estimator data is retained separately.
- For an actual low-TPS pass, record console `tick query`, set `tick rate 10`, run `rwprobejourney <identity>`, retain its CSV/log, then restore the recorded target (normally `tick rate 20`) and query again. This changes game tick scheduling rather than injecting controller delta; do not leave a test server throttled.
- Console `rwprobesections` covers `RW-R07` fine-grained recorded-route sections in `railway_probe_ror7_20261017`:
  two recorded lines on two separate straight tracks and two recorded lines on one shared track, four-car
  consists driven by the real production heartbeat/spawner. It checks that `LineService.sectionTrackKeys`
  emits per-block `track:<world>:x,y,z` keys (82 keys for an 81-block recorded line, no wildcard), that the
  stop/route tolerance is inclusive at squared error 4.0 (=2.0 blocks) and falls back to
  `track:<world>:*` beyond it, that two disjoint owners can hold sections in parallel while overlapping
  keys and wrong-owner releases are rejected, that record-less lines serialise the whole world via the
  wildcard (only one physical train at a time), and that on the shared track the second departure stays
  WAITING until the first consist clears the section. Output: `section-parallel-paper-26.1.2.csv` with
  actual displacements, section-key counts and conflict ticks.
- Console `rwprobemodes auto|<identity>` covers `RW-R05` continuous mode switching and repeated reloads in
  `railway_probe_ror5_20261017`: it persists a temporary two-stop distance-priced line (`base 2 + 0.5/block`),
  then loops global/local and kinematic/reactive/leashed through real `Metro.reloadRailway()` calls, with and
  without a connected protocol passenger. After every reload it checks the reload report, old train/cart
  removal, `BlockSectionManager` occupancy zero, Railway `PluginChunkTickets` owner/active zero (plus a
  physical chunk-ticket scan), entity zero, that a fresh train is dispatched, and that a mid-move passenger
  reload settles the distance increment exactly once with no duplicate charge over the next 100 ticks. It
  restores the original `config.yml`, `lines.yml` and `stops.yml` bytes and removes its temporary line/stops
  before finishing. Output: `mode-reload-paper-26.1.2.csv`; marker `modes-done.txt`.
  Control-mode switching uses the real `/rw line control <lineId> <mode>` command when it applies and records
  the source in the CSV, falling back to the equivalent manager API only if the command entry is unavailable.

Optional protocol client (test dependencies stay under ignored `Railway/build/`):

```powershell
npm --prefix Railway/build/protocol-probe install minecraft-protocol --ignore-scripts --no-audit --no-fund
node Railway/tools/runtime-probe/client.cjs
# Read Railway/build/protocol-probe/identity.txt and pass that exact new identity to the console command.
# Longer local dispatch/loop runs can use RW_PROBE_TIMEOUT_MS=900000 (10 seconds–30 minutes allowed).
# For simultaneous riders:
node Railway/tools/runtime-probe/multiclient.cjs
# Read multi-identities.txt and pass all three names to rwprobemulti before the client timeout.
```

Clients connect to localhost:25565 with protocol 26.1 and offline authentication, only on a test server already configured for offline mode. They never use Microsoft credentials or existing account identities. The default timeout is 180 seconds; the single-client script permits the explicit bounded override above. No server authentication setting is changed. These checks use real ServerPlayers, but mount requests/model click events are initiated by the server fixture; there is no graphical renderer or Bedrock client.

Player fixtures temporarily use Creative to avoid idle-client environmental damage and restore the original mode/location/balance afterwards. The journey world's newly loaded terrain can contain natural animals, item drops and falling sand: its final cleanup column counts all minecarts, Happy Ghasts and Railway-tagged entities, rather than treating natural terrain entities as train leaks. The full physics matrix retains its separate all-entity checks.

Results are written to `plugins/RailwayRuntimeProbe/results.csv`; the final `acceptance-failures` row must be zero.
Preserve the CSV, server log, tested Railway SHA-256, platform and Java versions together.
Stop the server and remove `RailwayRuntimeProbe.jar` after testing.

The 2026-10-17 Paper evidence for `rwprobesections` / `rwprobemodes` (frozen candidate
`A75E631B…0736`, Paper 26.1.2-53, Java 25) is stored with its manifest, CSVs, selected log and run scripts in
`Railway/docs/evidence/2026-10-17/`.

This does not certify graphical Java/Bedrock interaction, visual smoothness, all rail shapes/speeds,
or Folia. The standalone three-account payer surrogate exercises balances; connected-player checks are reported separately in `player-results.csv` and `journey-results.csv`.
