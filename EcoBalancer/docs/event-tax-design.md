# EcoBalancer 事件税框架设计（`ECO-C01`）

> 状态：v1（2026-10-18）· 对应根 `PLAN.md` §4 R2 `ECO-C01` 与 §5.4
> 本文先于实现写定，作为配置 schema、失败语义与线程规则的唯一依据。
> 实现证据见 [`event-tax-evidence.md`](event-tax-evidence.md)。

## 1. 目标与非目标

**目标**：让税收不止"定时/交易"，而能挂在**游戏事件**上。服主在 `config.yml` 的
`event-tax.entries` 下增删条目即可定义"某个事件 + 条件下收多少税 + 钱去哪"，
**不需要为每一种税写一个监听器**。本版交付一个完整切片：

- 事件源：`player_death`（玩家死亡）；
- 条件包含 `keep-inventory`，因此可直接表达"**keepInventory 生效时的死亡税**"；
- 税额：定额 / 税率 / 复用既有策略（bracket）；
- 去向：`destroy`（销毁）/ `system`（专用系统账户）/ `treasury`（既有税金账户）。

**非目标（本版不做）**：

- 不新增事件源（框架按"源 → 事实 → 条件 → 税目"分层，新增源只加枚举 + 一个事件映射，
  不需要再写一个"税"）；
- 不把 quest / 任务系统提前下沉或耦合进来；
- 不重造调度：Vault、实体、DB 访问继续走现有 `SchedulersUtils` / `cubex-scheduler` 边界；
- 不改账本表结构，不绕过 `TaxLedgerService` 直接改余额。

## 2. 总体结构

```
Bukkit 事件
  └─ EventTaxListener            （只有一层薄映射：事件 → EventTaxFacts）
       └─ EventTaxService        （按平台把后续处理调度到玩家所属线程）
            ├─ EventTaxFacts     （不可变事实：cancelled / keepInventory / pvp / world …）
            ├─ EventTaxEntry[]   （reload 时解析出的不可变配置）
            │    ├─ EventTaxConditions （世界/权限/keepInventory/pvp/余额门槛）
            │    └─ amount (flat / percent / policy) → EventTaxCalculator
            ├─ TaxRunService     （复用同一把运行互斥锁，避免与定时批量互斥冲突）
            ├─ TaxTreasury       （复用既有 Vault 封装 + 入账路由）
            └─ EventTaxRecorder  （异步：operation id → tax_ledger → records）
```

**不硬编码"一税一监听"**：`EventTaxListener` 不包含任何具体税目、条件或税率，只把
`PlayerDeathEvent` 翻译成 facts 交给 `EventTaxService`；后者遍历配置里的条目。
第二个 `player_death` 条目（例如"PvP 死亡附加税"）只加配置，不加类。

## 3. 事件源

| config 值 | 状态 | 事实 | 备注 |
|---|---|---|---|
| `player_death` | ✅ 本版实现 | `keepInventory`、`pvpKill`（`Player#getKiller() != null`）、`worldName`、`cancelled=false` | `PlayerDeathEvent` 在 Bukkit/Paper/Folia 都不是可取消事件，`cancelled` 恒为 false；框架仍保留该字段，未来可取消的源直接接上 |
| 其他值 | ❌ 本版不支持 | — | 配置写未知源 → **条目被拒绝**并在 reload 日志中 `SEVERE`（fail closed） |

扩展一个新源的最小改动（本版不实现）：`EventTaxSource` 加枚举值 + `EventTaxListener`
加一个事件映射方法 + 写清该源能提供哪些事实。税目/条件/去向逻辑完全复用。

### 3.1 keepInventory 语义

`PlayerDeathEvent#getKeepInventory()` 是**事件对象上的最终值**。监听器注册在
`EventPriority.MONITOR`，因此在所有改写该值的插件之后读取，得到的就是本次死亡实际
生效的 keepInventory 状态。`conditions.keep-inventory` 的三种取值：

- `any`（缺省）：不看 keepInventory；
- `true`：只有 keepInventory **生效**时才收（PLAN 示例用的就是这个）；
- `false`：只有 keepInventory **不生效**时才收。

## 4. 条件（`conditions`）

全部条件与条目之间的关系是 **AND**；未知条件键会**拒绝该条目**（防止手滑把
`keep-inventory` 拼错后条件被静默忽略、变成无条件收税）。

