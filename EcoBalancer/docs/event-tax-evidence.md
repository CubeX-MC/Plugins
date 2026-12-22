# ECO-C01 事件税框架 — 实施证据

> 任务：共享任务板 `task-2` · 根 `PLAN.md` §4 R2 `ECO-C01` / §5.4
> 日期：2026-10-18 · 插件版本：EcoBalancer `1.2.1` · 环境：Windows 10，PowerShell，JDK 21 toolchain（插件 target 17）
> 设计依据：[event-tax-design.md](event-tax-design.md)（先于实现写定）

## 1. 结论

`ECO-C01` 的完整切片已落地：可配置事件源 / 条件 / 税额 / 去向的框架 + `player_death`
（`keepInventory` 生效的死亡税）。框架复用 `TaxRunService`（运行互斥）、`TaxLedgerService`
（账本）、`TaxTreasury`（Vault 扣款/入账路由）与策略系统，不硬编码"一税一监听"、不提前
下沉 quest、不重造调度/Vault 边界。配置默认关闭，升级不会改变玩家余额。

自动化门槛全绿：

```text
PS> .\gradlew.bat :EcoBalancer:test :EcoBalancer:build :EcoBalancer:jarGate --console=plain
...
BUILD SUCCESSFUL in 1m 9s
exit code 0

# 测试统计（取 build/test-results/test/*.xml）：12 suites / 88 tests / 0 failures / 0 errors / 0 skipped
# jarGate 输出（原文一行）：
[jarGate] EcoBalancer kotlinOptIn=true mode=EMBEDDED unrelocatedKotlin=0 relocatedKotlin=1029 reflectImpl=0 cubexModuleEntries=0 relocatedModuleEntries=158 | ownClasses=290 pluginBytecodeMajors=[61] sharedBytecodeMajor=61
```

产物（本轮最终门槛构建）：`EcoBalancer/build/libs/EcoBalancer-1.2.1.jar`，
`6,496,597` bytes，SHA-256 `351567814D162446AD1A9CFBE887C2A79B21C62A87725B4BA188847E6B2F6A44`。

## 2. 施工前基线

```text
$ git status --short -- EcoBalancer
(空)
$ git rev-parse --short HEAD
5b7893c
```

施工期间只改动 `EcoBalancer/**`；没有执行 `git checkout/reset/stash/clean/commit/push/add`，
没有运行全仓 `build`、没有 `clean`，没有改根文档、其他插件或 `modules/**`。

## 3. 改动文件

### 新增

| 文件 | 内容 |
|---|---|
| `EcoBalancer/docs/event-tax-design.md` | 设计文档：事件源/条件/税额/去向、与定时税关系、线程模型、reload、配置 schema、fail closed、失败语义 |
| `EcoBalancer/docs/event-tax-evidence.md` | 本文件 |
| `EcoBalancer/CHANGELOG.md` | Unreleased：ECO-C01 条目 |
| `src/main/kotlin/org/cubexmc/ecobalancer/event/EventTaxSource.kt` | 事件源枚举（`player_death`）与未知源处理 |
| `.../event/EventTaxDestination.kt` | 去向枚举（`destroy` / `system` / `treasury`） |
| `.../event/EventTaxAmountType.kt` | 税型枚举（`flat` / `percent` / `policy`） |
| `.../event/EventTaxFacts.kt` | 事件不可变事实（cancelled / keepInventory / pvp / world） |
| `.../event/EventTaxConditions.kt` | 条件模型 + `keep-inventory` 三态 |
| `.../event/EventTaxEntry.kt` | 单条目不可变配置 |
| `.../event/EventTaxSettings.kt` | 运行配置、解析结果、reload 报告 |
| `.../event/EventTaxConfigParser.kt` | 严格解析与 fail closed 校验 |
| `.../event/EventTaxCalculator.kt` | 定额 / 比例 / 策略计算 + min-max 包络 |
| `.../event/EventTaxResult.kt` | 处理结果枚举与可观测结果 |
| `.../event/EventTaxRecord.kt` | 记账/通知/监听器注册出口接口 |
| `.../event/EventTaxService.kt` | 核心流水线（条件→免税→去重→余额→税额→债务→互斥→扣款→记账） |
| `.../event/EventTaxListener.kt` | `PlayerDeathEvent` 薄映射（MONITOR 读取最终 keepInventory） |
| `src/test/kotlin/org/cubexmc/ecobalancer/event/EventTaxConfigParserTest.kt` | 20 项配置解析/fail closed 回归 |
| `.../event/EventTaxCalculatorTest.kt` | 5 项计税回归 |
| `.../event/EventTaxServiceTest.kt` | 33 项流水线/线程/互斥/账本守恒回归 |
| `.../event/EventTaxLanguageTest.kt` | 双语语言键覆盖 |
| `src/test/kotlin/org/cubexmc/ecobalancer/utils/EcoBalancerResourceVersionTest.kt` | 打包资源版本号与迁移常量一致性 |

