# Changelog

## Usability and Minecraft 26.4.1 (2026-12-22, unreleased)

- **Help, usage and typo correction (2026-12-22)**: `/rw help [command]` lists only what the sender may run, players can click a line to fill it in, a wrong argument shows the usage of that one command, and a mistyped subcommand gets one suggestion. Command names and permission nodes are unchanged. Read-only line commands also work on the console. Language v5 renames the remaining "Metro" help headers where they were not edited.
- **Missing texts**: creating an existing stop, deleting an unknown one, and teleporting to a stop without a stop point showed raw language keys; all seven languages now have the text.
- **Compatibility**: ScoreboardLibrary 2.8.2. Enable, a set of console commands, reload and shutdown checked on Paper 26.4.1 build 83 (alpha) and Folia 26.3. As before, Minecraft 26.1 and later use the built-in Bukkit commands instead of Cloud.
- An installed but disabled Vault is now treated as absent.

## Framework follow-up (2026-10-20, unreleased)

- Railway tick helpers now forward to its plugin-scoped `CubexScheduler` native tick API; the fallback heartbeat is owned by the same scheduler lifecycle. Native and legacy shared-module APIs use one clock, retry a failed start, and can restart after cancellation without resetting elapsed ticks. The pre-initialization server-tick lookup accepts any `Number` (including Paper's `Integer`). Sync teleport and public scheduling shims remain compatible. See [evidence](docs/scheduler-tick-api-2026-10-20.md).

## 0.4.0 repair candidate — post-Folia fixes (2026-10-18, unreleased)

- **Scheduler convergence (`MR-C01`, batch 2)** — all remaining `SchedulerUtil` global/async/
  entity/region dispatch call sites in `src/main` now use the native `CubexScheduler` API
  (immediate/delayed/timer); task handles are `CubexTask`, and cancel/disable/self-cancel/timing
  semantics are covered by tests. Deliberately retained: synchronous `SchedulerUtil.teleportEntity`
  (Paper sync teleport vs `teleportAsync` visibility), Railway tick-counter access (no native tick
  accessor) and the `SchedulerUtil`/`LegacySchedulerAdapter` shim (production call sites are zero;
  deletion is a separate cleanup). Folia in-game regression for the migrated timers is still pending.
  See `docs/scheduler-convergence-2026-10-18.md`.
- **Bukkit fallback console commands** — the fallback bridge (registered when cloud-bukkit is
  incompatible with the current server internals) passed a console `CommandSender` into `Player`
  parameters, so `/rw gui`, `/rw board` and `/rw line info <id>` on the console logged
  `IllegalArgumentException: argument type mismatch` plus a SEVERE stack. Argument building now
  checks `Player` before `CommandSender`, and a non-player sender gets the localized "players only"
  message instead of a failure. Regression tests cover the argument-type rules.
- **Language branding / `lang-version` 4 migration** — bundled `command.help_header` and
  `gui.main_menu.title` still said "Metro" in 6 of 7 languages; the defaults now say Railway.
  The v3→v4 migration replaces only entries still equal to the old bundled default, so
  operator-customized text survives; upgraded servers get the Railway help header without editing
  language files.
- Current candidate: `:Railway:build :Railway:jarGate` green (736 tests, 0 failures/errors/skips,
  including the new fallback and branding regressions).

## 0.4.0 repair candidate — Folia support (2026-10-17, unreleased)

**Folia support is enabled** (`folia-supported: true`; the startup gate allows Folia). Root
PLAN `RW-R01` completed stages 1-7 on 2026-10-17: 32 isolated Folia 26.1.2-8 evidence rounds all
ended `acceptance-failures=0` with 0 forbidden ownership/thread lines, and the **release jar itself**
was verified to enable and run a real 2-car train on Folia (see
`docs/evidence/2026-10-17/folia-release-enable-manifest.txt`). The design, the original blockers and
the evidence matrix are in `docs/folia-rw-r01-design.md`.

- **Folia support enabled (2026-10-17, round 44)** — after 32 isolated Folia 26.1.2-8 evidence
  rounds (lifecycle/reload, real trains, B4 dirty-restart reclaim, physics/consist/leash/model matrix,
  real-player fare chains incl. low TPS/CMI/owner payout and full-chain Vault bank routing, chunk
  tickets, 1/2/4/12/32-car trains, same-world and cross-world portals incl. 32-car round trip, F7
  `/rw board` fallback, 20x/100x spawn-run-cleanup cycles incl. 100 model cycles, reload x10,
  local-global-local switching, third-party listener threads for boarding/departure/arrival/
  VehicleMove/model spawn), all `acceptance-failures=0`/0 forbidden, the startup gate was updated to
  allow Folia and the descriptor flipped to `folia-supported: true`. The **release jar itself**
  (sha256 `4DF39817D6279E08DC3BCDC91657EE8AB3E9B460517D5A8D7E5812556922D982`) was installed on
  isolated Folia 26.1.2-8 and enabled + ran a real 2-car train. Final gate:
  `:Railway:build :Railway:jarGate` green (115 test classes / 730 tests, 0 failures/errors/skips).
  Remaining non-blocking limits: real CMI has no Vault-bank support (bank routing proven with a
  bank-capable provider), no bank withdraw path, no longer portal chains, no 100x passenger-only
  cycles, no custom (non-Railway) event listener assertion.

- **Folia stage status — intermediate snapshot (2026-10-17, round 30; superseded by enablement)** — 19 isolated Folia 26.1.2-8 evidence rounds all
  ended `acceptance-failures=0` with 0 forbidden ownership/thread lines (evidence under
  `docs/evidence/2026-10-17/folia-*`). Covered: lifecycle + 3x async reload, real physical train,
  B4 dirty-restart reclaim, physics/consist/leash/model matrix (64 checks), real-protocol player
  boarding with base/interval/frozen/declined fare chain and real CMI provider (+owner payout),
  chunk-ticket accounting with third-party force-load, 1/2/4/12/32-car trains, portal 1/2/4/32-car
  same-world cross-region transfers, measured low TPS (11.64 TPS at 32 cars; 9.21 TPS with real
  passenger billing), third-party event-listener threads (boarding/departure/arrival + listener-side
  Railway API), and 20x spawn/run/cleanup cycles (tagged=0, ticket references=0 each cycle).
  **Still open**: F4 local materialization/virtualization acceptance, F7 region-boundary boarding
  degradation, F10 reload x10, CMI `economy.account`/Vault-bank routing (this CMI build reports
  `hasBankSupport=false`), cross-world/bidirectional portals, 32-car + low-TPS combination, and
  100x passenger/model cycles. (This intermediate snapshot was later completed; see the enablement entry below.)

- Introduce `ServiceRuntime` as the thread-ownership boundary: Paper keeps the synchronous
  server-thread behaviour; Folia runs callbacks on the owning entity/region/global scheduler and
  reports whether the work was deferred.
- Wire the shipped `EntityMotionDriver` into a Folia-only cart bridge (`AsyncCartTransport`):
  carts outside the train thread's region use cached acknowledged observations plus
  generation/sequence-guarded commands; a cart returning to the region invalidates queued commands
  so they cannot overwrite its fresh pose. Paper keeps the synchronous commit path.
- Schedule the per-train update on the lead cart's region thread on Folia (one request per tick,
  failures retire the train on the next update); keep the global heartbeat for orchestration.
  Cleanup and rail/chunk reads use the owning-thread or cached-observation paths, and the consist
  list, passenger registry and navigator indices are safe to read while the train thread mutates.