| 键 | 类型 | 缺省 | 语义 |
|---|---|---|---|
| `keep-inventory` | `any` / `true` / `false` | `any` | 见 §3.1 |
| `pvp-only` | boolean | `false` | 仅当 `Player#getKiller()` 非空（被玩家击杀） |
| `worlds` | string list | `[]` | 白名单；空 = 所有世界。世界名大小写敏感（与 Bukkit 一致） |
| `ignored-worlds` | string list | `[]` | 黑名单；优先于白名单 |
| `permission` | string | `''` | 玩家**必须**拥有该权限才收；空 = 不要求 |
| `exempt-permission` | string | `''` | 该条目的免税权限（在全局免税之外） |
| `min-balance` | double ≥ 0 | `0` | >0 时余额低于它不收 |
| `max-balance` | double ≥ 0 | `0` | >0 时余额高于它不收（0 = 无上限） |

免税判定顺序（任一命中即 `EXEMPT`，不扣款、不写账本）：

1. `config.yml` 的 `tax-exempt.enabled=false` 时跳过所有免税（与定时税一致）；
2. 全局免税权限 `tax-exempt.global-permission`；
3. 条目引用策略（`amount.type: policy`）的 `exempt-permission`；
4. `ecobalancer.exempt.operation.event`（复用既有 operation 免税机制，`TaxOperationType.EVENT.configKey = event`）；
5. 条目自己的 `conditions.exempt-permission`。

条件检查都在读取余额之前（世界/权限/keepInventory/pvp），余额门槛在读取余额之后。

## 5. 税额（`amount`）

| `type` | 必填 | 计算 |
|---|---|---|
| `flat` | `flat > 0` | 定额扣除 `flat` |
| `percent` | `percent > 0` | `balance * percent`（`0.05` = 5%），有限数 |
| `policy` | `policy` 非空 | 复用 `policies/<name>.yml` 的 `TaxPolicy.calculateTax(balance)`：bracket、`max-deduction`、`min-balance-protection`、`composition` 全部照旧生效 |

可选 `min` / `max`（都 ≥0，`0` = 不启用）对**最终税额**做包络（先 max 后 min）。
`policy` 在事件发生时按名字解析：策略被删/改名后条目**fail closed**（本次不收税）并打一条
节流 WARNING，而不是悄悄按 0 收。策略解析发生在运行时是因为 `/ecobal reload` 不重载策略，
`/eb tax reload` 才重载；条目在 reload 时只记录"引用了哪个策略"，不缓存 `TaxPolicy` 对象。

税额算出后仍可能被欠款语义截断（§7）。

## 6. 去向（`destination`）

| 值 | 语义 | 实现 |
|---|---|---|
| `destroy` | 扣款后不入账，货币销毁 | `VaultEconomy.withdraw`（`TaxTreasury.Routing.Destroy`） |
| `system` | 扣款后转进**专用系统账户** | 该条目在 reload 时解析出一个独立 `VaultEconomy`，入账目标 `EconomyAccount.RawName(system-account)`（名字原样交给 Vault 的 name 重载，与 `tax-account-name` 同一调用） |
| `treasury` | 与定时税**同一个**税金账户 | 复用 `TaxTreasury.collect`，即 `tax-account` / `tax-account-name` 的现有路由 |

规则：

- `treasury` 遵循既有 `tax-account` 开关：`tax-account: false` 时等同销毁（这就是现有
  "关闭税金账户 = 税直接销毁"的语义，事件税不另外发明一套）。
- `system` 的 `system-account` 必填；名字语法用 `EconomyAccount.parse("name:<name>")` 校验
  （非空、无空格、长度上限）——**写错就拒绝条目，绝不让钱进一个猜出来的账户**。
  账户解析（`hasAccount`）在 reload 做一次，不进入按事件的热路径。
- 去向只影响"钱进了哪里"；`tax_ledger` / `records` / `player_tax_totals` /
  `server_tax_stats` 的记账口径与定时税完全一致（见 §8）。**注意**：`tax_fund_balance`
  沿用现有语义（累加所有征收），所以 `destroy` / `system` 去向会让 `/eb tax fund` 的
  "账本余额 vs Vault 税金账户余额"出现差值——这与 `tax-account: false` 时定时税的既有
  行为属于同一类，差值本身就是"这部分税没有进国库"的审计线索。

