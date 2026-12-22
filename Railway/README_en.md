<div align="center">
  <img src="img/railway.webp" width="112" alt="Railway Logo">
  <h1>Railway Subway System</h1>
  <p>A Minecraft subway transit plugin</p>
  <p>
    <a href="https://github.com/CubeX-MC/Railway"><img src="https://img.shields.io/github/stars/CubeX-MC/Railway?style=flat-square&logo=github&label=Stars" alt="GitHub Stars"></a>
    <a href="https://github.com/CubeX-MC/Railway/network/members"><img src="https://img.shields.io/github/forks/CubeX-MC/Railway?style=flat-square&logo=github&label=Forks" alt="GitHub Forks"></a>
    <a href="https://github.com/CubeX-MC/Railway/issues"><img src="https://img.shields.io/github/issues/CubeX-MC/Railway?style=flat-square&label=Issues" alt="GitHub Issues"></a>
    <img src="https://img.shields.io/badge/Java-17%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+">
    <img src="https://img.shields.io/badge/Paper-1.18%2B-5D8AA8?style=flat-square" alt="Paper 1.18+">
    <a href="https://github.com/CubeX-MC/Railway/actions/workflows/ci.yml"><img src="https://github.com/CubeX-MC/Railway/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  </p>
  <p>
    <a href="README.md">中文</a>
    ·
    <a href="https://github.com/CubeX-MC/Railway/wiki">Wiki</a>
    ·
    <a href="https://discord.com/invite/7tJeSZPZgv">Discord</a>
    ·
    <a href="https://pd.qq.com/s/1n3hpe4e7?b=9">QQ</a>
    ·
    <a href="https://modrinth.com/plugin/metro-railway">Modrinth</a>
  </p>
</div>

Railway is a Minecraft railway service plugin. Administrators configure lines; riders request arrivals and board the actual arriving vehicles.

Build baseline: Paper/Spigot 1.18+ and Folia 26.1.2 (RW-R01 matrix). Folia is supported by this candidate (`folia-supported: true`).

## Positioning

Operate an ordered line network with stops, transfers and fares. Administrators build the rails and configure services through commands or GUI. Riders request service at a stop and board the arriving vehicle. Railway and Metro cannot be installed together.

## Features

- **Multi-line Network** — Create multiple routes with stops and transfers
- **GUI Administration** — Built-in GUI management
- **Pricing System** — Flat, distance-based, and interval-based fares
- **Permission System** — Per-element trust and ownership
- **Safe Mode** — Protect minecarts from pushing, attacks, and destruction
- **Minecart Portals** — Cross-area and cross-world teleportation
- **Web Map** — BlueMap / Dynmap / Squaremap integration
- **Economy** — Optional Vault support; fares from lines without an owner can be paid into the account named by `economy.account` (empty = destroyed, the old behaviour)
- **Multi-language** — Chinese, English, German, Spanish, and more
- **Line services** — Local virtual schedules, global departures and section travel-time learning

## Basic Concepts

| Concept | Description |
| :--- | :--- |
| **Line** | An ordered list of stops that defines a train route |
| **Stop** | A station area defined by two corner points |
| **StopPoint** | A stopping position and departure direction inside a stop |
| **Transfer** | Connections from one Stop to other Lines |

## Runtime Requirements

| Item | Requirement |
|---|---|
| Server | Paper/Spigot 1.18+ build baseline; validate the chosen runtime before release |
| Java | Java 17 bytecode; use the JDK required by your server |
| Required plugins | None |
| Optional plugins | Vault, BlueMap/dynmap/squaremap, PlaceholderAPI |
| Folia | Supported (RW-R01 isolated Folia 26.1.2-8 matrix; `folia-supported: true`), see `docs/folia-rw-r01-design.md` and `docs/evidence/2026-10-17/` |

## Installation

Put `build/libs/railway-<version>.jar` in the server's plugins directory, start the server, and configure a line. Never deploy the `*-plain.jar`.

## Commands

1. Select the two corners of each station area using the configured selection tool. Create three stops with `/rw stop create a A`, `/rw stop create b B`, and `/rw stop create c C`. Existing stops can use `/rw stop setcorners <stopId>`.
2. Stand on each stopping rail and run `/rw stop setpoint <stopId> <yaw>` with the departure direction aligned to your route.
3. Run `/rw line create demo Demo`, then `/rw line addstop demo a`, `/rw line addstop demo b`, and `/rw line addstop demo c` in order.
4. Run `/rw line enableservice demo`. New lines start with service disabled. The line settings GUI also provides service, headway, dwell, consist and physics controls. Editing headway keeps a disabled line disabled.
5. Inspect `/rw line serviceinfo demo`. Right-click rails in a stop or use the boarding GUI to request an arrival and view ETA, then click the actual arriving cart/model. Requesting ETA does not charge a fare or create a personal cart.

Riders need `railway.use`; owners and trusted administrators manage their lines. Allow enough connected track behind the platform for every car. When route recordings are missing or unreliable, the section conservatively reserves the world's railway network, including conflicts with recorded routes; record a full route to narrow reservations.

For Bayesian learning, set `travel-time.enabled: true` and complete a boarded section journey. By default only riders present for the whole section provide samples; optional unboarded samples use a smaller weight. The legacy `decay-per-day` is a **daily retention factor**: `1.0` disables decay, `0.95` retains 95%, and the bundled `0.05` retains only 5%. Three consecutive similar full journeys can adapt to changed travel times. ETA remains a prediction.

With economy enabled, boarding charges the base only after mounting succeeds. Arrival charges only the unpaid increment under the boarding-time fare/time snapshot, actual traveled distance, and actual completed sections. Leaving or disconnecting settles traveled distance; portal jumps add no distance. Payment failures end the rider's journey. Owner payout failures attempt refunds; ambiguous payments and failed refunds persist in `data/fare-journal.tsv` and block subsequent charges until [reconciled](docs/fare-reconciliation.md).

## Build

```powershell
.\gradlew.bat :Railway:build
.\gradlew.bat :Railway:test
.\gradlew.bat :Railway:jarGate
```

Use PowerShell on Windows.

## Known Boundaries

- Railway and Metro share their package/main class and cannot be installed together.
- This repair candidate has recorded dispatch/fares, three-mode loops, speed/braking, basic 32-car transport and shared visual-model riders; see [verification](docs/repair-verification-2026-10-07.md) for exact scope. Folia support is enabled (RW-R01 matrix). Continuous complex high-speed long consists, graphical/Bedrock interaction and experimental minecart worlds remain open.
- See the [build and runtime verification](docs/repair-verification-2026-10-07.md). Active paid journeys are checkpointed in `data/journeys.yml`; restart preserves unpaid fares through the last durable checkpoint, without replaying ambiguous payments or automatically charging riders.
- TrainCarts is an algorithm reference only, with no runtime bridge/dependency. Reactive uses position control with spacing correction; Leashed adds a rope visual, not physical traction. `physics-lead-kinematic` affects only the Kinematic lead.
- Map features require the corresponding provider plugin.

## Related Documentation

- [Architecture](docs/architecture.md), [compatibility](docs/compatibility.md)
- [Repository plan](../PLAN.md), [changelog](CHANGELOG.md)

---

![](https://bstats.org/signatures/bukkit/Railway.svg)
[![](https://img.shields.io/github/stars/CubeX-MC/Railway?style=social)](https://github.com/CubeX-MC/Railway/stargazers) [![](https://img.shields.io/github/forks/CubeX-MC/Railway?style=social)](https://github.com/CubeX-MC/Railway/network/members)