- Extract the Folia startup gate into a unit-tested `FoliaStartupGate` and make `Metro` open with a
  protected gate hook, so a build-only lifecycle probe can exercise the real enable path once the
  later stages land. The release descriptor and runtime behaviour on Folia are unchanged.
- Add a Folia-safe demand snapshot (`PlayerPositionCache` + `PlayerPositionListener`): positions are
  captured on each player's own region thread and the dispatch heartbeat no longer iterates live
  players on Folia. Paper keeps its existing live scan.
- Make spawning a region command (`TrainSpawner.requestSpawn*`): Paper still runs it synchronously,
  while Folia schedules the walk/spawn/initialise work on the target stop's region and moves the
  callback and train registration back to the service thread through the global scheduler. A
  consist whose spawn points leave the owning region is refused as a whole. Local dispatch marks a
  virtual train materialised only after the spawn callback succeeds.
- Add `ServiceRuntimeTest`, `AsyncCartTransportTest`, `FoliaStartupGateTest` and
  `PlayerPositionCacheTest`; Paper build and jarGate remain green (114 classes / 726 tests).
- Queue passenger mutations onto the train's owning thread (`TrainInstance.runOnTrainThread`):
  `VehicleExit`, `PlayerQuit`, service-train `VehicleMove` arrivals and visual-model boarding/exit
  no longer mutate navigator/journey/passenger state from an arbitrary event/region thread.
- Add `ServiceBoarding.commitDeferred` for Folia: the player thread captures permission, balance,
  `TicketTransaction` and world time, then the train thread charges, registers and starts the
  journey; a failed check ejects the passenger back on the player's thread via
  `TrainInstance.ejectPassenger`. Paper keeps the synchronous `commit` path used by the existing
  tests. The synchronous `VehicleEnterEvent` cancellation gate still performs one balance check on
  the event thread (documented residual Folia Vault risk).
- Extend `ServiceBoardingTest` with two Folia deferred-commit cases (114 classes / 728 tests).
- Queue visual-model work per entity on Folia: `EntityModelController` stores the configured model
  type (no remote `model.type` read), attaches models only on the cart's region, syncs each model on
  its own entity scheduler from the train thread's cart observation, and schedules model removal /
  shutdown on the model's region. Paper keeps the synchronous `MountedEntityTeleport` path.
- Queue leash dummies per entity on Folia: `LeashCoupler` computes midpoints from the train thread's
  observations and only teleports/leashes/removes each dummy on the dummy's own region; a coupling
  whose chain would leave the owning region is disabled at start instead of touching another region.
- Add `TrainInstance.ownsLocation` / `observationFor` so model and leash code can use the same
  ownership seam without reading remote entities.
- Harden Folia shutdown for chunk tickets: `PluginChunkTickets` is closed before world teardown, and
  because Folia halts region schedulers before `onDisable`, it drops the plugin-ticket references and
  logs the outstanding count instead of queuing removals that can never run. Paper still removes its
  tickets through the region scheduler.
- Add the Folia portal handoff: destination geometry and track reservation are computed in the
  destination region, each cart/visual model is teleported through `Entity.teleportAsync` from its
  own region (`ServiceRuntime.teleport`), and completion rebuilds the train on the lead cart's region;
  any failed teleport releases the reservation and retires the whole train. Paper keeps the
  synchronous detach/teleport/remount path.
- Split the reload chain for Folia: `LineService.shutdownAsync` retires trains on their own region,
  `LineServiceManager.quiesceAsync` waits for every service and completes on the global scheduler,
  and `Metro.reloadRailwayAsync` runs the unchanged ReloadChain (without the quiesce stage) on the
  global thread; `/rw reload` reports the result when it finishes. Paper keeps the synchronous
  `reloadRailway()`. Folia's "regions halt before onDisable" ordering (B4) is documented as still
  unsolved; a non-persistent-cart or startup-reclaim decision belongs to the S7 matrix.
