# Railway Release Checklist

Current repair candidate evidence: [2026-10-07 verification](repair-verification-2026-10-07.md).
This records the local build/gate and the supplied Paper test-server probe; unchecked client/runtime/CI items below remain release requirements.
Folia is enabled (`folia-supported: true`, RW-R01 complete). The staged ownership design and evidence are in
[`folia-rw-r01-design.md`](folia-rw-r01-design.md); the 2026-10-17 worktree only adds the stage-1
execution boundary and must not be read as Folia support.
High-speed, long-consist, visual-model and Bedrock paths await explicit runtime acceptance.

## Pre-release

- [x] `.\gradlew.bat :Railway:build` passes (compile, tests, shadowJar); current candidate only.
- [x] `.\gradlew.bat :Railway:jarGate` passes; current candidate only.
- [x] `build/libs/railway-<version>.jar` is the verified artifact (never the `*-plain.jar`).
- [ ] GitHub Actions CI workflow is green on the release branch.
- [ ] Manual baseline checklist completed (`docs/regression-baseline.md`).
- [ ] Regression world scenarios A-F from `docs/regression-baseline.md` are present or intentionally skipped with notes.
- [ ] Language keys verified for `zh_CN`, `zh_TW`, `en_US`, `de_DE`, `es_ES`, `nl_NL`, `tr_TR`.
- [ ] `plugin.yml` version and command/permission descriptions are accurate.
- [ ] `plugin.yml` permissions (`railway.*`) match the README / Wiki permission tables.
- [ ] Default `config.yml` keys match the paths read by `ConfigFacade` and `Metro`.
- [ ] Compatibility notes reviewed against `docs/compatibility.md`.

## Runtime Validation

- [x] Recorded Paper 26.1.2 slices: three modes × 1/4 cars on actual three-stop rides, CMI incremental fare, section sampling/save/load and moving/repeated reload. Each slice retains its actual candidate hash in the verification record.
- [x] Production local/global dispatch: 12 real-heartbeat rides; three connected players with frozen independent fares; two shared Happy Ghast riders across worlds; shared ticket owners preserve other plugins/force-load.
- [x] Latest candidate: three modes × four cars × two loops, exact section samples/save/load; three-mode actual opposite-line four-car journeys with blocked spawn attempts and zero remaining carts. The previous loop-fix candidate has 48 speed/braking and 60 low-speed single-piece shape cases, bound to its hash. These do not cover continuous high-speed S bends or graphical synchronization.
- [x] Actual target 10 TPS rides/reload; 32 complete ETA rides across a speed-regime change, 64 samples and estimator reconstruction after every ride.
- [x] Latest candidate basic transport on isolated Paper 1.18.2/Java17 and 1.21.10/Java21 without optional plugins; scope excludes GUI/economy/experimental-world features there.
- [x] Durable checkpoint/journal recovery: 11 abrupt child-JVM exits and a full isolated Minecraft halt followed by two production Railway startups. No real provider-call crash or partial-write/power-loss validation.
- [x] 2026-10-17 Paper runtime: fine-grained recorded-route section parallelism (per-block keys, owner scoping, wildcard fallback, two real 4-car heartbeats) and six repeated real `reloadRailway()` mode switches (global/local × kinematic/reactive/leashed, two mid-ride passenger reloads, zero duplicate charge). Bound to the frozen candidate hash in [verification-2026-10-17.md](verification-2026-10-17.md).

- [ ] Boarding, departure, arrival, terminal flows validated.
- [ ] Line service dispatch validated in the configured `service.mode` (`local` / `global`).
- [ ] Multi-line boarding choice and transfer hub display validated.
- [ ] Route recording, route protection, and portal ride scenarios validated.
- [ ] Enabled map provider renders route lines, stop markers, transfer details, line width, and legacy/hex line colors.
- [ ] GUI and command teleport permissions are consistent.
- [ ] `/rw reload` validated: defaults merged, success message shown, and a failing stage is named in the reply and console.
- [ ] Data migration backup files (`*.bak-<schema_version>`) are created when sample legacy data is migrated.
- [ ] No severe errors in server log during ride lifecycle.
- [ ] Bayesian section learning, old `travel_times.yml.bak-2` backup and schema 2 restart are validated with actual rides.
- [ ] Real Vault balances and unresolved fare journal reconciliation are verified without duplicate payouts/refunds.
- [ ] Long consists, all physical modes, shared-track/ticket resources, portal partial failures and 100 cleanup cycles have measured records.
- [x] `RW-R01` Folia matrix complete (32 rounds, all acceptance=0/0 forbidden); release jar verified to enable/run a real train on isolated Folia 26.1.2-8.

## Packaging

- [ ] Changelog includes behavior changes and migration notes.
- [ ] Release notes are drafted from `docs/release-notes-template.md`.
- [ ] Rollback instructions documented for operators.

Before installing this candidate, stop the server and back up Railway's complete
data directory (especially lines/stops/portals, `data/travel_times.yml`, language
files, `data/journeys.yml` and `data/fare-journal.tsv`) with the previous jar. To roll back, stop again
and restore a coherent data/jar snapshot. Language v3 merges missing service GUI
keys; travel-time schema 2 changes key encoding and keeps the old file as `.bak-2`.
Reconcile payment intents against the provider ledger before any journal rollback;
restoring a pre-payment journal alone must not erase a transfer that already happened.
