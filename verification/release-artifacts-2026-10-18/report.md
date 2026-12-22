# REPO-V01 candidate artifact audit

Generated: 2026-10-18 10:20:41 -04:00
Repo root: `C:\Users\Angus\Desktop\MC server\plugins`

This is the jarGate-independent manual check required by root `PLAN.md` §6 `REPO-V01`.
Re-run after any candidate rebuild; every row records the jar hash so a later package cannot reuse old evidence.

## Candidate jars

| Plugin | Jar | Bytes | SHA-256 | Verdict |
|---|---|---:|---|---|
| BookLite | booklite-0.1.0.jar | 6272587 | `049DBE167AB0B3245F65F641638B805317A441ED6DAB1E25E14E743CA4D867E0` | OK |
| FAWEReplacer | FAWEReplace-1.0.4.jar | 2924527 | `5BAE168CA3DE8B370657A2DE825E6E8DDCCD670676DC0193418276A396B0B824` | OK |
| MountLicense | mountlicense-0.1.0.jar | 2993300 | `D5E53AE5B91B909678CC02CD48B2913CC572F7D822D66B2EFCC4A55984571E1A` | OK |
| Contract | contract-0.1.0.jar | 2732275 | `061BBE29EB3DCEDDF7FCC7AEFD14A99838299289F2F977698AE3DE64D75AC869` | OK |
| EcoBalancer | EcoBalancer-1.2.1.jar | 6496597 | `351567814D162446AD1A9CFBE887C2A79B21C62A87725B4BA188847E6B2F6A44` | OK |
| RuleGems | RuleGems-1.1.1.jar | 8290561 | `FCCB57E6DDBE6C546ADA15D60D559A6F90FAE0278DCC74F999BEF89715D7A0CE` | OK |
| Metro | metro-1.1.9.jar | 5780256 | `F7EC3118B5F3BA8529619693CE19CEE301FAF1AED5E48D838AB3785B8FC97462` | OK |
| Railway | railway-0.4.0.jar | 6266809 | `70699FDF8155A6B3BFF14D5501CCE2C22658FAE69378CA3FB0994332CFE3DDA2` | OK |
| Regions | regions-0.1.0.jar | 3241759 | `A884272A6AA835D5D4844856A89CB2B697FD9D2F7EB591497EB61C6228B4DB86` | OK |
| StateCharge | statecharge-0.1.0.jar | 2284493 | `BE907C32ABD1D9DBAD27DFCC66D26D52EC399D99BEC6B72E18F2A3D18955FE48` | OK |
| Clarity | Clarity-1.0.0.jar | 1999712 | `27ED5C891A181029710DE30EA3056D8F0B70D73EC84429DC69F90C12C473A4F7` | OK |
| Reputations | Reputations-1.0.0.jar | 2017447 | `9366127AA63758998B56D0FE2A69C2BA4BCE81B36BE51286FE63494DE84D790A` | OK |
| CubeXLib | CubeXLib-0.1.0.jar | 5203009 | `9DCE9EBEE3417F0A01A8ED04009C6EA2F265A6F1C98EB2561663ECB6548FD8A2` | OK |

## plugin.yml content