- Add `LineServiceManagerQuiesceTest`; Paper build and jarGate remain green (115 classes / 730 tests).
- Add a build-only Folia lifecycle probe (`Railway/tools/folia-lifecycle-probe`): a patched candidate copy
  (release descriptor unchanged) points its main class at a `Metro` gate subclass, and a companion plugin
  drives enable/commands, a disposable service line with a real global heartbeat and three real
  `/rw reload` round-trips alternating `service.mode`. First run on isolated Folia 26.1.2-8: all checks
  passed with zero forbidden ownership/thread log matches and a normal shutdown.
- Extend the same probe with a real physical train: it lays a short straight rail in loaded chunks, creates
  a global-mode two-car service and lets the real spawner/harmless heartbeat run. Region-thread sampling
  recorded two tagged carts and a 12.0-block displacement across 30 ticks (matches 0.4 blocks/tick),
  `stopService` left zero tagged carts, and three further async reloads still rebuilt the service with zero
  ownership/thread log matches. This is the first physical-train Folia slice; it is still not F1-F14
  (no passengers/fares/models/portal/large consists/low TPS/B4 restart evidence) and the release descriptor
  remains `folia-supported: false`.
- Add `service_spawn` debug-category diagnostics (consist plan/reservation/spawn result) and a warning when
  a spawn reservation conflict skips an attempt; default logging is unchanged.
- Folia shutdown/reclaim (B4): persist active-train poses to `data/live-carts.csv` during service ticks and
  on shutdown; on plugin disable retire trains state-only (`LineService.abandonForRestart`) instead of
  mutating carts from the shutdown thread; on startup read the snapshot, load the recorded chunk and reclaim
  unregistered tagged remnants with a region task, with the existing `ChunkLoadEvent` reclaim as fallback.
  A real dirty-shutdown/restart test on isolated Folia 26.1.2-8 reclaimed both tagged minecarts while an
  unmanaged persistent control minecart survived, with zero forbidden ownership/thread log matches
  (`docs/evidence/2026-10-17/folia-b4-manifest.txt`). Still not F1-F14: models/leashes/portal/passenger
  shutdown paths, larger consists and low TPS remain unverified.
- Folia matrix evidence and fixes: add matrix mode to the build-only probe (73-block track, seven real
  service cases: KINEMATIC 1/4, REACTIVE 2/4, LEASHED 2/4, REACTIVE 2 with entity models). 64 checks,
  zero acceptance failures: exact cart counts, 10.0-block movement in 25 ticks, leash dummy entities
  (1/3) and visual-model ALLAY entities (2) created and removed with the train, zero forbidden
  ownership/thread log matches. This exposed a real race: chunk-load remnant reclaim could delete a
  freshly spawned model/leash entity before `EntityModelController` registered its UUID mapping. Young
  (`ticksLived<100`) tagged visual entities now get a 40-tick recheck grace window; genuine crash remnants
  are still reclaimed. Evidence: `docs/evidence/2026-10-17/folia-matrix-manifest.txt`.
- Paper regression re-check on the final candidate: the runtime probe was rebuilt against the release jar
  (`E150BD8E…64B919`) after the Folia refactor and re-run on the Paper 26.1.2-53 test server with
  Vault/CMI and a real protocol player. Sections 16/16 and mode/reload 10/10 passed with
  `acceptance-failures=0`, including the mid-move passenger reload (6.2 charged, no duplicate) and the
  final restore reload; test-server data was restored from backup. Evidence:
  `docs/evidence/2026-10-17/paper-final-manifest.txt` and the updated
  `docs/verification-2026-10-17.md`.
- Folia full-chain Vault bank fare routing evidence (round 43, F5 slice): with a bank-capable build-only provider and `economy.account: bank:railway_fares` (created + `/rw reload`), a real player ran the full fare chain (base 5.0 + two intervals = 9.0, frozen flat-100 ignored, no second charge); the configured bank received the **full 9.0** (`bankBalance=9.0`, `player-bank-credited` PASS) and the declined-withdrawal rollback still blocked a second boarding (100.0). 49 rows, `acceptance-failures=0`, 0 forbidden (`docs/evidence/2026-10-17/folia-player-bank-full-manifest.txt`). Limits: build-only provider (real CMI cannot do Vault banks), no withdraw path. The release jar is unchanged and `folia-supported` stays false.
- Folia 100 entity-model cycle evidence (round 42, F6/F13 slice): with `entity-model.enabled=true` a real 2-car global service ran 100 spawn/run/cleanup cycles; each running sample saw 2 tagged carts + **6 model entities**, and every one of the 100 cleanup samples saw `tagged carts=0 model entities=0` with all ticket counters zero. Final `cycle-all-completed=100/100`, 208 rows, `acceptance-failures=0`, 0 forbidden (`docs/evidence/2026-10-17/folia-cycle-100-models-manifest.txt`). Limits: visual ALLAY models, no passengers in the loop. The release jar is unchanged and `folia-supported` stays false.
- Folia 32-car cross-world portal round trip evidence (round 41, F9 slice): a 32-car train + passenger took the full overworld -> nether -> overworld round trip through two portals; the player was still riding after both handoffs (x≈30.5 after return), paid 5.0 (no duplicate base fare), and 864 third-party VehicleMove events were all on region scheduler threads. 34 rows, `acceptance-failures=0`, 0 forbidden (`docs/evidence/2026-10-17/folia-portal-crossworld-32car-manifest.txt`). Limits: one line/32-car/one passenger/two portals, no longer portal chains. The release jar is unchanged and `folia-supported` stays false.
- Folia entity-model third-party spawn listener thread evidence (round 40, F14 slice): during the existing 7-case matrix (including REACTIVE_MODEL 2) a third-party `EntitySpawnEvent` listener recorded **6 ALLAY model spawns, all on `Folia Region Scheduler Thread #0`** (not the Server thread); all existing matrix and cleanup checks still PASS. 68 rows, `acceptance-failures=0`, 0 forbidden (`docs/evidence/2026-10-17/folia-matrix-model-event-manifest.txt`). Limits: one listener type; no custom model event and removal listener. Portal chains/32-car cross-world, 100x passenger/model variants and F14 custom event threads remain open; release jar unchanged and `folia-supported` stays false.
- Folia local->global->local mode switch matrix evidence (round 39, F11 slice): the same real service switched through real `/rw reload`: local (0 tagged/0 active), global (real 2-car train: tagged=2/active=1), stopService retirement (tagged=0, ticket refs 0), back to local (0 tagged/active, all ticket counters zero, no orphans). 18 rows, `acceptance-failures=0`, 0 forbidden (`docs/evidence/2026-10-17/folia-modeswitch-manifest.txt`). Limits: local phase has no player demand, one line/2-car train, no 10x repeated switching. Portal chains/32-car cross-world, 100x passenger/model variants, F14 model/custom event threads remain open; the release jar is unchanged and `folia-supported` stays false.
- Folia 100 spawn/run/cleanup cycle evidence (round 37, F13 slice): a real 2-car global service
  completed 100 cycles of startService -> 2 tagged carts -> run -> stopService -> 80-tick sampling.
  Every cycle reported `running tagged carts=2` and `cleanup tagged carts=0 tickets=owners=0
  references=0 active=0 pending=0`; final `cycle-all-completed=100/100`, 208 rows,
  `acceptance-failures=0`, 0 forbidden, shutdown "Dropping 0"
  (`docs/evidence/2026-10-17/folia-cycle-100-manifest.txt`). Limits: base cycle only (no
  passenger/model variants).
