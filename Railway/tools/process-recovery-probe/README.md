# Abrupt child JVM recovery probe

Runs the release jar's real `FareJournal` and `JourneyStore` in 11 isolated Java 17 child JVMs.
Each writes a completed checkpoint and, where applicable, a payment phase, then calls `Runtime.halt(73)`.
This bypasses shutdown hooks and normal close/flush; a new JVM loads the files and checks protected payments,
retained unpaid fare, payer locks and a second recovery without additional journal writes.
Directories are unique under ignored `Railway/build/`; existing files and Minecraft processes are untouched.

```powershell
.\Railway\tools\process-recovery-probe\run.ps1 -Jdk 'C:\path\to\jdk17' -ApiJar 'C:\path\to\spigot-api-1.18.2.jar' -Libraries 'C:\path\to\server\libraries'
```

The libraries provide Bukkit YAML dependencies. No server, player, Vault provider or real balance is involved.
This demonstrates recovery after an abrupt process exit at completed persistence boundaries. It does not
simulate power loss, a partial sector write, a provider crash, or termination during an active Minecraft heartbeat.
Preserve the CSV with the candidate SHA-256; all cases must pass. Files remain for inspection.
