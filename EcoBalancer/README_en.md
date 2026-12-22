<div align="center">
  <img src="img/ecobalancer.webp" width="112" alt="EcoBalancer Logo">
  <h1>EcoBalancer</h1>
  <p>A smart Minecraft economy plugin that taxes inactive players</p>
  <p>
    <a href="https://github.com/CubeX-MC/EcoBalancer"><img src="https://img.shields.io/github/stars/CubeX-MC/EcoBalancer?style=flat-square&logo=github&label=Stars" alt="GitHub Stars"></a>
    <a href="https://github.com/CubeX-MC/EcoBalancer/network/members"><img src="https://img.shields.io/github/forks/CubeX-MC/EcoBalancer?style=flat-square&logo=github&label=Forks" alt="GitHub Forks"></a>
    <a href="https://github.com/CubeX-MC/EcoBalancer/issues"><img src="https://img.shields.io/github/issues/CubeX-MC/EcoBalancer?style=flat-square&label=Issues" alt="GitHub Issues"></a>
    <img src="https://img.shields.io/badge/Java-17%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+">
    <img src="https://img.shields.io/badge/Spigot%20%2F%20Paper-1.16%2B-5D8AA8?style=flat-square" alt="Spigot / Paper 1.16+">
  </p>
  <p>
    <a href="README.md">简体中文</a>
    ·
    <a href="https://github.com/CubeX-MC/EcoBalancer">GitHub</a>
    ·
    <a href="https://github.com/CubeX-MC/EcoBalancer/issues">Issues</a>
    ·
    <a href="https://modrinth.com/plugin/ecobalancer">Modrinth</a>
  </p>
</div>

EcoBalancer is a smart Minecraft economy plugin that optimizes your server's economy through an intelligent tax system for inactive players. It promotes fair competition, creates an active gaming environment, and provides smart management solutions for your server's economy.

## Key Features

- Automated and configurable tax settings
- Tax revenue saved into a public account
- Configurable **event taxes** (off by default), e.g. a death tax while `keepInventory` is active
- Wealth distribution histogram
- Basic statistics like mean and standard deviation for player balance