- Folia portal-run third-party listener thread evidence (round 38, F14 slice): during the real-player
  2-car portal run a third-party `VehicleMoveEvent` listener recorded **100 events, all on
  `Folia Region Scheduler Thread #0`** (not the Server thread); riding/balance checks still PASS.
  36 rows, `acceptance-failures=0`, 0 forbidden
  (`docs/evidence/2026-10-17/folia-player-portal-f14-move-manifest.txt`). Portal chains/32-car
  cross-world, 100x passenger/model variants, F11 mode-switch matrix and model/custom event threads
  remain open; release jar is unchanged at
  `623544103A1F2687A159B1E377A590C1223654D8BDAB294E90A893573C17380D` and `folia-supported`
  stays false.
- Folia cross-world portal round trip evidence (round 36, F9 slice): a second portal at the nether
  return trigger points back to the overworld source-rail middle. A real player on a 2-car train
  takes the full round trip overworld -> nether -> overworld, still riding both times; base fare 5.0
  is charged once and one interval accrues (paid 7.0, final 93.0), no duplicate base fare. 31 rows,
  `acceptance-failures=0`, 0 forbidden
  (`docs/evidence/2026-10-17/folia-portal-roundtrip-manifest.txt`). Notes: the first attempt placed
  the return destination too near the rail end and production geometry validation failed closed
  (player dismounted); the rail-middle placement fixed it. Portal chains/32-car cross-world,
  32-car+low-TPS, 100x passenger/model cycles and remaining F14 variants are still open, so
  `folia-supported` stays false.
- Folia F7 region-boundary boarding fallback (round 35): new production `/rw board` command as the
  deterministic fallback for Folia's silently dropped cross-region entity interactions. The
  player-side gate/ticket transaction runs on the player's region thread, the mount/fare/registry
  transaction on the train's thread, and the VehicleEnter confirmation transaction is suppressed for
  this path; every failure sends an explicit language message. Isolated Folia evidence: the normal
  click is intentionally skipped (simulating the platform drop), `/rw board` boards the waiting
  2-car service and charges the 5.0 base fare exactly once (balance 95.0); after `stopService` a
  second call with no train explicitly replies "No stopped service train is within 16 blocks..."
  and does not board. 18 rows, `acceptance-failures=0`, 0 forbidden
  (`docs/evidence/2026-10-17/folia-f7-fallback-manifest.txt`). Production change rebuilt and gated:
  115 classes / 730 tests green, jarGate green; release jar sha256
  `623544103A1F2687A159B1E377A590C1223654D8BDAB294E90A893573C17380D`. Portal bidirectional/chains,
  32-car+low-TPS, 100x passenger/model cycles and remaining F14 variants are still open, so
  `folia-supported` stays false.
- Folia cross-world portal evidence (round 34, F9 slice): source rail and portal entrance in the
  overworld; a destination rail band in the **nether** (`validation_nether`) with all chunks
  pre-loaded/held. A real protocol player boards (base 5.0), the 2-car train triggers the portal,
  and the production Folia async handoff teleports the whole consist + passenger across worlds: the
  player is still riding in the nether (distSq≈23), balance stays 95.0 (no duplicate charge),
  `player-portal-cross-world` PASS. 25 rows, `acceptance-failures=0`, 0 forbidden
  (`docs/evidence/2026-10-17/folia-portal-crossworld-manifest.txt`). Limits: one direction,
  2-car/one passenger, no return portal/chains or 32-car cross-world; decline phase skipped here.
  F7 boundary boarding, portal bidirectional/chains, 32-car+low-TPS, 100x passenger/model cycles
  and remaining F14 variants are still open, so `folia-supported` stays false.
