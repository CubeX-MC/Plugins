# Actual opposite-line resource probe

This test-only plugin creates two unrecorded lines sharing the same straight track,
in opposite directions. Each has four cars; Kinematic, Reactive and Leashed run in
turn. Explicit calls use the production spawner; the real LineServiceManager
heartbeat drives both journeys (the observer never updates a train manually).

The second service attempts to spawn on every occupied tick and must remain empty
until the first train reaches its terminal and the whole consist is cleaned up.
It then spawns, completes the reverse trip and releases its resources. Each case
must have one spawn per service and zero minecarts after two cleanup ticks.
No route was recorded: this verifies conservative world-network serialization,
not fine-grained simultaneous reservations on disjoint recorded sections.

Build `build.ps1 -Jdk <Java17-directory> -ApiJar <Spigot-1.18.2-api.jar>` after building Railway.
Install only Railway and `build/service-resource-probe.jar` in a disposable
localhost Paper server under ignored `Railway/build/`. The fixture creates a
separate void world with structures disabled, restores its temporary physics
setting, removes its in-memory line/stop IDs and tickets, then stops normally.
Results: `plugins/RailwayServiceResourceProbe/service-resources.csv`.

Blocked spawns intentionally emit the production warning on each attempt; this
retry cadence is test stress, not ordinary dispatch cadence. Preserve logs/CSV.
The initial ordinary-world fixture counted two natural mineshaft minecarts at
y15/y16; the void world avoids confusing those with train leaks. No natural
entities were deleted to make the check pass. No player, Vault provider, GUI,
Bedrock client, recorded-route concurrency or performance certification is involved.
