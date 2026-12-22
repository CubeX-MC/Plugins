# Railway Paper runtime evidence (2026-10-17)

Candidate under test: **`A75E631B48E9F6DDD1867C064532C1D9163B4A772597F4DA3D693BCB96BA0736`**
(frozen at `Railway/build/verification-2026-10-17/railway-0.4.0.jar`; the Lead rebuilt the working tree
afterwards, so later `build/libs` jars are *not* covered by these files.)

Platform: user-supplied Paper `26.1.2-53-main@39a1aa5` / Java `25.0.2+10-69` test server,
offline mode, port 25565, Vault `1.7.3-CMI`, CMI `9.8.7.5`; headless `minecraft-protocol` 26.1 client.

This directory closes the remaining Paper items of `RW-R07` (fine-grained recorded-route section
parallelism) and `RW-R05` (continuous local/global and kinematic/reactive/leashed switching with repeated
real reloads).

Files:

- [Manifest](manifest.txt): candidate/probe SHA-256, platform, exact scenarios, measured values, restore
  hashes, limitations and reproduction steps.
- [Sections CSV](section-parallel-paper-26.1.2.csv): `rwprobesections` - recorded-route per-block keys,
  2.0-block tolerance/fallback boundary, owner-scoped reservations, and two real four-car services in
  parallel / shared-track conflict / record-less wildcard serialisation. Ends with `acceptance-failures=0`.
- [Mode reload CSV](mode-reload-paper-26.1.2.csv): `rwprobemodes auto` - six real `Metro.reloadRailway()`
  calls alternating global/local and kinematic/reactive/leashed, once with a connected passenger per
  passenger leg. Every row records pre-reload occupancy/tickets/entities and post-reload zero values,
  the rebuilt engine class, fare increment and duplicate-charge check. Ends with `acceptance-failures=0`.
- [Selected log](paper-selected.log): platform/plugin lines plus every `Railway`/probe line from the run
  (87 lines); [full log](paper-run4-full.log) and [client log](protocol-client-run4.log) are retained too.
- [Run script](run-paper-probe.ps1) / [restore script](restore-paper-probe.ps1): the exact unattended
  Paper start, protocol-client coordination, normal shutdown and restore steps.
- Probe self-stop markers: `autorun.txt`, `autorun-complete.txt`, `sections-done.txt`, `modes-done.txt`.

The `folia-rejection-manifest.txt` / `folia-rejection-selected.log` files in this directory belong to the
Lead's separate `RW-R01` Folia gate check on a **later, different** candidate; they are not part of this
verification's pass/fail result.

Limits: no graphical Java/Bedrock client and no map provider; routes are programmatic 1-block samples on a
temporary void-world track (same format as recorder output) rather than a player-driven recording; vehicle
display models were plain minecarts. See `manifest.txt` for the full list. The test server was restored to
its pre-run Railway data (byte-identical) with the candidate jar retained and the probe removed.

## Folia lifecycle smoke (2026-10-17, RW-R01 S7 partial)

The `folia-lifecycle-*` files are a separate build-only run on the isolated Folia 26.1.2-8 server:

- [Manifest](folia-lifecycle-manifest.txt): patched-candidate/probe SHA-256, server/JDK, scenario, scope limits.
- [CSV](folia-lifecycle-26.1.2.csv): 15 checks, `acceptance-failures=0`. A patched copy of the candidate
  (release descriptor untouched) pointed its main class at a build-only `Metro` gate subclass, enabling the
  real Railway lifecycle on Folia: plugin enabled, `/rw help` dispatched, a disposable service line was
  created (no rails, so spawn fails gracefully), the real global heartbeat ran, and three `/rw reload`
  round-trips alternating `service.mode` global/local rebuilt the service. Zero forbidden Folia
  ownership/thread log matches and a normal shutdown.
- [Selected log](folia-lifecycle-selected.log): platform/plugin/probe lines only.

This is **not** F1–F14 acceptance: no train ticks with rails/passengers/fares, no models, portal, chunk-ticket
cleanup, 32-car/low-TPS runs or B4 disable/restart test, and no Vault/CMI on the isolated Folia server.
`folia-supported` in the release descriptor remains `false`.

## Folia real-train smoke (2026-10-17, RW-R01 S7 partial)

- [Manifest](folia-train-manifest.txt) / [CSV](folia-train-26.1.2.csv) / [Selected log](folia-train-selected.log).
- 21 probe checks, `acceptance-failures=0`: the probe sets `service.mode=global`, builds a 61-block straight
  rail in already-loaded spawn chunks, creates two real stops/line (2 cars, 0.4 blocks/tick, 5 s headway),
  and lets the real `TrainSpawner`/global heartbeat spawn a physical two-car train. Region-thread samples
  saw 2 tagged carts and a 12.0-block displacement across 30 ticks (matches 0.4 blocks/tick); after
  `stopService` the tagged carts were 0; three more real `/rw reload` round-trips rebuilt the service; the
  forbidden ownership/thread scan stayed at 0 and the server shut down normally.
- Limits: one straight track, one two-car global-mode consist, no passengers/fares (no Vault/CMI), no
  models/leashes, no portal, no 1/4/32-car matrix, no low TPS. This is still a slice, not F1–F14.