- Folia Vault bank fare routing evidence (round 33, F5 slice): CMI 9.8.7.5 cannot do Vault banks
  (`hasBankSupport=false`), so the build-only in-memory provider was extended with bank support
  (`hasBankSupport=true`, createBank/bankBalance/bankDeposit) and Railway was configured with
  `economy.account: bank:railway_fares` + `/rw reload`. A real protocol player's base fare 5.0 was
  withdrawn (100 -> 95) and deposited into that bank (`bankBalance=5.0`,
  `player-cmi-bank-routed` PASS), no second charge, 0 forbidden. 23 rows,
  `acceptance-failures=0` (`docs/evidence/2026-10-17/folia-player-bank-manifest.txt`). Limits:
  build-only provider; base fare deposit only (no interval totals/withdraw); real CMI bank routing
  remains impossible with that CMI build. F7 boundary boarding, cross-world portals,
  32-car+low-TPS, 100x passenger/model cycles and remaining F14 variants are still open, so
  `folia-supported` stays false.
- Folia local-mode demand-driven materialization evidence (round 32, F4/F5 slice): new
  `-Drwprobe.local=true` player mode runs `service.mode=local` with the real
  `LocalDispatchStrategy` and a 3-train virtual pool. Before demand there are 0 physical carts; a
  real protocol player placed near stop A (probe refreshes the Folia `PlayerPositionCache` on the
  player's region thread because headless clients emit no movement packets) makes the production
  local dispatch materialize a virtual train (2 tagged carts, active=1) in the player's region.
  The normal fare chain then passes (base 5.0, two intervals -> 91, frozen flat-100 ignored, no
  second charge) and the declined-withdrawal second boarding is blocked (100.0); the decline phase
  recreates demand. 60 rows, `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-player-local-manifest.txt`). Limits: only the cache snapshot
  refresh is simulated; one player/2-car train/one line. F7 boundary boarding, CMI
  `economy.account`/bank routing, cross-world portals, 32-car+low-TPS and remaining F13/F14
  variants are still open, so `folia-supported` stays false.
- Folia 10x real reload evidence (round 31, F10 slice): new
  `-Drwprobe.reloadonly=true -Drwprobe.reloads=10` probe mode starts a real 2-car global service
  (dwell 200) and then sends 10 real `/rw reload` commands alternating `service.mode` global/local.
  Every round's dispatch was accepted, the service object was rebuilt 160 ticks later, and the
  forbidden-thread scan stayed clean; final scan PASS, shutdown "Dropping 0". 38 rows,
  `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-reload10-manifest.txt`). Limits: one live 2-car service, no
  passenger journeys/ticket settlement during the reloads, not a 100x stress and no
  provider/config-change injection; F4 local materialization, F7 boundary boarding, cross-world
  portals, 32-car+low-TPS, CMI `economy.account` and remaining F13/F14 variants are still open, so
  `folia-supported` stays false.
- Folia repeated spawn/run/cleanup cycle evidence (round 29, F13 slice): new
  `-Drwprobe.cycle=true -Drwprobe.cycles=20` mode runs a real 2-car global service through 20
  cycles of startService -> 2 tagged carts -> run -> stopService -> 80-tick wait. Every cycle
  reported `running tagged carts=2` and `cleanup tagged carts=0 tickets=owners=0 references=0
  active=0 pending=0`; final `cycle-all-completed=20/20`, 48 rows, `acceptance-failures=0`,
  0 forbidden lines, shutdown "Dropping 0"
  (`docs/evidence/2026-10-17/folia-cycle-20-manifest.txt`). Limits: 20 cycles (F13 target 100),
  2-car trains without passengers, no entity-model/leash variants, no injected late-callback
  revival; 32-car+low-TPS and CMI `economy.account` routing remain open, so
  `folia-supported` stays false.
- Folia 32-car portal transfer evidence (round 28, F9/F3 slice): a dedicated one-region 32-car
  source fixture (rail 0..120, stops at 100.5/120.5, CRYING_OBSIDIAN trigger at x=110) and a
  destination band extended to 1140..1260 (chunks pre-loaded/held). A real protocol player boarded;
  the 32-car train crossed the trigger and the production `VehicleListener` path ran the Folia
  async portal handoff, teleporting the whole consist + passenger to the destination band. The
  player is still riding there (portal-state riding=true, distSq≈77.4), balance stayed 95.0 (no
  duplicate fare), `stopService` ejected the player, and declined-withdrawal rollback still blocked
  a second boarding (100.0). 32 checks, `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-portal-32car-manifest.txt`). Limits: same-world cross-region,
  one direction/passenger; the probe does not re-count 32 tagged carts at the destination; no
  cross-world portal, portal chains or 32-car+low-TPS combination, and CMI `economy.account`
  routing remains open, so `folia-supported` stays false.
- Folia passenger fare flow under measured low TPS (round 27, F5/F12 slice): the Folia JVM was
  pinned to one CPU with two busy loops on that CPU (this build has no `/tick` command). Folia's
  `Bukkit.getTPS()` throws "No currently ticking region" on the global scheduler, so the probe
  samples it on the player's region thread during boarding: **9.21 TPS** recorded
  (`player-low-tps-observed` PASS). The full real-player fare chain then passed while throttled:
  base 5.0 (100 -> 95), B interval +2.0 (93), mid-ride flat-100 ignored by the frozen snapshot,
  C +2.0 (91, total 9.0), no second charge on stop, declined-withdrawal rollback (100.0). 45 checks,
  `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-player-lowtps-manifest.txt`). Limits: CPU contention not a
  production overload model, one player/one 2-car train, no combined 32-car + low-TPS run; portal
  32-car/cross-world, CMI `economy.account` routing and portal/model event threads remain open, so
  `folia-supported` stays false.