| Plugin | version | main | api-version | depend | softdepend | folia-supported | commands | permissions | packaged resources |
|---|---|---|---|---|---|---|---:|---:|---|
| BookLite | 0.1.0 | `org.cubexmc.booklite.BookLitePlugin` | 1.18 |  |  |  | 1 | 13 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| FAWEReplacer | 1.0.4 | `org.cubexmc.fawereplace.FAWEReplace` | 1.20 | WorldEdit |  |  | 1 | 1 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| MountLicense | 0.1.0 | `org.cubexmc.mountlicense.MountLicensePlugin` | 1.18 |  |  |  | 1 | 11 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| Contract | 0.1.0 | `org.cubexmc.contract.ContractPlugin` | 1.18 | Vault | Essentials,CMI,EssentialsX,Reputations,PlaceholderAPI | true | 1 | 21 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml templates.yml |
| EcoBalancer | 1.2.1 | `org.cubexmc.ecobalancer.EcoBalancer` | 1.16 | Vault |  | true | 1 | 25 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| RuleGems | 1.1.1 | `org.cubexmc.RuleGems` | 1.16 |  | LuckPerms,Vault,QuickShop-Hikari,CoreProtect |  | 1 | 17 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| Metro | 1.1.9 | `org.cubexmc.metro.Metro` | 1.18 |  |  | true | 0 | 7 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| Railway | 0.4.0 | `org.cubexmc.metro.Metro` | 1.18 |  |  | true | 0 | 7 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| Regions | 0.1.0 | `org.cubexmc.regions.RegionsPlugin` | 1.21.11 |  | Lands,RuleGems,Contract | true | 0 | 24 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml templates.yml |
| StateCharge | 0.1.0 | `org.cubexmc.statecharge.StateChargePlugin` | 1.21 | Vault | Essentials,CMI,EssentialsX | true | 1 | 8 | plugin.yml config.yml lang/zh_CN.yml lang/en_US.yml |
| Clarity | 1.0.0 | `org.cubexmc.clarity.ClarityPlugin` | 1.21 |  |  |  | 1 | 1 | plugin.yml config.yml |
| Reputations | 1.0.0 | `org.cubexmc.reputations.ReputationsPlugin` | 1.18 |  | PlaceholderAPI |  | 1 | 2 | plugin.yml config.yml |
| CubeXLib | 0.1.0 | `org.cubexmc.cubexlib.CubeXLibPlugin` | 1.18 |  |  |  | 0 | 0 | plugin.yml |

## Four manual checks

`bStats` = registered id in source of truth (checklist value), and whether a packaged bStats/Metrics class exists.
`SQLite` = expected vs actual `org/sqlite/**` entries; `native` = `org/sqlite/native/**` entries.
`Adventure` = raw `net/kyori/**` entries vs relocated kyori entries. Server-provided plugins must have 0 raw and 0 relocated.
`Kotlin` = raw `kotlin/**` entries (all embedded plugins must be 0; CubeXLib LIB mode is the only allowed carrier).

| Plugin | bStats id | bStats class | SQLite expected | org/sqlite | native | Adventure mode | net/kyori | relocated kyori | raw kotlin |
|---|---|---|---|---:|---:|---|---:|---:|---:|
| BookLite | 31451 | yes | required | 146 | 14 | relocated | 0 | 541 | 0 |
| FAWEReplacer | 28977 | yes | absent | 0 | 0 | relocated | 0 | 541 | 0 |
| MountLicense | 31450 | yes | absent | 0 | 0 | relocated | 0 | 541 | 0 |
| Contract | 31491 | yes | absent | 0 | 0 | none | 0 | 0 | 0 |
| EcoBalancer | 20269 | yes | required | 151 | 14 | relocated | 0 | 541 | 0 |
| RuleGems | 27483 | yes | required | 152 | 14 | relocated | 0 | 552 | 0 |
| Metro | 25825 | yes | absent | 0 | 0 | relocated | 0 | 639 | 0 |
| Railway | 25825 | yes | absent | 0 | 0 | relocated | 0 | 639 | 0 |
| Regions | n/a | no | absent | 0 | 0 | none | 0 | 0 | 0 |
| StateCharge | n/a | no | absent | 0 | 0 | none | 0 | 0 | 0 |
| Clarity | 31800 | yes | absent | 0 | 0 | none | 0 | 0 | 0 |
| Reputations | 31877 | yes | absent | 0 | 0 | none | 0 | 0 | 0 |
| CubeXLib | n/a | no | required | 151 | 14 | none | 0 | 0 | 1029 |

## Notes / known edges

- bStats ids were read from source of truth: `BookLite 31451`, `FAWEReplacer 28977`, `MountLicense 31450`, `Contract 31491`, `EcoBalancer 20269`, `RuleGems 27483`, `Metro/Railway 25825` (shared Metro.BSTATS_PLUGIN_ID / Railway seed), `Clarity 31800`, `Reputations 31877`. Regions / StateCharge / CubeXLib have no registered bStats id (StateCharge is tracked by `SC-D01`; no row claims one).
- Numeric bStats ids are not reliably recoverable from bytecode constants in every build, so the expected id is the documented source of truth and the audit verifies the packaged metrics class exists. Manual backend-name check stays in each release checklist.
- `Resources` only checks the canonical resource names. A plugin without `lang/` (Clarity, Reputations) or `templates.yml` correctly shows fewer entries; consult its README for the authoritative list.
- This audit does not replace startup/runtime evidence; see `verification/server-smoke-2026-10-18/report.md` and each plugin release checklist.

