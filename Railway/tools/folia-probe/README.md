# Folia transport fixture

This test-only plugin embeds the candidate's classes and replaces its descriptor with
`RailwayFoliaTransportProbe`. It does **not** enable Railway's service lifecycle or change
the release jar's Folia support declaration.

Use an isolated Folia 26.1.2 instance. The fixture creates rails and nonpersistent carts/pigs
at dedicated distant coordinates, uses only regional/entity schedulers for world state,
and removes its entities and plugin chunk tickets before completing. Do not install it on
a production world.

```powershell
.\gradlew.bat :Railway:shadowJar
.\Railway\tools\folia-probe\build.ps1 -TestServer '<isolated Folia directory>' -Jdk '<Java 25 directory>'
```

Copy `Railway/build/folia-transport-probe.jar` into the stopped isolated server's `plugins`
directory, start it with `pause-when-empty-seconds=-1`, and wait for
`[FoliaTransportProbe] complete`. The CSV is under
`plugins/RailwayFoliaTransportProbe/transport-folia-26.1.2.csv`.

Coverage: shipped `EntityMotionDriver` position acknowledgements for 1/4/32 carts,
passenger retention, independent regional rail capture, asynchronous region/world
handoff, runtime ownership checks, and native entity retirement callbacks. This is
transport infrastructure evidence; it does not cover service dispatch, passenger fares,
model/leash actors, reload, or Railway plugin enable/disable on Folia.