- Folia third-party listener thread + listener-side API evidence (round 26, F14 slice): in the
  real-player interval scenario the third-party VehicleEnter / MetroTrainDeparture / 5x
  MetroTrainArrival listeners all ran on `Folia Region Scheduler Thread #1`; the departure listener
  additionally called Railway's read-only `lineServiceManager.getService(lineId)` from inside the
  Folia event callback and it succeeded with no exception (`departureListenerApiOk=true`). The same
  run re-passed the fare chain (base 5.0 -> interval +2.0 -> frozen flat 100 ignored -> +2.0, total
  9.0), no second charge and declined-withdrawal rollback. 45 checks, `acceptance-failures=0`,
  0 forbidden lines (`docs/evidence/2026-10-17/folia-player-f14-listener-manifest.txt`).
  `TrainEnterStopEvent`/`TrainExitStopEvent` are fired only by the non-service cart move path in this
  codebase, so they were not exercised here (INFO only). F14 remains partial: portal/entity-model/
  custom event threads, portal 32-car/cross-world, CMI `economy.account` routing and exact-10-TPS
  billing are still open; `folia-supported` stays false.
- Folia + real CMI economy owner payout evidence (round 25, F5/CMI slice): with the real CMI
  9.8.7.5 + CMILib + Vault 1.7.3-CMI stack on isolated Folia (economy enabled; `/rw reload` after
  join makes Railway resolve Vault, log shows `Vault economy integration enabled`), the fixture sets
  the INTERVAL line owner to a fresh UUID. A real protocol player boarded via a real `use_entity`
  right-click: Railway withdrew 5.0 through Vault -> CMI (player 200.0 -> 195.0) and paid the same
  5.0 into the owner's CMI account — the probe read
  `economy.getBalance(offlinePlayer(ownerUuid))` = **5.0**. `stopService` ejected the player with
  balance 195.0 (no second charge); 22 checks, `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-player-cmi-owner-manifest.txt`). The probe also keeps the headless
  player CREATIVE/invulnerable (an earlier attempt was killed by a zombie before boarding). Limits:
  this CMI build reports `hasBankSupport=false`, so `economy.account`/Vault-bank routing is not
  covered; CMI mode runs base fare only. Release remains `folia-supported: false`.
- Folia + real CMI economy provider evidence (round 24, F5/CMI slice): the isolated Folia server
  ran the real CMI 9.8.7.5 + CMILib 1.5.9.6 + Vault 1.7.3-CMI stack instead of the build-only
  in-memory provider (CMI `Economy.Enabled` set true; log shows `[Vault][Economy] CMI Economy
  hooked`). Railway enables before CMI, so the probe sends a real `/rw reload` after the player
  joins; the log then shows `Vault economy integration enabled`. A real protocol player boarded via
  a real `use_entity` right-click and Railway's production ticket path charged through Vault -> CMI:
  balance 200.0 -> 195.0 (delta 5.0); `stopService` ejected the player with 195.0 unchanged (no
  second charge). 19 checks, `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-player-cmi-manifest.txt`). Limits: CMI is unowned
  (`economy.account` empty) so the charged money is destroyed by design (logged by Railway) and
  owner payout/Vault-bank routing is NOT covered yet; CMI mode runs base fare only. Release remains
  `folia-supported: false`.
- Folia portal 1/4-car matrix evidence (round 23, F9 partial): the player portal probe is now
  parameterised by car count (`-Drwprobe.cars=N`). Same source/destination fixture and real player:
  the 1-car and 4-car runs both triggered the Folia async portal handoff through the production
  `VehicleListener` path, transferred the whole consist + passenger from x≈24 to the x≈1200
  destination band (client position jump, player still riding), kept balance at 95.0 (no duplicate
  fare), ejected on `stopService`, and passed the declined-withdrawal rollback. Each run: 31 checks,
  `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-portal-matrix-manifest.txt`). Together with the round-20 run this
  covers 1/2/4 cars; the 32-car portal case, cross-world/portal chains, CMI routing, exact-10-TPS
  billing and remaining F14 event-thread assertions are still open, so `folia-supported` stays false.
- Folia third-party event-thread evidence expanded (round 22, F14 partial): in the real-player
  interval scenario the probe's third-party listeners recorded `VehicleEnterEvent` (real use_entity
  boarding), `MetroTrainDepartureEvent` and 5 `MetroTrainArrivalEvent` deliveries (B/C
  ENTERING/DOCKED), all invoked on `Folia Region Scheduler Thread #1` rather than "Server thread".
  The same run re-passed the fare chain (base 5.0 -> interval +2.0 -> frozen flat 100 ignored ->
  +2.0, total 9.0), no second charge, and declined-withdrawal rollback. 41 checks,
  `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-player-f14-events-manifest.txt`). F14 remains partial: portal/
  entity-model/custom event threads and listener-side-effect stress are still open, as are the
  32-car portal matrix, cross-world/portal chain, CMI routing and exact-10-TPS billing, so
  `folia-supported` stays false.
- Folia 32-car + measured low-TPS evidence (round 21, F3/F12 partial): this Folia build has no
  `/tick` command (lookup=absent, `tick rate 8` dispatch=false), so the harness pinned the JVM to one
  CPU and ran two busy loops on that CPU. In the same run a real 32-car global service (one-region
  rail 0..120, all covering chunks pre-loaded/held) spawned 32 tagged carts, stayed alive, and
  cleaned up to 0 on `stopService`. `Bukkit.getTPS()` measured 18.04 before and **11.64 during** the
  run; 16 checks, `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-large-32car-lowtps-manifest.txt`). Limits: TPS ~11.6 rather than
  exactly 10, CPU contention is not a production overload model, no passengers/billing in this run
  (fare evidence covers no-duplicate billing separately); portal 1/4/32 matrix, cross-world/portal
  chain, CMI routing and remaining F14 event-thread assertions are still open, so
  `folia-supported` stays false.
