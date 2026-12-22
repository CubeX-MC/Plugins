# Folia lifecycle probe (build-only)

Test-only harness for root `PLAN.md` §5.7 `RW-R01`/S7. It never enters the release jar.

Folia is supported since RW-R01 (the release descriptor is `folia-supported: true`). This build-only probe still runs the **real** `Metro`
lifecycle on an isolated Folia server by:

1. copying the built candidate jar and patching only the copy's `plugin.yml`
   (`main` → `FoliaMetro`, `folia-supported` → `true`);
2. adding the build-only `FoliaMetro` subclass, which overrides the protected gate
   (`foliaUnsupportedReason()`) to `null`;
3. building a companion plugin that drives the scenarios and writes a CSV.

```powershell
# 1) build the candidate first
.\gradlew.bat :Railway:shadowJar
# 2) build the patched candidate + companion probe
.\Railway\tools\folia-lifecycle-probe\build.ps1 `
  -TestServer 'C:\path\to\isolated Folia server' `
  -RailwayJar 'Railway\build\libs\railway-0.4.0.jar' `
  -Jdk 'C:\path\to\jdk-25'
# 3) with the isolated Folia server stopped, install ONLY
#    Railway\build\folia-lifecycle-candidate.jar  (as any .jar name)
#    Railway\build\folia-lifecycle-probe.jar      (as any .jar name)
#    remove old Railway data dirs for a deterministic run, start the server, wait for it to stop
```

The probe waits 80 ticks, checks the real lifecycle/commands, creates a disposable line with two
stops but **no rails** (spawn fails gracefully), runs the real global heartbeat for 150 ticks, then
performs three console `/rw reload` round-trips alternating `service.mode` `global`/`local`, scans
`logs/latest.log` for Folia ownership violations, writes
`plugins/RailwayFoliaLifecycleProbe/folia-lifecycle.csv` and calls `Bukkit.shutdown()`.

What it proves: Folia can load the plugin through the gate hook, register commands, run the service
heartbeat/async reload path and shut down without ownership errors.

What it does **not** prove (do not cite it as Folia support): real train ticks on rails, passengers
or fares, entity models/leashes, portals, chunk-ticket cleanup, 1/4/32-car or low-TPS runs, Vault/CMI
providers, or disable-while-running/B4 restart behaviour. The release descriptor stays
`folia-supported: false` until the F1–F14 matrix in `Railway/docs/folia-rw-r01-design.md` passes. **Status: passed on 2026-10-17; the release descriptor is now `folia-supported: true` and the release jar itself was verified on Folia (`folia-release-enable-manifest.txt`). This probe remains build-only diagnostic tooling.**