## Folia release-jar enable smoke (2026-10-17, RW-R01 S7 final, round 44)

- [Manifest](folia-release-enable-manifest.txt) / [CSV](folia-release-enable-26.1.2.csv) /
  [Selected log](folia-release-enable-selected.log).
- The **unpatched release jar** (`folia-supported: true`, main `Metro`, sha256
  `4DF39817D6279E08DC3BCDC91657EE8AB3E9B460517D5A8D7E5812556922D982`) was installed on isolated
  Folia 26.1.2-8: log shows `Enabling Railway v0.4.0` -> `Railway has been enabled!` with no
  rejection, and all 13 probe checks PASS, including a real 2-car physical train (tagged carts=2,
  movement 11.6 blocks) and the intentional phase-1 dirty shutdown for the B4 restart pair.
- Regression: `:Railway:build :Railway:jarGate` green, 115 classes / 730 tests, 0
  failures/errors/skips; `plugin.yml` inside the release jar contains `folia-supported: true`.
- Limits: this is the enable/physical-train smoke on the release jar; the full matrix is the 32
  evidence rounds above. Nothing was committed or pushed.

## Folia full-chain Vault bank fare routing (2026-10-17, RW-R01 F5 slice, round 43)

- [Manifest](folia-player-bank-full-manifest.txt) / [CSV](folia-player-bank-full-26.1.2.csv) /
  [Client log](folia-player-bank-full-client.log) / [Selected log](folia-player-bank-full-selected.log).
- 49 rows, `acceptance-failures=0`, 0 forbidden. With a bank-capable build-only provider and
  `economy.account: bank:railway_fares` (created + `/rw reload`), a real player ran the full fare
  chain (base 5.0 + two intervals = 9.0; frozen flat-100 ignored; no second charge) and the
  configured bank received the **full 9.0** (`player-bank-credited` PASS); declined-withdrawal
  rollback still blocks the second boarding (100.0).
- Limits: build-only provider (real CMI cannot do Vault banks), no bank-withdraw path. Release stays
  `folia-supported: false`.

## Folia 100 entity-model spawn/run/cleanup cycles (2026-10-17, RW-R01 F6/F13 slice, round 42)

- [Manifest](folia-cycle-100-models-manifest.txt) / [CSV](folia-cycle-100-models-26.1.2.csv) /
  [Selected log](folia-cycle-100-models-selected.log).
- 208 rows, `acceptance-failures=0`, 0 forbidden. Real 2-car service with entity models enabled ran
  100 start/run/stop cycles: each running sample saw `tagged carts=2` + **6 model entities**, and
  every one of the 100 cleanup samples saw `tagged carts=0 model entities=0` with all ticket
  counters zero. Final `cycle-all-completed=100/100`, shutdown "Dropping 0".
- Limits: visual ALLAY model entities, no passengers in the loop. Release stays
  `folia-supported: false`.

## Folia 32-car cross-world portal round trip (2026-10-17, RW-R01 F9 slice, round 41)

- [Manifest](folia-portal-crossworld-32car-manifest.txt) /
  [CSV](folia-portal-crossworld-32car-26.1.2.csv) /
  [Client log](folia-portal-crossworld-32car-client.log) / [Selected log](folia-portal-crossworld-32car-selected.log).
- 34 rows, `acceptance-failures=0`, 0 forbidden. A 32-car train + passenger takes the full
  round trip overworld -> nether -> overworld through two portals; the player is still riding after
  both handoffs (x≈30.5 after return), paid 5.0 (no duplicate base fare), and 864 third-party
  VehicleMove events were all on region scheduler threads.
- Limits: one line/32-car/one passenger/two portals, no longer portal chains. Release stays
  `folia-supported: false`.

## Folia entity-model third-party spawn listener thread (2026-10-17, RW-R01 F14 slice, round 40)

- [Manifest](folia-matrix-model-event-manifest.txt) / [CSV](folia-matrix-model-event-26.1.2.csv) /
  [Selected log](folia-matrix-model-event-selected.log).
- 68 rows, `acceptance-failures=0`, 0 forbidden. During the existing 7-case matrix (including
  REACTIVE_MODEL 2) a third-party `EntitySpawnEvent` listener recorded **6 ALLAY model spawns, all on
  `Folia Region Scheduler Thread #0`** (not the Server thread); model-spawn and cleanup checks PASS.
- Limits: one listener type; no custom model event exists to assert, removal path only via existing
  cleanup checks. Release stays `folia-supported: false`.

## Folia local->global->local mode switch matrix (2026-10-17, RW-R01 F11 slice, round 39)

- [Manifest](folia-modeswitch-manifest.txt) / [CSV](folia-modeswitch-26.1.2.csv) /
  [Selected log](folia-modeswitch-selected.log).
- 18 rows, `acceptance-failures=0`, 0 forbidden. Same real service switched local -> global ->
  local through real `/rw reload`: local has 0 tagged/0 active carts; global spawns a real 2-car
  train (tagged=2, active=1); `stopService` retires it (tagged=0, ticket refs 0); switching back to
  local has 0 tagged/0 active and all ticket counters zero (no orphans); forbidden scan clean.