- Folia cross-region portal evidence (round 20, F9 partial): the player probe now also builds a
  destination rail band ~1200 blocks away (chunks pre-loaded/held) plus a CRYING_OBSIDIAN trigger
  block and a line portal. A real protocol player boarded a 2-car service and the lead cart crossed
  the trigger, so the production `VehicleListener` path ran `ServicePortalTransfer`'s Folia async
  handoff: destination geometry/reservation in the destination region, per-entity `teleportAsync` on
  each owner thread, completion on the train thread. Client log shows the position jump
  24.5,100.06,16.5 -> 1200.5,100.06,1200.5 with the player still riding; server-side riding=true,
  distSq to target 36.0, balance stayed 95.0 (no duplicate fare), `stopService` ejected the player,
  and the declined-withdrawal rollback still blocked the second boarding (balance 100.0). 31 checks,
  `acceptance-failures=0`, 0 forbidden lines (`docs/evidence/2026-10-17/folia-portal-manifest.txt`).
  With a too-short destination rail the async plan was rejected and the whole train retired as a unit
  (fail-closed, no duplicate billing). Limits: one 2-car train/passenger, same-world cross-region
  portal, one direction; not the F9 1/4/32-car matrix or cross-world/portal-chain, and F12's
  low-TPS/32-car remains open, so `folia-supported` stays false.
- Folia 12-car and third-party event-thread evidence (round 19): the large-consist probe now
  force-loads and holds every chunk of its 180-block rail band before starting (the spawner's
  connected-rail walk only sees loaded chunks; the earlier 8/12/32-car rejections were a probe
  fixture issue, not a 12-car production failure). A real 12-car global service then spawned
  (12 tagged carts, 1 active train), stayed alive through departure/terminal wait, cleaned up to 0
  carts on `stopService`; 13 checks, `acceptance-failures=0`, 0 forbidden lines
  (`docs/evidence/2026-10-17/folia-large-12car-manifest.txt`). In the real-player scenario a
  third-party `MetroTrainDepartureEvent` listener received the event on
  `Folia Region Scheduler Thread #0` (not "Server thread") — F14 partial — while the same run
  re-confirmed base 5.0, interval +2.0 at B, frozen flat-100 ignored, terminal +2.0 (total 9.0),
  no second charge and declined-withdrawal rollback, 35 rows `acceptance-failures=0`
  (`docs/evidence/2026-10-17/folia-player-f14-manifest.txt`). Limits: 12 cars (not 32), this Folia
  build has no `/tick rate` so F12's low-TPS half is not covered, and F14 only covers the departure
  event's thread; `folia-supported` stays false.