### 修改

| 文件 | 改动 |
|---|---|
| `EcoBalancer.kt` | 创建/绑定事件税服务；`ReloadChain` 新增 `event-tax` 阶段（在 `tax-account` 之后）；记账出口（异步 operation id→`tax_ledger`→`records`）；玩家通知；`destination: system` 专用账户解析；事件税免税判定 |
| `tax/TaxTreasury.kt` | 新增 `Routing`（`Configured` / `Destroy` / `Dedicated`）与 `collect(player, amount, routing)`；原 `collect` 行为不变 |
| `tax/TaxOperationType.kt` | 新增 `EVENT("event")`（记录/免税节点 `ecobalancer.exempt.operation.event`） |
| `tax/DebtMode.kt` | 新增严格解析 `fromConfigOrNull`（事件税要把"没写"和"写错"区分开） |
| `utils/ConfigMigrator.kt` | config 5→6（`MergeConfigDefaultsStep` 合入 `event-tax` 子树）；lang 7→8（合入 `messages.event_tax.*`）；`CURRENT_CONFIG_VERSION=6`、`CURRENT_LANG_VERSION=8` |
| `src/main/resources/config.yml` | `config-version: 6` + 完整 `event-tax` 段（默认关闭；含 `death-keep-inventory` 示例条目，默认关闭） |
| `src/main/resources/lang/en_US.yml` / `zh_CN.yml` | `lang-version: 8` + `messages.event_tax.charged` |
| `README.md` / `README_en.md` | 只写已实现行为：事件税配置、条件/税额/去向/线程/账本/互斥/失败语义；已知边界 |
| `src/test/java/.../TaxTreasuryTest.java` | +2：`Routing.Destroy` / `Routing.Dedicated` |
| `src/test/java/.../EcoBalancerMigrationTest.java` | 版本断言更新为 6/8；+2：v5→v6 合入 `event-tax` 且不覆盖服主值、v7→v8 合入语言键且不改服主文案 |

## 4. 配置与迁移样例

### 4.1 默认资源（`config.yml`，v6）

```yaml
event-tax:
  enabled: false
  dedupe-window-ticks: 40
  notify-player: true
  entries:
    death-keep-inventory:
      enabled: false
      source: player_death
      conditions:
        keep-inventory: true
        pvp-only: false
        worlds: []
        ignored-worlds: []
        permission: ''
        exempt-permission: ''
        min-balance: 0.0
        max-balance: 0.0
      amount:
        type: flat
        flat: 50.0
        percent: 0.0
        policy: ''
        min: 0.0
        max: 0.0
      destination: treasury
      system-account: ''
      debt-mode: inherit
      notify-player: true
```

### 4.2 迁移（v5 → v6，自动化断言）

输入（服主已写的 v5 配置，含自己的 `event-tax` 条目）：

```yaml
config-version: 5
tax-account-name: 'vault_fund'
debt-mode: 'drain'
event-tax:
  enabled: true
  entries:
    operator-entry:
      source: player_death
      amount:
        type: flat
        flat: 123.0
```

迁移后（`versionFiveConfigGainsEventTaxDefaultsWithoutTouchingOperatorValues` 断言）：

- `config-version: 6`；
- `tax-account-name` / `debt-mode` / `operator-entry.amount.flat` 原值保留；
- 新增默认键 `event-tax.entries.death-keep-inventory.*`（`source: player_death`、`flat: 50.0`）；
- 迁移前创建 `backups/migrations/<timestamp>/config.yml`（`MigrationRunner` 既有行为）。

语言 v7 → v8：`/eb migrate run` 或启动迁移合入 `messages.event_tax.charged`，不改服主已写的
`prefix` / `reload_success`（`versionSevenLanguageGainsEventTaxKeysWithoutChangingOperatorText`）。

## 5. 完成条件 → 自动化证据对照