## 7. 欠款与余额语义（`debt-mode`）

`debt-mode: inherit`（缺省）= 用 `config.yml` 全局 `debt-mode`；全局也是 `inherit` 时按 `skip`。

| 情形 | `skip` | `drain` | `allow-negative` |
|---|---|---|---|
| `0 < balance < requested` | `INSUFFICIENT_BALANCE_SKIPPED`，不扣款、不记账 | 扣到 0，`DRAINED_TO_ZERO` | 扣 `requested`（经济插件允许负余额时 `TAXED`，否则 `ECONOMY_FAILED`） |
| `balance <= 0` | 一律 `ZERO_DEDUCTION`（reason `non_positive_balance`），**不修复负余额**——负余额修复是定时税的职责，事件税不越权 | 同左 | 同左 |
| 玩家没有 Vault 账户 | `NO_ACCOUNT`，跳过 | 同左 | 同左 |

`actualDeduction` 是**真实从余额里扣掉的金额**。只有它 > 0 才写账本（与
`TaxLedgerService.recordTax` 的既有规则一致），因此"账本金额之和 = 玩家余额下降之和"
永远成立（在 Vault 返回值可信的前提下）。

## 8. 与定时税共用执行生命周期

- **运行互斥**：事件税与 `/ecobal checkall`、`/ecobal checkplayer`、策略执行共用
  `TaxRunService` 的同一把 `AtomicBoolean` 锁（`trigger = TaxOperationType.EVENT`）。
  事件到达时若已有批量运行在进行，事件税**跳过**（`SKIPPED_BUSY`，日志计数），
  不排队、不重试。理由：账本/余额只有一把锁才能保证"同一玩家不会被并发扣两次"；
  批量运行通常只持续数秒，跳过的代价是可解释的、且不会扣错钱。
- **operation id**：事件税先取得运行互斥（`TaxRunService.state` 里的 operationId 在事件处理
  期间为 `-1`，事件税的 operation id 以账本/记录为准），再**同步**调用
  `DatabaseUtils.getNextOperationId(..., isCheckAll=false)` 分配真实操作号。分配失败
  （返回 -1）时**fail closed：不扣款**并 `SEVERE`，保证"每一笔真实征收的税都有账本记录"。
  定时税本来就在主线程分配 operation id，这里沿用同一模式；分配放在互斥之后，避免批量
  运行期间制造无记录的孤儿 operation 行。
- **账本**：扣款成功后异步写入 `tax_ledger` + `player_tax_totals` + `server_tax_stats`
  （`TaxLedgerService.recordTax`），并用 `DatabaseUtils.saveRecord` 写 `records`
  （`policy_name = 条目 ID`、`operation_type = event`），因此 `/eb tax fund`、
  `/eb tax stats`、`/eb report`、`/eb checkrecord`、PlaceholderAPI 占位符都会包含事件税。
- **账本写失败不回滚扣款**：钱已经离开玩家；不写一条不存在的税，与定时税同策略。
  DB 写失败会留下 console `SEVERE`（`DatabaseUtils` 既有行为）。

## 9. 线程模型（Paper / Folia / 异步事件）

规则只有一条：**Vault、实体、玩家权限、消息只能在事件线程/事件所属实体线程访问；
SQLite 与账本写入走异步任务。**

- `EventTaxListener` 在事件分发线程上只做**纯数据捕获**（`keepInventory`、`killer`、
  `world.name`、`player` 引用），不读余额、不调用 Vault。
- 捕获后统一交给 `EventTaxService.dispatchOnEntityThread`：
  默认实现 `SchedulerUtils.entityRun(plugin, player, task, 0, -1)`——
  - Spigot/Paper 主线程：`LegacySchedulerAdapter` 的 `INLINE_WHEN_PRIMARY_THREAD` 让任务
    **原地执行**（零延迟、零行为变化）；
  - Folia：`cubex-scheduler` → FoliaLib `runAtEntity`，任务调度到该玩家所属 region 线程；
  - 任何平台上的延迟/异步派发都因此落到正确线程，而不是在"错误线程"上碰 Vault。
- 线程切换后重新读取余额（不缓存事件线程的旧值），再执行条件 → 计算 → 扣款。
- 账本/记录写入用 `SchedulerUtils.runTaskAsync`（`LegacySchedulerAdapter.asyncRun`），
  异步任务里只碰 `OfflinePlayer` 的稳定标识（UUID/名字）和 DB，不碰实体/世界。