- Limits: local phase has no player demand (virtual pool only), one line/2-car train, no 10x
  repeated switching. Release stays `folia-supported: false`.

## Folia 100 spawn/run/cleanup cycles (2026-10-17, RW-R01 F13 slice, round 37)

- [Manifest](folia-cycle-100-manifest.txt) / [CSV](folia-cycle-100-26.1.2.csv) /
  [Selected log](folia-cycle-100-selected.log).
- 208 rows, `acceptance-failures=0`, 0 forbidden. Real 2-car global service cycled 100 times
  through startService -> 2 tagged carts -> run -> stopService -> 80-tick sampling. Every cycle:
  `running tagged carts=2`, `cleanup tagged carts=0 tickets=owners=0 references=0 active=0
  pending=0`; final `cycle-all-completed=100/100`, shutdown "Dropping 0".
- Limits: base cycle only (no passenger/model variants). Release stays `folia-supported: false`.

## Folia portal-run third-party VehicleMove listener thread (2026-10-17, RW-R01 F14 slice, round 38)

- [Manifest](folia-player-portal-f14-move-manifest.txt) /
  [CSV](folia-player-portal-f14-move-26.1.2.csv) /
  [Client log](folia-player-portal-f14-move-client.log) / [Selected log](folia-player-portal-f14-move-selected.log).
- 36 rows, `acceptance-failures=0`, 0 forbidden. A third-party `VehicleMoveEvent` listener recorded
  **100 events during the real-player portal run, all on `Folia Region Scheduler Thread #0`** (not
  the Server thread); riding/balance checks still PASS.
- Limits: one listener type during one portal run; no entity-model listener assertion. Release
  stays `folia-supported: false`.

## Folia cross-world portal round trip (2026-10-17, RW-R01 F9 slice, round 36)

- [Manifest](folia-portal-roundtrip-manifest.txt) / [CSV](folia-portal-roundtrip-26.1.2.csv) /
  [Client log](folia-portal-roundtrip-client.log) / [Selected log](folia-portal-roundtrip-selected.log).
- 31 rows, `acceptance-failures=0`, 0 forbidden. A second portal at the nether return trigger
  (x=140) points back to the overworld source-rail middle; a real player on a 2-car train takes the
  full round trip overworld -> nether -> overworld, still riding both times. Fare stays in the
  expected range: base 5.0 charged once + one interval 2.0 (paid 7.0, final 93.0), no duplicate base
  fare. The first attempt placed the return destination too near the rail end and the production
  geometry check correctly fail-closed (player dismounted); moving it to the rail middle fixed it.
- Limits: one line/2-car/one passenger/two portals; no portal chains or 32-car cross-world
  combination. Release stays `folia-supported: false`.

## Folia F7 region-boundary boarding fallback (2026-10-17, RW-R01 F7 slice, round 35)

- [Manifest](folia-f7-fallback-manifest.txt) / [CSV](folia-f7-fallback-26.1.2.csv) /
  [Client log](folia-f7-fallback-client.log) / [Selected log](folia-f7-fallback-selected.log).
- 18 rows, `acceptance-failures=0`, 0 forbidden. Production change: `/rw board` fallback (player
  region thread captures permission/balance/ticket transaction, train thread mounts + charges +
  registers; the normal VehicleEnter confirmation transaction is suppressed for this path; every
  failure sends an explicit message). The normal click is intentionally skipped to simulate Folia
  dropping a cross-region interaction: `/rw board` deterministically boards the waiting train and
  charges 5.0 once (balance 95.0); after `stopService`, a second call with no train explicitly
  replies "No stopped service train is within 16 blocks..." (client chat) and does not board.
- Regression: full build + jarGate green, 115 classes / 730 tests, 0 failures/errors/skips; new
  release jar sha256 `623544103A1F2687A159B1E377A590C1223654D8BDAB294E90A893573C17380D`.
  Release stays `folia-supported: false`.

## Folia cross-world portal transfer (2026-10-17, RW-R01 F9 slice, round 34)

- [Manifest](folia-portal-crossworld-manifest.txt) / [CSV](folia-portal-crossworld-26.1.2.csv) /
  [Client log](folia-portal-crossworld-client.log) / [Selected log](folia-portal-crossworld-selected.log).
- 25 rows, `acceptance-failures=0`, 0 forbidden. Source rail/portal entrance in the overworld; the
  destination is a rail band in the **nether** (`validation_nether`). A real player boards (5.0 fare),
  the 2-car train triggers the portal, and the production Folia async handoff teleports the whole
  consist + passenger across worlds: the player is still riding in `validation_nether`
  (distSq≈23), balance stays 95.0 (no duplicate charge), cross-world assertion PASS.
- Limits: one direction, 2-car train, one passenger; no return portal/chains, no 32-car
  cross-world; the decline phase is skipped in this mode. Release stays `folia-supported: false`.

## Folia Vault bank fare routing with a bank-capable provider (2026-10-17, RW-R01 F5 slice, round 33)

- [Manifest](folia-player-bank-manifest.txt) / [CSV](folia-player-bank-26.1.2.csv) /
  [Client log](folia-player-bank-client.log) / [Selected log](folia-player-bank-selected.log).
