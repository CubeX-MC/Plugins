# Isolated Minecraft startup recovery probe

This test-only plugin deliberately halts an **isolated Minecraft JVM** after writing
11 distinct production JourneyStore/FareJournal checkpoints. On the next two boots
it observes Railway's own `onEnable` recovery; it does not invoke recovery itself.
Known unpaid fares remain due, paid/ambiguous operations are protected, payer locks
match the journal, and a second startup must leave the journal byte-for-byte unchanged.

Build `build.ps1 -Jdk <Java17-directory> -ApiJar <Spigot-1.18.2-api.jar>` after building Railway.
Create a fresh server directory under `Railway/build/`, copy only local server binaries,
libraries/cache/versions and an already accepted EULA. Install only the candidate
Railway jar and `build/server-recovery-probe.jar`; bind localhost on an unused port.
Create `isolated-recovery-fixture.marker` in that directory. Start Java with
`-Drailway.recovery.fixture=true` and that directory as the working directory.

The first boot executes `Runtime.halt(73)` without plugin shutdown. Restart twice
with the same files: both subsequent boots validate and stop normally. Results are
`plugins/RailwayServerRecoveryProbe/server-recovery.csv` and `second-startup.txt`.
Retain each startup log. Start another run in a new directory rather than editing
the phase marker or deleting only some journal/checkpoint files.

The plugin refuses to run without explicit arming or with additional plugins.
Never install it on an existing test/production server. There is no Vault provider
or actual money transfer in this fixture. It tests completed durable writes and
production startup recovery, not a crash inside an economy call, power loss,
partial-sector writes or recovery of player/provider balances.