| PLAN 完成条件 | 覆盖测试 |
|---|---|
| 取消事件 | `cancelled event charges nothing` |
| 重复事件 | `duplicate event inside the dedupe window is skipped and charges once`、`a genuinely new death after the dedupe window is taxed again`、`different players are not affected by another player's dedupe window` |
| 免税 | `exempt players are never charged`、`the per-entry exemption permission reaches the exemption check`、`a policy entry passes the resolved policy to the exemption check`、`a required permission gates the entry` |
| 欠款 | `skip debt mode leaves an insufficient balance untouched`、`drain debt mode takes exactly the remaining balance`、`allow-negative debt mode leaves a negative balance when the provider allows it`、`a non-positive balance is never repaired by an event tax` |
| reload 注册撤销 | `reload registers and unregisters exactly one listener`、`invalid config on reload unregisters the listener and reports the rejection`、`reload with a new entry replaces the old entry set`、`shutdown unregisters the listener` |
| Vault 拒付 | `a provider that refuses the withdrawal charges nothing and writes no ledger entry` |
| Vault 异常 | `a provider exception is contained and treated as a failure` |
| 扣到但未入账 | `a provider that accepts the withdrawal but not the deposit still counts the tax as paid` |
| operation id 失败 fail closed | `a failed operation id allocation fails closed before charging` |
| 账本金额守恒 | `charges a flat tax ... and records the exact amount`、`drain debt mode ...`、`the three destinations route money differently and conserve the total`、`a provider that accepts the withdrawal but not the deposit ...`（断言"账本 actualDeduction 之和 = 玩家余额下降之和"） |
| 异步/错误线程 | `events on the wrong thread are scheduled before any balance is read`（调度前不读余额、不扣款；任务在目标线程执行后才扣） |
| 运行互斥 | `a batch run in progress makes event taxes skip instead of double-charging` |
| 条件 | `does not charge when keepInventory was not active`、`the inverse condition also works`、`world whitelist and blacklist are honoured`、`pvp-only entries only tax player kills`、`balance thresholds skip the entry before any charge` |
| 税额 | `EventTaxCalculatorTest`（flat/percent/policy/min-max/missing policy） |
| fail closed 配置 | `EventTaxConfigParserTest` 20 项（未知源/去向/税型/键、非法数值、system 账户、坏 entries、坏 dedupe 窗口） |
| 双语配置/语言键 | `EventTaxLanguageTest`、`EcoBalancerResourceVersionTest` |
| 默认资源可解析 | `bundled config event tax example parses when enabled` |
| README 只写已实现行为 | README/README_en 同步（`event-tax` 段 + 已知边界） |

## 6. 实现要点（与既有边界的复用关系）

- **账本**：扣款成功后异步写 `tax_ledger`（`TaxLedgerService.recordTax`）+ `records`
  （`policy_name=条目 ID`、`operation_type=event`、`is_checkall=false`）；`/eb tax fund`、
  `/eb tax stats`、PlaceholderAPI 与 `/eb report` / `/eb checkrecord` 自动包含事件税。
- **互斥**：与批量运行共用 `TaxRunService` 的同一把锁；批量运行期间事件税跳过
  （`EventTaxOutcome.SKIPPED_BUSY`，`busySkipCount()` 可诊断），保证同一玩家不被并发扣两次。
- **operation id**：取得互斥后、扣款前同步分配（沿用定时税在主线程分配 operation id 的
  既有模式）；分配失败时不扣款（fail closed），保证每笔真实征收都有账本记录。
- **Vault 边界**：三条去向都经 `TaxTreasury` → `cubex-economy` 的 `VaultEconomy`
  （`charge` 的"扣款成功后不回滚 / 入账失败留痕"不变量不变）；`system` 去向在 reload 时
  解析一次专用 `VaultEconomy`，不进入按事件热路径。
- **线程**：监听器只在事件线程捕获事实；余额/权限/Vault/消息经
  `SchedulerUtils.entityRun`（Paper 主线程 `INLINE_WHEN_PRIMARY_THREAD` 原地执行，Folia
  `runAtEntity` 到玩家 region 线程）；账本写入 `runTaskAsync`。
- **不重造**：未新增共享模块 API、未修改 `modules/**`、未新增命令/GUI；`TaxTreasury` 只增加
  一个带默认语义的 `Routing` 入口，原 `collect(player, amount)` 行为未变。

## 7. 未覆盖的真实环境项（必须实服验证，不能由本证据勾选）

1. **真实 Vault provider**：EssentialsX / CMI / XConomy 等真实实现的 `withdrawPlayer` /
   `depositPlayer` 返回值、拒付错误串、异常形态；本证据用可编程假 `Economy` 覆盖语义，
   不替代真实 provider。