- 23 rows, `acceptance-failures=0`, 0 forbidden. The CMI build lacks Vault banks
  (`hasBankSupport=false`), so the build-only in-memory provider was extended with bank support
  (`hasBankSupport=true`, createBank/bankBalance/bankDeposit); Railway configured with
  `economy.account: bank:railway_fares` and reloaded. A real player's base fare 5.0 was withdrawn
  (100->95) and deposited into that bank (`bankBalance=5.0`, `player-cmi-bank-routed` PASS), no
  second charge, 0 forbidden.
- Limits: build-only provider (real CMI still cannot do Vault banks); base fare deposit only (no
  interval totals/withdraw). Release stays `folia-supported: false`.

## Folia local-mode demand-driven materialization + fare chain (2026-10-17, RW-R01 F4/F5 slice, round 32)

- [Manifest](folia-player-local-manifest.txt) / [CSV](folia-player-local-26.1.2.csv) /
  [Client log](folia-player-local-client.log) / [Selected log](folia-player-local-selected.log).
- 60 rows, `acceptance-failures=0`, 0 forbidden. `service.mode=local`: no physical carts before
  demand; after a real protocol player is placed near stop A (probe refreshes the Folia
  `PlayerPositionCache` on the player's region thread because the headless client emits no movement
  packets), the production `LocalDispatchStrategy` materializes a virtual train (2 tagged carts,
  active=1) in the player's region. The normal fare chain then passes (base 5.0, two intervals
  -> 91, frozen flat-100 ignored, no second charge) and the declined-withdrawal second boarding is
  blocked (100.0); the decline phase recreates demand.
- Limits: only the cache snapshot refresh is simulated (real players update it via move/teleport);
  one player/2-car train/one line. Release stays `folia-supported: false`.

## Folia 10x real /rw reload against a live service (2026-10-17, RW-R01 F10 slice, round 31)

- [Manifest](folia-reload10-manifest.txt) / [CSV](folia-reload10-26.1.2.csv) /
  [Selected log](folia-reload10-selected.log).
- 38 rows, `acceptance-failures=0`, 0 forbidden. With a real 2-car global service live, the probe
  executes 10 real `/rw reload` commands alternating `service.mode` global/local; each round the
  dispatch is accepted, the service object is rebuilt 160 ticks later, and the forbidden-thread scan
  is clean. All 10 rounds passed, final forbidden scan PASS, shutdown "Dropping 0".
- Limits: one 2-car service, no passenger journeys/ticket settlement during reloads, not a 100x
  stress and no provider/config-change injection. Release stays `folia-supported: false`.

## Folia 20x spawn/run/cleanup cycles (2026-10-17, RW-R01 F13 slice, round 29)

- [Manifest](folia-cycle-20-manifest.txt) / [CSV](folia-cycle-20-26.1.2.csv) /
  [Selected log](folia-cycle-20-selected.log).
- 48 rows, `acceptance-failures=0`, 0 forbidden. One boot: real 2-car global service cycles 20 times
  through `startService` -> 2 tagged carts -> run -> `stopService` -> 80-tick wait. Every cycle
  reported `running tagged carts=2` and `cleanup tagged carts=0 tickets=owners=0 references=0
  active=0 pending=0`; final `cycle-all-completed=20/20`, shutdown "Dropping 0".
- Limits: 20 cycles (F13 target is 100), 2-car trains without passengers, no
  entity-model/leash variants, no injected late-callback revival. F13 stays partial; release stays
  `folia-supported: false`.

## Folia 32-car portal transfer (2026-10-17, RW-R01 F9/F3 slice, round 28)

- [Manifest](folia-portal-32car-manifest.txt) / [CSV](folia-portal-32car-26.1.2.csv) /
  [Client log](folia-portal-32car-client.log) / [Selected log](folia-portal-32car-selected.log).
- 32 checks, `acceptance-failures=0`, 0 forbidden. A dedicated one-region 32-car source fixture
  (rail 0..120, stops at 100.5/120.5, CRYING_OBSIDIAN trigger at x=110) and a destination band
  extended to 1140..1260 (all chunks pre-loaded/held): a real protocol player boarded, the 32-car
  train crossed the trigger and the production `VehicleListener` path ran the Folia async portal
  handoff, teleporting the whole consist + passenger to the destination band. The player is still
  riding at the destination (portal-state riding=true, distSq≈77.4), balance stayed 95.0 (no
  duplicate fare), `stopService` ejected the player, and the declined-withdrawal rollback still
  blocked a second boarding (100.0).
- Limits: same-world cross-region, one direction, one passenger; the probe does not re-count 32
  tagged carts at the destination (relies on the player riding + the production handoff completing
  all entity teleports). Release stays `folia-supported: false`.

## Folia passenger fare flow under measured low TPS (2026-10-17, RW-R01 F5/F12 slice, round 27)

- [Manifest](folia-player-lowtps-manifest.txt) / [CSV](folia-player-lowtps-26.1.2.csv) /
  [Client log](folia-player-lowtps-client.log) / [Selected log](folia-player-lowtps-selected.log).
