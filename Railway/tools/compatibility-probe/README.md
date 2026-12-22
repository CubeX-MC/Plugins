# Isolated runtime compatibility fixture

Compile with Java 17 and Spigot API 1.18.2. Install the candidate Railway jar and this
fixture into a fresh isolated Paper directory, without Vault, CubeXLib or TrainCarts.
Copy only server binaries/libraries and the user's previously accepted EULA; do not
reuse player/world/plugin data or alter an existing server's authentication setting.

```powershell
.\Railway\tools\compatibility-probe\build.ps1 -Jdk '<Java 17 directory>' -ApiJar '<Spigot API 1.18.2 jar>'
```

The fixture runs automatically after enable. It checks acknowledged native/fallback
cart placement, a cross-world zombie passenger, and real `TrainInstance.update` motion
for three modes × 1/4/32 carts, 80 ticks at 0.4 blocks/tick. It removes its ephemeral
line/stop entries, entities and plugin tickets, and restores in-memory settings.
Default leash mobs are temporarily set to PIG, which exists in the oldest supported
runtime. Results: `plugins/RailwayCompatibilityProbe/compatibility.csv`.

Require nine physics rows, both placement rows and `acceptance-failures=0`. Retain
server/Java versions, jar hashes and logs. Stop and remove the probe after validation.
This checks server compatibility and passenger retention; it does not certify client
visuals, all shapes, fares, dispatch, GUI or experimental minecart worlds.
