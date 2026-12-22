# Changelog

## Unreleased

- **Mistyped filters no longer tax everybody (2026-12-22)**: `/ecobal checkall d30`, `d:0` or `l:abc` used to ignore the bad condition and run for all players. Commands now refuse it and change nothing. A mistyped `tax-filters` in `config.yml` skips the run and logs the reason; **check that setting before upgrading**.
- **Policies are saved completely (2026-12-22)**: `routine` and `composition` were lost on save, so a manual-only policy became automatic after a restart. `/ecobal tax save` now writes every edited policy, not only the active one, and reports failures. Saving `default` no longer drops other policies stored in the same file.
- **`/ecobal tax filter` (2026-12-22)** shows the current filter without arguments, stores the new one in `config.yml`, and accepts `clear`.
- **Help, usage and typo correction (2026-12-22)**: `/ecobal help [command]` lists only what the sender may run, players can click a line to fill it in, a wrong argument shows the usage of that one command, and a mistyped subcommand gets one suggestion. Command names and permission nodes are unchanged. `tax help` and `tax policy help` list the nested commands. Language v9 corrects bundled texts that named commands which do not exist; edited texts are kept.
- `/ecobal trends` and `/ecobal migrate check` are fully localized.
- Checked on Paper 26.4.1 build 83 (alpha) and Folia 26.3: enable, a set of console commands, reload and shutdown.

- **File logger lifecycle (2026-10-20, `ECO-L01`)**: the first configuration load now owns the single file handler; startup no longer opens a second handler while rotating the first one's locked file. Cleanup is bound before configuration can open a log. Reload toggles close/reopen one handler, same-minute archives receive unique names, and failed compression retains the uncompressed log. No tax, ledger or config semantics changed. See [verification](docs/file-logger-verification-2026-10-20.md).

- **Event tax framework (2026-10-18, `ECO-C01`)**: configurable event sources, conditions,
  flat/percentage/policy amounts and destroy / system / treasury destinations under
  `event-tax.entries`, so new game-event taxes are added by config instead of a per-tax listener.
  The delivered slice is a `player_death` tax that can require `keepInventory` to be active.
  Event taxes reuse the scheduled-tax run mutex (`TaxRunService`), ledger (`TaxLedgerService`) and
  Vault routing (`TaxTreasury`); balance/Vault access stays on the player's own thread and ledger
  writes are asynchronous. Refused or throwing providers charge nothing and record nothing; a missing
  operation id fails closed before charging. Config v5→v6 merges the new `event-tax` keys and lang
  v7→v8 merges `messages.event_tax.*` without overwriting operator values. The framework and the
  bundled example entry are off by default. Design: [event-tax-design.md](docs/event-tax-design.md),
  evidence: [event-tax-evidence.md](docs/event-tax-evidence.md).