- 玩家通知消息在实体线程发出；玩家已离线/不可见时静默跳过。
- **Folia 边界**：Vault 经济提供方是否 region-safe 不在本插件控制范围内。本框架保证
  "在玩家所属线程调用 Vault"，但真实 Folia + 某经济插件的组合仍需实服验证（见证据文档）。

## 10. 取消与重复事件

- `EventTaxFacts.cancelled = true` → 该事件的所有条目跳过（`SKIPPED_CANCELLED`），不扣款、
  不记账、不写去重标记。`player_death` 本身不可取消，此路径为未来可取消事件源准备。
- **重复事件**：同一 `(条目, 玩家)` 在 `dedupe-window-ticks`（缺省 40 tick ≈ 2s）内只处理
  一次，后续为 `SKIPPED_DUPLICATE`。用于防御"监听器被注册两次""两个插件重复 fire
  同一事件""reload 期间两条链路都收到同一事件"。窗口按**墙钟毫秒**计算
  （`ticks × 50`），不依赖 Folia 的 tick 计数。
- 去重标记在"已处理"后写入（被扣款、拒付、免税、余额不足都算处理过；`SKIPPED_BUSY`
  与 `SKIPPED_CANCELLED` 不写），因此重复事件既不会双扣，也不会漏掉真正的第二次死亡
  （窗口可调小）。
- reload 时旧监听器先撤销再按新配置注册（§11），不会出现"新旧两个监听器同时收税"。

## 11. reload 注册 / 撤销

`config.yml` 的 `event-tax` 由 `ReloadChain` 的 `event-tax` 阶段应用（在 `tax-account`
之后，因为 `treasury` 去向依赖税金账户先解析好；任一步失败按既有 `ABORT` 策略中止）：

1. 解析 `event-tax`（§12）；解析失败的条目被丢弃并记录 `SEVERE`，其余条目照常生效；
2. 先 `unregister` 旧监听器（`HandlerList.unregisterAll(listener)`）；
3. `event-tax.enabled=true` 且至少有一个有效条目 → 注册新监听器；否则不注册
   （关闭总开关 / 全部条目非法 = 不监听、零开销）；
4. 日志一行摘要：`enabled`、有效条目数、被拒绝条目数、每个条目的 `source`。

`/ecobal reload` 与启动走同一条 `loadConfiguration()` 链，行为一致。

## 12. 配置 schema 与版本迁移

```yaml
event-tax:
  enabled: false                        # 总开关；false = 不注册监听器
  dedupe-window-ticks: 40               # 同一(条目,玩家)重复事件去重窗口
  notify-player: true                   # 默认是否私聊通知被征税玩家；条目可覆盖
  entries:
    death-keep-inventory:               # 条目 ID → 账本 policy_name / records policy_name
      enabled: false                    # 缺省示例关闭；改 true 生效
      source: player_death
      conditions:
        keep-inventory: true            # any | true | false
        pvp-only: false
        worlds: []
        ignored-worlds: []
        permission: ''
        exempt-permission: ''
        min-balance: 0.0
        max-balance: 0.0
      amount:
        type: flat                      # flat | percent | policy
        flat: 50.0
        percent: 0.0
        policy: ''
        min: 0.0
        max: 0.0
      destination: treasury             # destroy | system | treasury
      system-account: ''                # destination=system 时必填
      debt-mode: inherit                # inherit | skip | drain | allow-negative
      notify-player: true               # 可选覆盖全局
```

**迁移**：`config-version` 5 → 6。新增步骤 `MergeConfigDefaultsStep(5, 6)`：只合并
默认资源里新增的键（`event-tax.*`），不重写服主已写的值；v1~v4 的既有迁移链先跑完，
其中 `applyLegacyConfigMigration` 里的 `mergeNewKeys` 也会补齐新键——两条路径最终都到 v6。
`lang-version` 7 → 8：`MergeLanguageDefaultsStep(7, 8)` 合并 `messages.event_tax.*`，
不复用 legacy 转换（v7 已是 MiniMessage）。

**fail closed 规则**（全部写进 reload 日志，条目被拒绝 = 不监听、不收税）：

