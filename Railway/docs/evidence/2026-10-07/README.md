# Railway repair candidate evidence (2026-10-07)

Current candidate: `AD188CF7C1F958B52E18FFEA62472C1C930B2FC9B064082FFAF937CB0C415A76`,
110 suites / 706 tests / zero failures, errors or skipped tests; `build` and `jarGate` passed.
Shared scheduler tests and the Contract consumer test/gate also passed.

The following manifests bind runtime slices to their actual jar/probe/platform hashes:

- [Latest Paper manifest](latest-paper-manifest.txt): three-mode four-car two-loop rides/actual section samples, opposite-line shared-track journeys and final cleanup.
- [Previous loop-fix manifest](loop-fix-paper-manifest.txt), candidate `8E717…9293`:
  48 speed/braking and 60 single-piece shape reruns, isolated full Minecraft startup recovery at 11 phases,
  second restart without duplicate debt.
- [Previous matrix Paper manifest](current-paper-manifest.txt), candidate `C4DAD42…61A9`: 48 speed/braking cases, 60 single-piece rail-shape cases,
  current bends/native-lead/100 cleanup cycles/1-4-32-car portals, seven injected CMI faults/provider refresh,
  three-player shared visual train and different journey prices, 12 production local/global dispatch rides,
  shared tickets/force-load, actual 10 TPS rides/reload and abrupt child-JVM payment recovery.
- [Compatibility manifest](compatibility-manifest.txt): isolated Paper 1.18.2/Java17 and actual 1.21.10/Java21,
  missing optional dependencies, checked teleport/passenger fallback and three-mode 1/4/32-car transport.
- [Current Folia transport manifest](transport-folia-handoff-manifest.txt): three actual region threads,
  acknowledged motion, asynchronous region/world handoff, passenger retention and retirement cleanup.
  The test-only descriptor starts the transport fixture; Railway's main/service lifecycle is **not** enabled.
- [Initial Folia transport manifest](transport-folia-manifest.txt): earlier candidate, retained separately.

`eta-paper-26.1.2.csv` and `eta-paper-selected.log` belong to candidate `A5AD417…5126`:
32 real three-stop rides/64 sections, speed-regime change and save/new-estimator load after every ride.
`speed-paper-before-fix.csv` retains the 12 failures in the prior 42-case speed matrix (`24A5D4…DBE5`).
Compatibility `*-before-fix*` files retain the missing Vault handler error in the old candidate.
Do not relabel these historical runs as current-candidate results.

Paper 26.1.2 uses the user-supplied test directory. Older Paper and Folia runs use fresh isolated
directories under ignored `Railway/build/`, using local server binaries/libraries and no existing player/world data.
These records do not certify graphical Java/Bedrock interaction, map providers, experimental minecart worlds,
full Folia services, crashes inside real provider calls/partial writes, or CI. Uncovered cases remain open in root PLAN §5.7.

## Initial Paper candidate (historical)

- Railway jar: `railway-0.4.0.jar`, SHA-256 `34B82FABDF5CD006D411B58F30BFC2EFFC28A02A9E8330F1893A7B0D47160329`.
- Build: `:Railway:build :Railway:jarGate`, 105 suites / 680 tests / zero failures, errors or skipped tests.
- Runtime: Paper `26.1.2-53-main@39a1aa5`, Java `25.0.2+10-69`, Vault `1.7.3-CMI`, CMI `9.8.7.5` (`CMIEconomy`).
- Test directory and backup are recorded in [verification](../../repair-verification-2026-10-07.md). This initial run used the explicitly supplied test server.

Files:

- `physics-paper-26.1.2.csv`: engine-driven straight/bends/slopes/native lead, CMI owner/system idempotency, 100 cleanup cycles and 1/4/32-car entity-passenger portals. Speed 0.4 blocks/tick; arc-gap threshold ±0.35 blocks.
- `player-paper-26.1.2.csv`: real connected Java protocol ServerPlayer; cart/Happy Ghast permission, base/incremental fares, duplicate confirmation, cross-world remount and dismount. Creative during fixture only; no graphical renderer. Model click is injected as a Bukkit event.
- `journey-paper-26.1.2.csv`: three modes × 1/4 cars, three stops at x=0.5/30.5/60.5 on straight track, 20-tick dwell, base 2 + interval 3 (total 8), actual samples and ETA save/load. Followed by real-heartbeat moving reload: base 2 + distance 0.5/block, 10 blocks => total 7; repeat reload without repeat billing.
- `runtime-selected.log`: platform and Railway/probe lines selected from the completed runs. Full logs remain in the test server and local ignored `Railway/build/` copies. This selection excludes unrelated plugin/player output.

Physical spacing is temporarily supplied through an empty in-memory entity display configuration so its per-entity override does not mask the requested global 0.8/1.6/3.0 value. Player fixtures retain the real entity configuration (minecart 1.6, Happy Ghast 5.1). Settings/provider routing are restored; original line/stop files contain no fixture entries. Test travel-time learning is enabled only in memory and uses an independent estimator directory, then restores the original disabled setting/data.

The three-stop CSV counts minecarts, Happy Ghasts and Railway-tagged entities, excluding natural animals/falling sand loaded around the connected player. Physics uses its separate all-entity checks. Costs in the log are observed maximum elapsed time for individual fixture updates, include JVM/GC and server work, and are not a steady-state performance benchmark.

These initial records do not certify Folia, Bedrock, graphical UI, dispatch strategies, experimental minecart worlds,
all shapes or high-speed operation. Later slices above cover some of those gaps with their own evidence and limits.