- 45 checks, `acceptance-failures=0`, 0 forbidden. The Folia JVM was pinned to one CPU with two busy
  loops on that CPU; Folia's `Bukkit.getTPS()` is only callable on a region thread, so the probe
  samples it during the boarding check on the player's region: **9.21 TPS** recorded
  (`player-low-tps-observed` PASS). The entire real-player fare chain then passed while throttled:
  base 5.0 (100 -> 95), B interval +2.0 (93), mid-ride flat-100 ignored by the frozen snapshot,
  C +2.0 (91, total 9.0), no second charge on stop, and declined-withdrawal rollback (100.0).
- Limits: CPU contention, not a production overload model; one player/one 2-car train; no combined
  32-car + low-TPS run. Release stays `folia-supported: false`.

## Folia third-party listener thread + listener-side Railway API (2026-10-17, RW-R01 F14 slice, round 26)

- [Manifest](folia-player-f14-listener-manifest.txt) /
  [CSV](folia-player-f14-listener-26.1.2.csv) / [Client log](folia-player-f14-listener-client.log) /
  [Selected log](folia-player-f14-listener-selected.log).
- 45 checks, `acceptance-failures=0`, 0 forbidden. Real-player interval scenario: third-party
  VehicleEnter / MetroTrainDeparture / 5x MetroTrainArrival listeners all ran on
  `Folia Region Scheduler Thread #1`; the departure listener additionally called the Railway
  read-only API `lineServiceManager.getService(lineId)` from inside the Folia event callback and it
  succeeded with no exception (`departureListenerApiOk=true`). Same run re-passed the fare chain and
  declined-withdrawal rollback.
- `TrainEnterStopEvent`/`TrainExitStopEvent` are fired only by the non-service cart move path in this
  codebase; they were not exercised by the service-train fixture and are recorded as INFO only.
- Limits: event threads only, not a full F14 matrix: no portal/entity-model/custom events, no
  multi-listener ordering or heavy listener side effects. Release stays `folia-supported: false`.

## Folia + real CMI economy: line-owner fare routing (2026-10-17, RW-R01 F5/CMI slice, round 25)

- [Manifest](folia-player-cmi-owner-manifest.txt) /
  [CSV](folia-player-cmi-owner-26.1.2.csv) / [Client log](folia-player-cmi-owner-client.log) /
  [Selected log](folia-player-cmi-owner-selected.log).
- 22 checks, `acceptance-failures=0`, 0 forbidden. Real CMI 9.8.7.5 + CMILib + Vault 1.7.3-CMI on
  isolated Folia (CMI economy enabled; `/rw reload` makes Railway resolve Vault: log shows
  `Vault economy integration enabled`). With the INTERVAL line owner set to a fresh UUID, a real
  protocol player boarded via a real `use_entity` right-click; Railway withdrew 5.0 through
  Vault -> CMI (200.0 -> 195.0) and paid the same 5.0 into the owner's CMI account — the probe read
  `economy.getBalance(offlinePlayer(ownerUuid))` = **5.0**. `stopService` ejected the player with
  player balance 195.0 (no second charge). The probe now keeps the headless player
  CREATIVE/invulnerable (an earlier attempt was killed by a zombie before boarding).
- Limits: this CMI build's Vault provider reports `hasBankSupport=false`, so `economy.account:
  bank:` routing is unavailable and the server-account route is NOT covered; owner payout is
  covered via an offline UUID account. CMI mode runs base fare only. Release stays
  `folia-supported: false`.

## Folia + real CMI economy provider boarding (2026-10-17, RW-R01 F5/CMI slice, round 24)

- [Manifest](folia-player-cmi-manifest.txt) / [CSV](folia-player-cmi-26.1.2.csv) /
  [Client log](folia-player-cmi-client.log) / [Selected log](folia-player-cmi-selected.log).
- 19 checks, `acceptance-failures=0`, 0 forbidden. The isolated Folia server ran the real
  CMI 9.8.7.5 + CMILib + Vault 1.7.3-CMI stack (CMI economy enabled in its config; log shows
  `[Vault][Economy] CMI Economy hooked`). Railway enables before CMI, so the probe sends a real
  `/rw reload` after the player joins; the log then shows `Vault economy integration enabled`.
  A real protocol player boarded via a real `use_entity` right-click and Railway's production
  ticket path charged through Vault -> CMI: 200.0 -> 195.0 (delta 5.0); `stopService` ejected the
  player with 195.0 unchanged (no second charge).
- Limits: CMI is unowned (`economy.account` empty), so the charged fare is destroyed by design and
  the log says so; owner payout/Vault bank routing (`name:`/`bank:`) is NOT covered yet. CMI mode
  runs base fare only (interval/frozen/declined phases skipped). Release stays
  `folia-supported: false`.

## Folia portal transfer matrix: 1-car and 4-car (2026-10-17, RW-R01 F9 partial, round 23)

- [Manifest](folia-portal-matrix-manifest.txt) / [1-car CSV](folia-portal-1car-26.1.2.csv) /
  [4-car CSV](folia-portal-4car-26.1.2.csv).
- The player portal probe is parameterised by car count. Same real source/destination fixture and
  real player: both the 1-car and 4-car runs triggered the Folia async portal handoff through the
  production `VehicleListener` path, transferred the whole consist + passenger from x≈24 to the
  x≈1200 destination band (client position jump, still riding), kept balance at 95.0 (no duplicate
  fare), ejected on `stopService`, and passed the declined-withdrawal rollback. Each run: 31 checks,
  `acceptance-failures=0`, 0 forbidden lines. Together with the round-20 run this covers 1/2/4 cars.
- Limits: no 32-car portal (needs a large-consist source fixture), no cross-world, no
  bidirectional/portal chain, no CMI routing. F9 stays partial; release stays
  `folia-supported: false`.

## Folia third-party event threads: boarding/departure/arrival (2026-10-17, RW-R01 F14 partial, round 22)

- [Manifest](folia-player-f14-events-manifest.txt) /
  [CSV](folia-player-f14-events-26.1.2.csv) / [Client log](folia-player-f14-events-client.log) /
  [Selected log](folia-player-f14-events-selected.log).
- 41 checks, `acceptance-failures=0`, 0 forbidden. In the real-player interval scenario, third-party
  listeners recorded: `VehicleEnterEvent` (real use_entity boarding) on
  `Folia Region Scheduler Thread #1`, `MetroTrainDepartureEvent` on the same region thread, and 5
  `MetroTrainArrivalEvent` deliveries (B/C ENTERING/DOCKED) also on the region thread — none on
  "Server thread". The fare chain (base 5.0 -> interval +2.0 -> frozen flat 100 ignored -> +2.0,
  total 9.0), no second charge and declined-withdrawal rollback all re-passed in the same run.