![Imgur](https://i.imgur.com/0eXcPeO.gif)

![Imgur](https://imgur.com/L7wagZ9.gif)

## Features

- Automated routine taxing (daily/weekly/monthly) of inactive player accounts
- Customizable deduction rates based on balance classes and activity levels
- Manual taxation commands for on-demand adjustments

**Note**: \
EcoBalancer is currently undergoing testing. We encourage rigorous evaluation before deployment. For bug reports or suggestions, please open an issue.
Also, make sure you remove the old config & language files when updating.

**Prerequisite**: Vault

## Commands

All commands require the `/ecobal` prefix (or alias `/eb`):

### Basic Commands
- `/ecobal help [command]`: List the commands you may use, or show one command. `tax help` and `tax policy help` list the tax subcommands
- `/ecobal reload`: Reload the configuration file
- `/ecobal checkall [filters...]`: Update target players' balances as per configuration settings
- `/ecobal checkplayer <player>`: Update a specific offline player's balance as per configuration settings
- `/ecobal stats <bars> [filters...]`: Show descriptive statistics and wealth distribution histogram
- `/ecobal interval [filters...] [alphabet|balance] [page]`: List the balances of matching players, page by page
- `/ecobal perc <balance> [filters...]`: Show percentile of a specific balance among players
- `/ecobal gui`: Open GUI dashboard/policy menu
- `/ecobal migrate <check|run|backup>`: Check/run migration and create backups
- `/ecobal tax ...`: Manage tax config and policy execution
- `/ecobal tax filter [filters...|clear]`: Show, set or clear the default tax filter; stored in `config.yml`
- `/ecobal tax save`: Save every edited policy
- `/ecobal tax status`: Show the current tax run status
- `/ecobal tax fund`: Show ledger balance, lifetime collected tax, and latest tax run
- `/ecobal tax stats [player]`: Show a player's latest and lifetime tax paid
- `/ecobal policy <list|set|execute>`: Alias routed to tax policy management

### Economic Analysis Commands
- `/ecobal gini [filters...]`: Calculate Gini Coefficient (measure wealth inequality)
- `/ecobal concentration [percentages...] [filters...]`: Wealth concentration analysis, show percentage of wealth held by Top N% players (default: 1%, 5%, 10%, 20%)
- `/ecobal report [operation_id]`: View tax operation report, showing total tax collected, players affected, tax bracket distribution, etc.
- `/ecobal health [filters...]`: Economy health score report
- `/ecobal impact [operation_id]`: Tax impact report for one operation
- `/ecobal trends [days]`: Time-series trend report based on snapshots

### Record Management Commands
- `/ecobal checkrecords [page]`: Show all operation records
- `/ecobal checkrecord <operation_id> [sort] [page]`: Show details of a specific operation
- `/ecobal restore <operation_id>`: Restore a specific operation

**Filters** (`checkall`, `stats`, `interval`, `perc`, `gini`, `concentration`, `health`): `d:N` active within N days, `p:N` at least N hours played, `l:X` / `u:X` lowest / highest balance, `lr:N` / `ur:N` lowest / highest percentile. A condition that cannot be read is refused and nothing runs.

**Alias**: You can use `/eb` instead of `/ecobal`, e.g., `/eb gini` is equivalent to `/ecobal gini`

## Permissions

Core:

- `ecobalancer.command.ecobal`: Main command root
- `ecobalancer.command.*`: Per-subcommand permissions (`checkall`, `checkplayer`, `stats`, `interval`, `perc`, `checkrecords`, `checkrecord`, `restore`, `gini`, `concentration`, `report`, `health`, `impact`, `trends`, `tax`, `migrate`, `reload`)
- `ecobalancer.gui.view`: Open GUI dashboard
- `ecobalancer.gui.admin`: Manage policies in GUI / execute policy
- `ecobalancer.admin`: Admin notifications and migration operations
- `ecobalancer.exempt`: Tax exemption node (if enabled by config)
- `ecobalancer.exempt.policy.<policy>`: Exempt a player from one policy
- `ecobalancer.exempt.operation.<operation>`: Exempt a player from one operation type, such as `checkall`, `checkplayer`, or `policy`

## Configuration (config.yml)

```yaml
language: 'en_US' # Language en_US/zh_CN
info-on-login: true # Show user info on login
record-retention-days: 30 # Record retention days
check-time: "20:00" # Time format is HH:mm
check-schedule:
 type: 'weekly' # Options: 'daily', 'weekly', 'monthly'
 days-of-week: [2, 4, 6] # Monday, Wednesday, Friday (7 = Saturday, 1 = Sunday)
 dates-of-month: [1] # 1st day of each month
deduct-based-on-time: true
# The following two options only take effect when deduct-based-on-time is true
inactive-days-to-deduct: 50 # Days inactive before starting deductions
inactive-days-to-clear: 500 # Days inactive before clearing balance
# Tax brackets for deductions
tax-brackets:
 - threshold: 100000
   rate: 0.001 # Tax rate
 - threshold: 1000000
   rate: 0.01 # Tax rate
 - threshold: null # No limit
   rate: 0.02 # Tax rate
tax-account: true # Whether to use tax account
tax-account-name: 'tax' # Tax account name
tax-exempt:
  enabled: true
  global-permission: 'ecobalancer.exempt'
  policy-permission-prefix: 'ecobalancer.exempt.policy'
  operation-permission-prefix: 'ecobalancer.exempt.operation'
debt-mode: 'skip' # skip, drain, allow-negative
debt-commands:
  - 'broadcast &e%player% &cdoes not have enough money to pay taxes.'
file-logging: true # Write plugin logs under plugins/EcoBalancer/logs/latest.log
require-confirmation: true # Require confirmation for destructive actions
tax-exempt-permission: 'ecobalancer.exempt'
max-deduction-per-player: 0 # 0 = unlimited
min-balance-protection: 0 # 0 = disabled
```

## Tax Ledger and PlaceholderAPI

> **Where tax goes**: `tax-account: false` destroys the money that was collected; when enabled it is paid into the account named by `tax-account-name` (both keys keep their meaning).
> A **refused withdrawal is no longer silent**: that entry is recorded as 0, never reaches the ledger, and leaves a WARNING in the console.
> Money that was taken but could not reach the tax account still counts as paid by the player (it did leave their balance) and also leaves a WARNING to reconcile against.

EcoBalancer records actual tax collected into an internal ledger for `/eb tax fund`, `/eb tax stats [player]`, and tax reports. When PlaceholderAPI is installed, EcoBalancer registers the `ecobal` expansion:

- `%ecobal_tax_fund_balance%`
- `%ecobal_tax_total_collected%`
- `%ecobal_tax_latest_collected%`
- `%ecobal_tax_latest_operation%`
- `%ecobal_player_latest_tax%`
- `%ecobal_player_total_tax%`
- `%ecobal_tax_next_run%`
- `%ecobal_tax_active_policy%`
- `%ecobal_tax_status%`
- `%ecobal_gini%`
- `%ecobal_top1_concentration%`

## Event Taxes (`event-tax`)

Besides scheduled/manual runs, taxes can be attached to **game events**. This version implements
`player_death`; its conditions can require that **keepInventory is active**, i.e. a
"keep-inventory death tax". Every entry lives under `event-tax.entries` in `config.yml` and can be
added or removed without writing a per-tax listener. The master switch and the bundled example
entry are both off by default, so upgrading never starts taxing players silently.

```yaml
event-tax:
  enabled: true # master switch; while false no event listener is registered
  dedupe-window-ticks: 40 # duplicate-event window per (entry, player); 40 ticks ~= 2 seconds
  notify-player: true # notify the taxed player privately by default
  entries:
    death-keep-inventory:
      enabled: true
      source: player_death # the only supported event source
      conditions:
        keep-inventory: true # any | true | false
        pvp-only: false
        worlds: []
        ignored-worlds: []
        permission: ''
        exempt-permission: ''
        min-balance: 0.0
        max-balance: 0.0
      amount:
        type: flat # flat | percent | policy
        flat: 50.0
        percent: 0.0
        policy: '' # when type: policy, the policies/<name>.yml name
        min: 0.0
        max: 0.0
      destination: treasury # destroy | system | treasury
      system-account: '' # required when destination: system (Vault account name)
      debt-mode: inherit # inherit | skip | drain | allow-negative
      notify-player: true
```

Implemented behavior:

- **Conditions**: `keep-inventory` (`any`/`true`/`false`), `pvp-only`, world allow/deny lists,
  a required permission, a per-entry exemption permission, and balance thresholds. Unknown or
  invalid entry configuration is **rejected** (not registered, no tax) with the reason logged;
  the plugin never guesses a rate.
- **Amount**: `flat`; `percent` of the balance (`0.05` = 5%); `policy` reuses the `policies/`
  bracket / max-deduction / min-balance-protection system. `min`/`max` bound the final amount.
- **Destination**: `destroy` deletes the collected money; `treasury` pays it into the existing
  `tax-account-name`; `system` pays it into the entry's own `system-account`. Account-name rules
  match `tax-account-name`.
- **Threading**: the event dispatch thread only captures facts; balance/Vault access runs on the
  player's own thread (inline on the Paper main thread, entity region thread on Folia), and ledger
  writes are asynchronous.
- **Ledger**: every successful collection is written to `tax_ledger` and `records`
  (`operation_type=event`, `policy_name` = entry id), so `/eb tax fund`, `/eb tax stats` and the
  PlaceholderAPI placeholders include event taxes.
- **Mutex**: event taxes share the same run lock as `/eb checkall`; deaths that happen while a batch
  run is in progress are skipped (and logged), so one player is never charged twice concurrently.
- **Duplicates/cancellation**: the same (entry, player) is processed once per
  `dedupe-window-ticks`; `player_death` is not cancellable, and the framework keeps the cancelled
  fact for future cancellable sources.
- **Failures**: a refused or throwing economy provider means no charge and no ledger entry plus a
  console WARNING; money that was taken but could not be routed still counts as paid, is recorded,
  and leaves a WARNING for reconciliation.
- `/eb reload` unregisters/re-registers the event listener from the new configuration; turning the
  master switch off stops event handling entirely.

Config version 6 / language version 8: startup migration merges the new `event-tax` keys and
`messages.event_tax.*` language keys without overwriting operator values
(`/eb migrate run` can also be used manually).

## Migration

- `/eb migrate check`: Show config/lang version status
- `/eb migrate run`: Apply migration then reload config
- `/eb migrate backup`: Create manual backup files

## Troubleshooting

- Vault not found / plugin disabled: verify Vault and an economy provider are installed.
- Commands lag on large datasets: prefer off-peak runs and tune filters (`tax-filters`).
- Missing language strings: run `/eb migrate run` to merge latest language keys.
- No trends data: snapshots are generated periodically; wait until at least one snapshot is created.

## Known Boundaries

With `file-logging` enabled, one handler owns `logs/latest.log`. Startup, re-enabling file logging,
and shutdown archive that file. Archives created in the same minute use separate names; failed
compression retains the uncompressed archive. Turning file logging off through `/eb reload` closes
the handler; enabling it opens a new one.

- Requires Vault and an economy provider; without one the tax features do not work.
- Taxes only touch balances that are visible through Vault, not private currencies of other plugins.
- Event taxes currently have a single source (`player_death`); they are off by default, so a silent
  upgrade never changes player balances.
- On Folia event handling is dispatched to the player's region thread, but the economy provider's own
  region safety is outside this plugin's control (real-server verification items are listed in
  `docs/event-tax-evidence.md`).

## Dependency Upgrade Strategy

- Keep dependency versions pinned in `pom.xml` properties.
- Review updates regularly (especially `sqlite-jdbc`) and run full command/regression checks after upgrades.
- Prefer upgrading one dependency set at a time (build plugins first, then runtime deps) for easier rollback.

[![Forkers repo roster for @CubeX-MC/EcoBalancer](https://reporoster.com/forks/CubeX-MC/EcoBalancer)](https://github.com/CubeX-MC/EcoBalancer/network/members)
[![Stargazers repo roster for @CubeX-MC/EcoBalancer](https://reporoster.com/stars/CubeX-MC/EcoBalancer)](https://github.com/CubeX-MC/EcoBalancer/stargazers)