| 非法配置 | 结果 |
|---|---|
| `entries` 不是 section（写成 list/字符串） | 整个框架禁用 + `SEVERE` |
| 未知 `source` | 拒绝条目 |
| 未知 `destination` / `amount.type` / `debt-mode` | 拒绝条目 |
| `entries.<id>` 下出现未知键 | 拒绝条目 |
| `conditions` / `amount` 下出现未知键 | 拒绝条目 |
| `percent` 非有限、≤0 或 > 1.0（>100% 税率视为配置错误，仅 `type: percent` 时强制） | 拒绝条目 |
| `type: flat` 但 `flat` 缺失/≤0；`type: policy` 但 `policy` 为空 | 拒绝条目 |
| `min`/`max` < 0 或 `max < min`（两者都 >0 时） | 拒绝条目 |
| `dedupe-window-ticks` 非正/非整数 | 用缺省 40 tick + 一条 WARNING 日志 |
| 同一 `event-tax` 段落里的未知键（如拼错的 `notify-players`） | WARNING（不改变行为） |

未知的**条目级**键选择"拒绝"而不是"忽略"：拼错 `keep-inventory` 会静默变成无条件收税，
那是最危险的一类配置错误；拼错 `entries` 下的顶层键只影响开关/通知，警告即可。

## 13. 失败语义汇总

| 失败 | 结果 |
|---|---|
| 经济插件拒付（`withdrawPlayer` / `charge` 失败） | `ECONOMY_FAILED`，`actualDeduction = 0`，**不进账本**，console WARNING + 玩家侧不通知"已缴" |
| 扣款成功但系统账户入账失败 | 仍算玩家已缴（钱确实走了），账本照记；console WARNING 供人工核账（`cubex-economy` 的既有语义） |
| Vault 抛异常 | 捕获为 `ECONOMY_FAILED`，WARNING（含堆栈），不向 Bukkit 事件层抛出 |
| 余额读取抛异常 | 跳过该条目（`NO_ACCOUNT` + WARNING），不扣款 |
| DB 写账本异常 | 扣款不回滚；`DatabaseUtils` 记 `SEVERE`；不影响事件分发 |
| operation id 分配失败 | **不扣款**（fail closed）+ `SEVERE` |
| 运行时策略被删（`amount.type: policy`） | 不扣款（fail closed）+ 节流 WARNING |
| 事件线程调度失败 | 不扣款 + `WARNING`（监听器 catch 住，不影响其他插件） |

## 14. 测试与实服边界

自动化覆盖（`EcoBalancer/src/test/kotlin/.../event/**`）：

- 配置解析：合法条目、未知源/去向/税型/未知键/非法数值全部 fail closed；
- 税额：flat / percent / policy / min-max 包络；
- 条件：keepInventory 三态、世界黑白名单、pvp、余额门槛；
- 免税：全局、条目、operation.event；
- 欠款三种模式 + 余额 ≤0 + 无账户；
- Vault 拒付 / 返回 null / 抛异常 → 不记账；
- 账本金额守恒（假 Economy 记录真实余额变动，与 `TaxDecision.actualDeduction` 对比）；
- 取消 / 重复事件；
- reload：启用 → 撤销 → 换条目 → 再注册，监听器数量与注册状态正确；
- 运行互斥：批量运行进行中事件税跳过；
- 线程：错误线程时先调度、不提前碰余额；实体线程任务里才扣款；
- 迁移：v5 → v6 配置与 v7 → v8 语言键合并，且不覆盖服主文案。

**未覆盖的真实环境项**（必须由实服验证，见证据文档）：真实 Vault provider 的返回值/
异常形态、真实死亡事件（含 keepInventory 由 /gamerule 控制）后的余额与账本一致性、
Folia region 线程上的 Vault 行为、`/eb reload` 在真实服务器上的监听器撤销效果。

## 15. 与根 `PLAN.md` §7.4 `cubex-economy` 的关系

- 税金去向**不新增配置键族**：`treasury` 继续用 `tax-account` / `tax-account-name`；
  `system` 用条目自己的 `system-account`。
- 事件税不绕开 `cubex-economy`：扣款 / 入账统一走 `TaxTreasury` → `VaultEconomy`
  （`charge` 的"扣款成功后一律不回滚、入账失败留痕"两条不变量继续生效）。
- 不新增共享模块能力，不修改 `modules/**`；`TaxTreasury` 只在插件侧增加一个
  `Routing` 参数（`Configured` / `Destroy` / `Dedicated`），默认路径行为不变。
