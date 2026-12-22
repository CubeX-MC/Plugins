# Railway Compatibility

## Runtime Requirements

- Java: 17+
- Minecraft server API: 1.18+
- Primary build API: Spigot API 1.18.2
- Plugin API version: `1.18`

## Minecraft 26.1.2 Strategy

- Railway keeps Java 17 bytecode and Spigot API 1.18.2 as the build baseline so one jar can continue to support 1.18+ servers.
- Minecraft/Paper 26.1.2 is treated as a runtime validation target, not as the compile API baseline.
- Paper 26.1.2 servers require Java 25 at runtime. This does not require Railway to compile with Java 25 unless Railway intentionally adopts Java 25 language/runtime APIs.
- Newer Paper-only APIs must stay behind reflection or compatibility adapters with older-version fallbacks.
- Do not add NMS, CraftBukkit, or versioned server package references for this compatibility work.

Targeted smoke-test matrix for this 26.1.2 repair candidate:

- 1.18.2 server on Java 17.
- Paper 1.21.10 server on Java 21.
- Paper 26.1.2 server on Java 25.

Smoke tests should cover plugin startup, Cloud command registration, GUI opening, line/stop management, train departure, passenger billing, and optional map/economy dependencies disabled.

## Server Platforms

- Spigot: supported for core gameplay and administration features.
- Paper: supported and recommended for production servers.
- Folia: **supported** (`folia-supported: true`, no startup guard). RW-R01 completed the regional ownership/consist handoff implementation and the F1-F14 runtime thread matrix on isolated Folia 26.1.2-8 (32 evidence rounds, all `acceptance-failures=0`/0 forbidden); the release jar itself was verified to enable and run a real physical train on Folia. Cross-region entity clicks can still be dropped by the platform, so `/rw board` is the explicit deterministic fallback. See root PLAN `RW-R01` and [`folia-rw-r01-design.md`](folia-rw-r01-design.md).

## Optional Dependencies

- Vault: optional economy integration for ticket pricing and owner payouts.
- BlueMap: optional map marker integration.
- dynmap: optional map marker integration.
- squaremap: optional map marker integration.
- ViaVersion: optional soft dependency for mixed-client environments.
- Geyser-Spigot and floodgate: optional soft dependencies used only for
  Bedrock-player detection. Railway keeps these integrations optional through
  reflection; when detected, mount-aware teleport flows use more conservative
  dismount and remount delays for Bedrock passengers.

## Folia Notes

Folia support is delivered by RW-R01; the notes below describe the tested ownership rules and the remaining provider/platform limitations.

The staged design and the state of each stage are tracked in
[`folia-rw-r01-design.md`](folia-rw-r01-design.md). The 2026-10-17 worktree contains the
stage-1 execution boundary (`ServiceRuntime`, `AsyncCartTransport` over the shipped
`EntityMotionDriver`, per-train scheduler hand-off and the extractable startup gate); it does
not change the release support declaration.

- Entity work should run through entity scheduling.
- World/block work should run through region scheduling.
- Async work must not access Bukkit worlds, entities, blocks, inventories, or player state.
- On Paper/Bukkit, active service shutdown ends journeys and releases reservations/ticket references before model/cart removal. Tagged orphan models, couplers and service carts are reclaimed on safe chunk access and startup. Future Folia support must provide equivalent cleanup during region retirement and disable, including halted schedulers.
- Folia halts region schedulers before `onDisable`, so disable-time cleanup must not rely on region/entity schedulers; the design doc tracks the required pre-halt path or non-persistent-cart reclaim alternative.
- Cross-region entity interaction packets are dropped by Folia itself; a border click cannot be made transparent by wrapping the listener and must have an explicit failure/retry story.
- The full 2026-10-17 Folia evidence set (32 rounds under `docs/evidence/2026-10-17/`) covers lifecycle/reload, real trains and B4 restart reclaim, the physics/consist/leash/model matrix, real-player fare chains incl. low TPS and Vault bank routing, chunk tickets, 1/2/4/12/32-car trains, same-world and cross-world portals (incl. 32-car round trip), F7 `/rw board`, 100-cycle loops, reload x10, mode switching and third-party listener-thread assertions. The **release jar** (not just a patched probe copy) was also enabled on isolated Folia and ran a real 2-car train: `docs/evidence/2026-10-17/folia-release-enable-manifest.txt`.

## Repair candidate boundaries (2026-10-06)

- Java 17 / Spigot 1.18.2 remains the compile baseline; no TrainCarts dependency or bridge.
- Position/motion NMS capabilities resolve independently from the actual runtime handle by known semantic method names. Missing capability uses a checked Bukkit teleport fallback; a failed move does not commit simulated coordinates.
- Reactive and integrated Kinematic cars suppress native advancement after a successful position command. The Kinematic native-lead setting applies only to its lead; followers remain directly controlled.
- Bukkit/Paper service portals transfer the complete consist and passenger tree, reset physical/sample state, and retire the whole train on partial failure. Paper 26.1.2 tests covered 1/4/32-car entity passengers and two connected Java players sharing a four-car visual consist; graphical/Bedrock and partial-failure runtime combinations remain open.
- Service portals honor the configured delay/effects and cancel pending callbacks during cleanup. Effects errors are logged independently of transfer success. Active fare checkpoints require backing up `data/journeys.yml` together with `data/fare-journal.tsv`; interrupted journeys preserve debt for reconciliation, without automatic payment replay.
- Visual-model teleport fallback explicitly detaches/remounts passengers. Client smoothness, experimental minecart worlds, continuous high-speed long consists and Java/Bedrock interactions remain release checks.

## Recorded runtime slices (2026-10-07)

The latest candidate passed basic transport on Paper 1.18.2-388/Java17 and
Paper 1.21.10-76/Java21: startup without Vault, three modes with 1/4/32 cars,
cross-world entity-passenger retention and cleanup. 1.18.2 used the checked Bukkit
position fallback; 1.21.10 resolved the native semantic position adapter.
Paper 26.1.2/Java25 records include actual dispatch, fares, visual-model co-riders,
speed/braking, loop samples and isolated production startup recovery.
Exact versions, hashes and scope are in [verification](repair-verification-2026-10-07.md).
These slices do not establish every gameplay path on older Paper or Spigot,
graphical/Bedrock interaction, or full Folia lifecycle support.