- Folia chunk-ticket accounting evidence (round 17): added a synchronized debug-only snapshot accessor
  (`PluginChunkTickets.debugSnapshot` / `LineServiceManager.debugChunkTicketSnapshot`, no behaviour
  change). On isolated Folia a real 2-car global service held `owners=25 references=25 active=25
  pending=0` references; `stopService` released all of them (`0/0/0/0`); a third-party plugin chunk
  ticket and an admin `setChunkForceLoaded` chunk stayed loaded/force-loaded throughout (Railway never
  releases another owner's hold), and shutdown logged "Dropping 0" outstanding references. 14 checks,
  `acceptance-failures=0`, zero forbidden lines
  (`docs/evidence/2026-10-17/folia-tickets-manifest.txt`). Also confirmed Folia requires the force-load
  APIs to be called from the global region thread. Remaining Folia gaps: CMI account routing/banks,
  portal, 32-car/low-TPS and F14 third-party-thread evidence, so `folia-supported` stays false.
- Folia fare chain evidence (round 16): with the probe's stop points corrected to the rail centre line
  (the earlier failures were a fixture bug: block-corner stop points put the stop ~0.5 blocks off the
  cart's centre line, farther than the 0.25-block arrival radius), the full F5 slice passed on isolated
  Folia with a real protocol player + Vault 1.7.3-CMI + build-only in-memory provider: real
  `use_entity` boarding, base 5.0 once (100 -> 95), first interval +2.0 at B (93), a mid-ride line rule
  change to flat 100 ignored by the frozen JourneyFare snapshot, terminal interval +2.0 (91, total 9.0),
  `stopService` ejected the player without a second charge, and an injected declined withdrawal blocked
  a second boarding with the balance unchanged (100.0, player ejected). 32 checks,
  `acceptance-failures=0`, zero forbidden ownership/thread lines
  (`docs/evidence/2026-10-17/folia-player-interval-manifest.txt`). No fare-related production code
  change was needed; remaining Folia gaps are CMI account routing/banks, portal, 32-car/low-TPS and
  F14 third-party-thread evidence, so `folia-supported` stays false.

## 0.4.0 repair candidate (2026-10-06, unreleased)

- Keep Kinematic direction aligned to the current connected track after a route turns back toward its origin. Zero native velocity on an integrated car no longer flips it toward the old departure heading; follower gap measurement uses the follower-to-lead direction across perpendicular corners. An 800-frame four-car closed-loop regression covers all four corners repeatedly.
- Seed a stationary Kinematic consist from its spawned rail geometry before a departure direction exists, with yaw as a single-car fallback. Bukkit may discard a minecart spawn location's yaw; west/north/south consists no longer default to an east-facing trail and retire during construction. Cardinal-heading and westbound service regressions cover this path.

The Gradle/plugin artifact version remains **0.4.0**. The older 1.1.x sections below are imported development history, not the version of this artifact.

- Confirm actual mounts before billing; unify permissions and ticket handling for carts/models. Failed owner payouts attempt checked refunds; pending/ambiguous funds persist in an append-only fare journal and block repeat payments.
- Service journeys freeze pricing/time at boarding and settle only the unpaid cumulative fare, including actual loop intervals and traveled rail distance. Exits/disconnects/reload settle existing journeys; portal jumps do not add mileage.
- Persist active fare checkpoints atomically, link payment intents before withdrawal, and reconcile unfinished journeys on closure/restart without replaying unknown payments. Preserve known debt when the provider disappears mid-ride.
- Measure actual section samples and elapsed ETA time with a monotonic clock, including low TPS. Service portals now honor the configured delay/effects; cancelled generations cannot transfer a retired train, and cosmetic failures do not retire a successful transfer.
- Learn section times using captured departure endpoints, finite weighted Bayesian updates, legacy posterior migration, encoded YAML keys, atomic persistence, and adaptation to three consecutive consistent changed journeys.
- Reject syntactically valid but incomplete estimate files without clearing in-memory samples or overwriting the source; reuse shared atomic YAML persistence with validation and file synchronization.
- Decouple dispatch cadence from per-tick physics, remove delayed velocity replays, walk connected rail geometry, limit slope speed, brake for targets, and correct Reactive spacing feed-forward/damping. Remove the unused TrainCarts bridge.
- Use along-track speeds and the whole consist's minimum rail cap at bends, correcting spacing divergence found on Paper. Project observed native-lead corner positions before recording history/distance, and remove native-lead spacing throttling caused by server tick ordering.
- Keep Reactive/Leashed damping velocities in the same completed frame, scale position feedback by elapsed time, and bound follower movement at its desired spacing. This fixes high configured-cap braking and delayed-update divergence found by real server tests.
- Register optional economy handlers only when Vault is installed, avoiding handler introspection errors on a standalone server while retaining late provider registration with Vault present.
- Preserve the previously learned posterior as the prior center when three consistent changed journeys reset observations, so relearning moves toward the confirmed regime rather than returning to an obsolete default.
- Add owner-scoped shared-track reservations, conservative unknown-network exclusion, retained tail occupancy and reference-counted plugin chunk tickets. Add complete Bukkit/Paper consist portal transfer with checked passenger remounts and failure cleanup.
- Stop old journeys before reload; refresh provider/mode; restart only after all reload stages succeed. Add service controls to the GUI and a language v2→v3 defaults migration preserving custom text.
- Check leash/model spawn and transfer results, cap in-flight visual moves and reclaim tagged crash remnants. Folia support is withdrawn in this candidate until regional ownership handoff and runtime validation are complete. Full runtime maturity checks remain open in root PLAN.

## 1.1.7 (unreleased)

- **Reload safety**: `/rw reload` now runs as named stages. If line, stop or
  portal changes cannot be written to disk first, the stages that re-read
  `lines.yml` / `stops.yml` / `portals.yml` are skipped instead of replacing
  those unsaved changes with the older file. A failing stage stops the reload,
  and the reply and the console name the stage that failed.
- **Saving**: a synchronous save that fails on every retry now leaves the store
  marked as unsaved (it used to count as saved), so it is retried later.
- **Language fallback**: a key missing from a server's language file now falls
  back to the copy bundled in the jar, then down the locale chain
  (`zh_CN` → `en_US`), instead of showing `Missing message: ...`.

- **Fare destination**: fares from a line with **no owner** used to be withdrawn
  and destroyed. The new `economy.account` names the server account they are
  paid into instead (player UUID, `name:<account>`, a player name, or
  `bank:<name>`), reusing the shared `cubex-economy` routing. Owned lines are
  unchanged - they still pay their owner. Config migrates to v3 on first start
  with the key empty, which is exactly the old behaviour.

- **Spatial**: fix `Range3D.contains` half-open interval bug (mismatch with
  Bukkit `BoundingBox`); remove `Range3D` dependency from `Stop.java`
- **Docs**: add JavaDoc to `Range3D`, `Point3D`, `Octree`; add `@since`
  annotations to all `MetroAPI` methods; configure `maven-javadoc-plugin`

## 1.1.6

- **Pricing**: add `PriceRule` with flat/distance/interval modes, time-based
  discounts; replace flat `ticketPrice` with rule-based `PriceService`
- **Line status**: add `NORMAL` / `MAINTENANCE` / `SUSPENDED` states with
  alternate-route suggestions on suspension
- **Public API**: introduce `MetroAPI.getInstance()` with snapshot records,
  ownership queries, line status, pricing, portal mutations
- **Commands**: `setprice` (flat/distance/interval/reset), `setstatus`,
  `priceinfo`
- **Events**: `LineStatusChangeEvent`
- **Train**: distance/interval fare settlement at station arrival
- **Map**: BlueMap 3D stop volumes, orthogonal routes, route sampling config;
  dynmap/squaremap improvements
- **Folia**: 26.1.2 compat, command/scoreboard fallbacks

## 1.1.5

- **Spatial**: introduce `Octree` + `Range3D` spatial index for O(log N) stop
  queries; use Bukkit `BoundingBox` for containment checks
- **Selection**: `SelectionManager` + selection tool (default golden shovel)
- **GUI**: line boarding choice GUI for stops served by multiple lines
- **Stop titles**: configurable `stop_continuous`, `arrive_stop`,
  `terminal_stop`, `departure` title/subtitle/actionbar
- **Commands**: `cloud` command framework migration complete
- **Portal**: admin permission checks, line-bound portal usage, link command
- **Protection**: rail break protection in safe mode
- **Lifecycle**: configurable async save coordinator

## 1.1.4

- **Route recording**: `RouteRecorder` with collinear point normalisation
- **Scheduling**: Folia-aware `SchedulerUtil` (region/entity/global dispatch)
- **Map integration**: Dynmap, BlueMap, Squaremap lifecycles
- **Scoreboard**: per-train in-game ETA display
- **Ownership**: stop/line/portal admin and permission model
- **Localisation**: `zh_CN`, `zh_TW`, `en_US`, `de_DE`, `es_ES`, `nl_NL`,
  `tr_TR`
- **Data migration**: auto-upgrade from 1.0.x schemas

## 1.0.10

- Fix minecart stopping at terminal stops
- Basic continuous title display
- Original command structure (pre-`cloud` framework)