2. **真实死亡事件**：`/gamerule keepInventory true` 下死亡 → 余额下降、`tax_ledger` /
   `records` / `/eb tax fund` 三处金额一致；`keepInventory false` 时不扣。需要在 Paper 实服
   完整走一遍（含重启前后账本对账）。
3. **Folia**：事件处理调度到玩家 region 线程后，目标经济插件本身的 region 安全性、
   `EntityScheduler` 在玩家死亡/重生瞬间的可用性；本插件侧只保证"在正确线程调用 Vault"。
4. **真实 `/eb reload`**：运行中改 `event-tax.entries` / 开关后，旧监听器确实撤销、新配置
   立即生效（自动化只验证注册/撤销调用与条目替换）。
5. **真实 `destination: system` 账户**：目标 Vault 账户不存在/只读时的行为与人工核账日志。
6. **纸面配置的服主手改**：真实 `config.yml` 里删除/新增条目后的 reload 行为（自动化覆盖了
   parser 层，未覆盖 Bukkit `FileConfiguration` 在真实文件上的边角形态）。

建议实服步骤（供 Lead/后续验证者）：

```text
1. 安装 EcoBalancer + Vault + EssentialsX；确认 /eb tax status 正常。
2. config.yml: event-tax.enabled=true、entries.death-keep-inventory.enabled=true；
   /eb reload；确认日志出现 "Event tax framework reloaded: enabled=true, entries=[death-keep-inventory]"。
3. /gamerule keepInventory true；记录玩家余额 A；制造一次死亡；
   预期余额 = A - 50，/eb tax fund 的账本余额 +50，records 新增一条 operation_type=event。
4. /gamerule keepInventory false 再死亡一次；预期不扣款（条目条件不匹配）。
5. 把条目 destination 改为 system + system-account 指向测试账户；重复步骤 3；
   预期玩家余额下降、system 账户 +50、税金账户不变。
6. /eb reload 关闭 event-tax 后再死亡；预期不再收税。
```

## 8. 风险与回退

| 风险 | 说明 / 缓解 |
|---|---|
| operation id 同步分配在玩家线程 | 与既有批量运行的分配模式一致；若 DB 繁忙最坏阻塞该玩家区域线程至多 SQLite busy timeout（10s）。缓解：`dedupe`/条件在分配前尽量过滤；若实服观测到卡顿，可改为异步预分配 + 失败重试（需重新论证"先扣款后记账"窗口） |
| 批量运行期间死亡税被跳过 | 设计取舍（互斥优先于"必收"），日志与 `busySkipCount()` 可查；批量运行通常只有数秒 |
| `tax_fund_balance` 对 destroy/system 去向也累加 | 与 `tax-account: false` 时定时税的既有语义一致；差值即"未进国库"的审计线索（设计文档 §6） |
| 事件税默认关闭 | 升级静默不改变余额；README/CHANGELOG 明示开启方式 |
| 事件线程 → region 线程的一次调度延迟（Folia） | 扣款在下一 tick 的玩家线程执行；死亡瞬间实体仍可用，失败按"调度失败 = 不扣款"处理 |
| DB 写失败无法回滚已扣款 | 与既有定时税相同的取舍；`DatabaseUtils` 记 `SEVERE`，账本一致性依赖人工核账 |

**回退**：本改动没有数据 schema 变更（未新增表/列）。回退到旧 jar 后：

- 旧版会忽略 `event-tax` 配置段（不注册监听器、不收税）；
- `config-version: 6` / `lang-version: 8` 会被旧版视为"文件版本高于目标"而跳过迁移
  （`MigrationRunner` 的既有保护），不会回写破坏；
- 已产生的事件税 `records` 行（`operation_type=event`）与 `tax_ledger` 行可被旧版的
  报告/账本命令读取（旧版不按 operation_type 过滤），如不需要可人工清理；
- 若要完全恢复旧行为：删掉 `event-tax` 段并把 `config-version` 改回 5、`lang-version` 改回 7
  即可（不必须）。

## 9. 复现命令

```powershell
# 定向测试（88 项）
.\gradlew.bat :EcoBalancer:test --console=plain

# 完整门槛（本证据 §1 的结果）
.\gradlew.bat :EcoBalancer:test :EcoBalancer:build :EcoBalancer:jarGate --console=plain
```

产物：`EcoBalancer/build/libs/EcoBalancer-1.2.1.jar`
（`6,496,597` bytes，SHA-256 `351567814D162446AD1A9CFBE887C2A79B21C62A87725B4BA188847E6B2F6A44`；
`*-plain.jar` 不部署）。该哈希对应 2026-10-18 本轮最终门槛构建。