- Limits: only three event types on one straight-track scenario; no portal/entity-model/custom event
  thread assertions or listener-side-effect stress. F14 stays partial; release stays
  `folia-supported: false`.

## Folia 32-car service under measured low TPS (2026-10-17, RW-R01 F3/F12 partial, round 21)

- [Manifest](folia-large-32car-lowtps-manifest.txt) /
  [CSV](folia-large-32car-lowtps-26.1.2.csv) / [Selected log](folia-large-32car-lowtps-selected.log).
- 16 checks, `acceptance-failures=0`, 0 forbidden. A one-region rail (0..120) carries a real 32-car
  global service; the Folia JVM was pinned to one CPU with two busy loops on that CPU. The probe's
  `Bukkit.getTPS()` recorded 18.04 before and **11.64 during** the run (real measured delta), with 32
  tagged carts alive and cleanup to 0 on `stopService`. The build has no `/tick` command
  (lookup=absent, `tick rate 8` dispatch=false), so this CPU-starvation method was used instead.
- Limits: TPS ~11.6 rather than exactly 10, CPU contention (not a production overload model), no
  passengers/billing in this run (fare/no-duplicate billing is covered by the separate player fare
  evidence). Release stays `folia-supported: false`.

## Folia cross-region portal transfer (2026-10-17, RW-R01 F9 partial, round 20)

- [Manifest](folia-portal-manifest.txt) / [CSV](folia-portal-26.1.2.csv) /
  [Client log](folia-portal-client.log) / [Selected log](folia-portal-selected.log).
- 31 checks, `acceptance-failures=0`, 0 forbidden. A real protocol player boarded a 2-car service;
  the lead cart crossed a CRYING_OBSIDIAN trigger block, so the production
  `VehicleListener.handleServiceTrainMove` path ran the Folia async portal handoff: destination
  geometry/reservation in the destination region (x1200,z1200 band), per-entity `teleportAsync` on
  each owner thread, completion on the train thread. The client log shows the position jump
  24.5,100.06,16.5 -> 1200.5,100.06,1200.5 and the player still riding; server-side riding=true,
  distSq to target 36.0, balance stayed 95.0 (no duplicate fare); `stopService` ejected the player,
  and the later declined-withdrawal scenario still blocked a second boarding with balance 100.0.
- Also observed fail-closed semantics: with a too-short destination rail the async plan was rejected
  and the whole train retired as a unit without duplicate billing (not counted as pass evidence).
- Limits: one 2-car train/passenger, same-world cross-region portal, one direction; not the F9
  1/4/32-car matrix, no cross-world, no portal chain, no CMI routing. Release stays
  `folia-supported: false`.

## Folia 12-car global service (2026-10-17, RW-R01 F3/F12 partial, round 19)

- [Manifest](folia-large-12car-manifest.txt) / [CSV](folia-large-12car-26.1.2.csv) /
  [Selected log](folia-large-12car-selected.log).
- 13 checks, `acceptance-failures=0`. After the probe force-loads/holds every chunk of a 180-block
  rail band, a real 12-car global service spawns (12 tagged carts, 1 active train), stays alive
  through departure/terminal wait, and cleans up to 0 tagged carts on `stopService`; 0 forbidden
  lines, shutdown "Dropping 0". The earlier 8/12/32-car rejections were a loaded-chunk issue in the
  spawner's connected-rail walk, not a production 12-car failure.
- Limits: 12 cars (not 32), and this Folia build has no `/tick rate`, so the low-TPS half of F12 is
  not covered. Release stays `folia-supported: false`.

## Folia third-party event thread + fare chain (2026-10-17, RW-R01 F14/F5 slices, round 19)

- [Manifest](folia-player-f14-manifest.txt) / [CSV](folia-player-f14-26.1.2.csv) /
  [Client log](folia-player-f14-client.log) / [Selected log](folia-player-f14-selected.log).
- 35 checks, `acceptance-failures=0`, 0 forbidden. Same real protocol player scenario as the round-16
  fare evidence, plus a third-party `MetroTrainDepartureEvent` listener: the event arrived on
  `Folia Region Scheduler Thread #0` (not "Server thread"), which is the F14 partial observation.
  Base 5.0, interval +2.0 at B, frozen flat-100 ignored at terminal, +2.0 terminal (total 9.0),
  no second charge on stop, declined-withdrawal rollback (balance 100.0) all still PASS in one run.
- Limits: only the departure event's thread is observed; no arrival/boarding/portal event-thread
  assertions, no 32-car/low-TPS, no CMI routing. Release stays `folia-supported: false`.

## Folia chunk-ticket accounting + third-party force-load (2026-10-17, RW-R01 F8 slice, round 17)

- [Manifest](folia-tickets-manifest.txt) / [CSV](folia-tickets-26.1.2.csv) /
  [Selected log](folia-tickets-selected.log).
- 14 checks, `acceptance-failures=0`. A real 2-car global service on the 73-block track holds
  `owners=25 references=25 active=25 pending=0` Railway chunk-ticket references while running; on
  `stopService` the snapshot drops to `0/0/0/0`, and a third-party plugin ticket chunk plus an admin
  `setChunkForceLoaded` chunk stay loaded/force-loaded (Railway never removes another plugin's or the
  admin's hold). Normal shutdown logs "Dropping 0" outstanding references, 0 forbidden lines.
- Folia note: `setChunkForceLoaded`/`getForceLoadedChunks` are global-region-only; the probe performs
  them on the global scheduler. The round added only a synchronized debug snapshot accessor
  (`PluginChunkTickets.debugSnapshot`), no behaviour change.

## Folia interval/frozen fare + declined withdrawal (2026-10-17, RW-R01 F5 slice, round 16)

- [Manifest](folia-player-interval-manifest.txt) / [CSV](folia-player-interval-26.1.2.csv) /
  [Client log](folia-player-interval-client.log) / [Selected log](folia-player-interval-selected.log).
- 32 checks, `acceptance-failures=0`. The previous interval/fare failures were a probe-fixture issue:
  stop points were placed at block corners (0.5-block lateral offset) while the kinematic controller
  centres the cart, so the fixed 0.25-block arrival radius never matched (closest `distanceSquared`
  ≈0.2639) and the train ran to the line end. With centred stop points the real fare chain ran on
  isolated Folia: real protocol `use_entity` boarding; base 5.0 once (100 -> 95); first interval 2.0
  at B (93.0); mid-ride line rule changed to flat 100 ignored by the frozen JourneyFare snapshot;
  terminal interval 2.0 (91.0, total 9.0); `stopService` ejected the player with no second charge;
  injected declined withdrawal blocked the second boarding and left the balance at 100.0.
- Root cause was in the synthetic fixture, not Railway production code; no fare-related source change
  was needed. Limits: one straight track, three centred stops, one player/train, in-memory Vault
  provider (no CMI routing/banks); no portal/ticket-count/32-car/low-TPS/F14 evidence. Release stays
  `folia-supported: false`.

## Folia boarding + base fare + declined-charge rollback (round 13)

- [Manifest](folia-player-fare-manifest.txt) / [CSV](folia-player-fare-26.1.2.csv) /
  [Client log](folia-player-fare-client.log) / [Selected log](folia-player-fare-selected.log).
- 24 CSV rows, `acceptance-failures=0`. A real minecraft-protocol 26.1 player connected to isolated
  Folia with Vault 1.7.3-CMI plus the build-only in-memory Economy provider. The probe teleported the
  player beside a real service cart; the headless client's serverbound `use_entity` packet produced real
  `PlayerInteractEntityEvent`/`VehicleEnterEvent` on this Folia build (no harness fallback needed), the
  player boarded, Railway charged the 5.0 base fare exactly once (100 -> 95), `stopService` ejected the
  player, and no second charge occurred. A second scenario injected a declined withdrawal: boarding was
  blocked, the player was ejected, and the balance stayed 100.0. Zero forbidden ownership/thread lines.
- Source fix from this round: `RailwayEntityLifecycleListener` now also gives young
  (`ticksLived<100`) train-tagged minecarts the 40-tick recheck grace window. Before the fix a
  chunk-load reclaim could remove freshly spawned carts between tagging and service-thread registration,
  which explained earlier failed runs (reclaim log immediately after spawn, no active consist).
- Parked: interval/frozen fare rows are not claimed; with the current synthetic fixture a forced
  departure ends with the moving train calling `finishImmediately` before the first intermediate arrival.
  Also not covered: CMI routing/banks, portal, ticket count, 32-car/low TPS. `folia-supported` stays
  `false`.

## Folia passenger/boarding + Vault fare slice (round 11, superseded by the entry above)

- [Manifest](folia-player-manifest.txt) / [CSV](folia-player-26.1.2.csv) / [Client log](folia-player-client.log).
- The isolated Folia server loaded Vault 1.7.3-CMI plus the build-only in-memory Economy provider
  (`Railway/tools/folia-player-probe`, initial balance 100) and a real minecraft-protocol 26.1 player.
  The probe teleported the player to the real lead cart; the raw protocol `use_entity` packet did not
  surface as a Bukkit interaction event on this Folia build, so the probe called
  `cart.addPassenger(player)` on the owning region, which fired the real `VehicleEnterEvent` and
  Railway's production boarding/fare chain: player boarded, the 5.0 base fare was charged exactly once
  (100 -> 95), the client received Railway's "Successfully boarded. 5.00 coin has been deducted."
  message and departure countdown, `stopService` ejected the player, the balance stayed 95.0 (no second
  charge), and zero forbidden ownership/thread log lines appeared. 13 CSV lines,
  `acceptance-failures=0`.
- Limits: only the base fare (no interval/frozen/failure-refund/CMI routing), one straight track, one
  player and one train; the harness triggered the mount because the raw protocol interact packet did not
  produce an event on this Folia build. Still an F5 slice, not F1-F14.

## Folia dirty-shutdown/restart reclaim (2026-10-17, RW-R01 B4 / S7 partial)

Two sequential boots of the same isolated Folia server/world, driven by the same build-only probe:

- [Manifest](folia-b4-manifest.txt) / [Phase 1 CSV](folia-b4-phase1.csv) / [Phase 2 CSV](folia-b4-phase2.csv) /
  selected logs `folia-b4-phase1-selected.log`, `folia-b4-phase2-selected.log`.
- Phase 1 leaves a real two-car global-mode train running, spawns one plain persistent control minecart,
  disables the line only in saved data and calls `Bukkit.shutdown()` without stopping the service. Railway
  writes a live-cart snapshot and (because Folia halted the region schedulers) retires trains state-only,
  leaving the tagged carts intact: 13/13 checks PASS.
- Phase 2 boots the same world: Railway loads the snapshot chunk, reclaims both tagged minecarts with a
  region task, and the chunk-load reclaim pass also logs its removals. Probe sample: tagged carts=0,
  unregistered tagged=0, all minecarts=1 (exactly the unmanaged control cart), snapshot cleared, reclaim
  logged, `acceptance-failures=0`; zero forbidden ownership/thread matches in either boot.
- This proves the B4 cart path (snapshot + startup region reclaim + chunk-load fallback). It does not cover
  models/leashes/portal/passenger shutdown paths, multiple restarts, or larger consists; the release
  descriptor stays `folia-supported: false`.

## Paper final-candidate re-run (2026-10-17, RW-R07/RW-R05)

- [Section CSV](paper-final-section-parallel-26.1.2.csv) / [Mode-reload CSV](paper-final-mode-reload-26.1.2.csv) /
  [Manifest](paper-final-manifest.txt) / [Selected log](paper-final-selected.log).
- The same runtime-probe was rebuilt against the final candidate jar
  `E150BD8E55839D191EA2916A2CA16B19329DA4BEE99D0BECA1D61D42A864B919` (probe
  `FE2846E2AE35BF71CF5D8868DEC061D7047BB32BC78D54FC853C8A7D6D29E79C`) after the Folia refactor and run
  on the user's Paper 26.1.2-53 test server with Vault/CMI and a real minecraft-protocol player. Both
  probes ended at `acceptance-failures=0` (16/16 sections, 10/10 mode/reload), matching the earlier
  `A75E631B…` result; the mid-move passenger reload charged 6.2 with no duplicate, and the final restore
  reload put the original config/lines/stops bytes back. Test-server plugin data was restored from
  `railway-validation-backups/20261017-final-candidate`.

## Folia physics/consist/leash/model matrix (2026-10-17, RW-R01 F3/F6/F7 partial)

- [Manifest](folia-matrix-manifest.txt) / [CSV](folia-matrix-26.1.2.csv) / [Selected log](folia-matrix-selected.log).
- 64 probe checks, `acceptance-failures=0`: a 73-block real track with two stops, driven through seven
  sequential real-service cases — KINEMATIC 1/4 cars, REACTIVE 2/4 cars, LEASHED 2/4 cars, and REACTIVE
  2 cars with entity models (line entity type ALLAY). Every case spawned the exact cart count, moved
  10.0 blocks in 25 ticks, left 0 tagged carts/models/leash dummies after `stopService`, and produced no
  forbidden ownership/thread log matches. LEASHED cases spawned 1/3 leash dummy entities; the model case
  spawned 2 visual-model ALLAY entities attached to the carts and removed them with the train.
- Real fix from this round: chunk-load remnant reclaim could remove a freshly spawned model/leash entity
  before `EntityModelController` registered its UUID; young tagged visual entities now get a 40-tick
  recheck grace window (genuine remnants still removed).
- F14 note: departure/arrival events are per-passenger; with no player client they are recorded as
  informational rows, not asserted. Limits: no passengers/fares, no 32-car/low-TPS, no portal, no
  chunk-ticket count assertion; model only ALLAY. Still not F1–F14; `folia-supported` remains `false`.
