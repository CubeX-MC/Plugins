# StateCharge 首发扩展取舍与数据基线（2026-10-18）

> 任务：task-4 / `SC-D01`（后续扩展取舍）+ `SC-B01`（首发数据基线），根 `PLAN.md` §5.8。
> 范围：**只做文档与声明对齐**，不修改玩法行为代码、不新增命令、不改存档格式。
> 本记录不勾选任何尚未执行的实服测试；`SC-V01` 仍单独跟踪。

## 0. 核对到的当前事实（源码/资源为准）

| 项 | 事实 | 依据 |
|---|---|---|
| 版本 | `0.1.0`（待首个正式 release） | `StateCharge/build.gradle.kts` |
| 服务端 | `api-version: '1.21'`、`folia-supported: true`、`depend: [Vault]`、`softdepend: [Essentials, CMI, EssentialsX]`；编译 paper-api 1.21.11、字节码 release 17、运行需 Java 21 | `src/main/resources/plugin.yml`、`build.gradle.kts` |
| 计费模型 | 按**实际开启时长**计费（2026-08-20 重做）：开启即计费、关闭立即结算零头、离线不计费但开关保留、扣款失败强制关闭 | `README.md`、`service/StateChargeService.kt`、`storage/StateStorage.kt` |
| 数据文件 | `plugins/StateCharge/states.yml`，`storage-version: 2`；`.tmp` 写入 + 原子 move，写前把旧文件复制为 `states.yml.bak` | `storage/StateStorage.kt` |
| 版本键 | `config-version: 2`（有 v1→v2 迁移步骤）；`lang-version: 2`（两份语言文件头部） | `config.yml`、`lang/{zh_CN,en_US}.yml`、`StateChargePlugin.migrateConfigAndLang()` |
| 调度 | `CubexScheduler`：计时/flush 为 `runGlobalTimer`，玩家效果操作 `runAtEntity`；关服时 Folia 用实体调度等待清理 | `StateChargePlugin.kt`、`DESIGN.md` §3 |
| 依赖/集成 | `cubex-core/config/i18n/scheduler/economy/gui` + 内置 `FoliaLib 0.5.1`；**无** bStats、PlaceholderAPI、MySQL、BossBar、跨服代码（grep 无命中） | `build.gradle.kts`、`src` |
| 历史状态 | 2026-10-01 用户确认“已正式投入使用，目前没有发现问题”（历史陈述，本记录不复核、不据此宣称首发检查单已完成） | 根 `PLAN.md` §5.8 |

## 1. `SC-D01` 后续扩展逐项取舍

结论：**BossBar / PlaceholderAPI / MySQL / bStats / 跨服同步五项均不纳入 v1 首发**，
保留为长期候选；`DESIGN.md` §9 的“范围外（v1 不做，后续可加）”与本决策一致。

| 扩展 | 决定 | 不纳入 v1 的理由 | 以后纳入的前置条件（先拆任务再承诺） |
|---|---|---|---|
| BossBar | **不纳入 v1** | 当前提示走聊天 + 交易页；BossBar 是纯 UI 增强，但会引入“谁拥有/何时清理/多状态共用一条还是每状态一条”的仲裁问题，并与其他插件的 BossBar 冲突；首发不需要 | ① 先定显示策略（单条汇总还是每状态）与到期/低余额/扣款失败三种触发；② 与聊天提示的重复抑制；③ 玩家退出/关状态/插件 disable/reload 时移除，Folia 下在实体线程操作；④ 语言键与开关配置；⑤ 真实服（Paper + Folia）验无残留 BossBar |
| PlaceholderAPI | **不纳入 v1** | 需要一个稳定的 expansion 契约（当前状态、剩余时长？、费率、保险阈值、是否开启），否则服主配置的占位符会随实现漂移；且无 PAPI 服的降级路径要保证不影响启动 | ① 固定 identifier 与占位符表并写进 README；② 无 PAPI 时不注册、零报错；③ 状态变化后的返回值语义（未开启=空/0）确定；④ 目标 PAPI 版本（仓库 Reputations 用 2.11.6 作基线）；⑤ expansion 注册失败只降级并记 WARNING；⑥ 单测 + 真实 Paper 服验证 |
| MySQL | **不纳入 v1** | 当前 YAML 存储已满足单服需求；换成 MySQL 需要迁移器（YAML→SQL）、连接池/重试、失败降级、多实例唯一性与备份/回滚边界，还要与 `storage-version: 2` 的语义对齐。没有多服需求前是纯风险 | ① 先定义 SQL schema（与 v2 字段一一对应、版本键）与 YAML→SQL 单向迁移；② 连接失败时的启动/重载行为（拒绝启动还是降级本地？必须明确）；③ 并发/多实例写入唯一性；④ 实服压测与回滚演练；⑤ 不改变现有 `states.yml` 默认路径 |
| bStats | **不纳入 v1** | 需要先在 bStats 注册得到服务 ID（当前源码没有 Metrics、无 ID）；同时涉及插件的自托管/离线服行为与打包方式（vendored `Metrics.java` 还是依赖 bStats 库），首发前做会扩大 jar 审查面 | ① 注册项目并记录 service ID；② 选定打包方式并通过 `jarGate`（Clarity/Reputations 的 vendored 方式可参考）；③ 发布前人工核对最终 jar 内 ID 与后台项目名一致；④ 不采集玩家可识别信息；⑤ `REPO-V01` 人工检查表加一行 |
| 跨服同步 | **不纳入 v1** | 涉及共享存储/消息通道、写冲突与最终一致性、玩家跨服时的状态迁移、计费幂等、区域故障下的恢复；当前 `states.yml` 是单服文件模型，没有跨服一致性设计，做半个同步会直接产生重复扣费/丢档 | ① 先定一致性模型（共享 DB 还是消息广播）与故障分区行为；② 玩家换服时 active/accrued/session 的归属与迁移；③ 扣费与入账的幂等键；④ 至少两服真实环境验证重复扣费为 0；⑤ 独立立项，不与 v1 混做 |

**纳入顺序建议（仅当需求出现）**：PlaceholderAPI（只读展示，成本最低）→ bStats（发布遥测）
→ BossBar（UI）→ MySQL（存储替换）→ 跨服同步（架构级，最后做，单独立项）。
未选中的扩展不影响 core MVP：当前计费、状态、GUI、经济路由、存档与回退保持现状。

**注意**：本决策**不是**“功能已实现”。`README.md` 只写当前行为；不要在功能表里提前出现这些扩展。

## 2. `SC-B01` 首发数据基线

2026-10-20 补充：版本仍为 storage/config/lang 2/2/2；未来版本加载与 dirty reload、保存失败
吞错和坏主文件覆盖好备份的问题已修复，现行行为与自动化证据见
[存储验证](storage-verification-2026-10-20.md)。本文后续日期为 2026-10-18 的未测项/建议是历史记录，
以新验证文档和当前发布检查单为准；README 已按 plugin.yml 明确 Paper 1.21+。

### 2.1 版本矩阵（首发锁定值）

| 版本键 | 当前值 | 语义与来源 | 首发后回退边界 |
|---|---:|---|---|
| 插件版本 | `0.1.0` | `build.gradle.kts` | 首发标签前以最终构建产物为准 |
| `config-version` | `2` | `config.yml`；`MigrationRunner` 的 `versionKey("config-version")`、`missingVersion(1)`、`targetVersion(2)` | v1→v2 只补 `economy.account: ""`（保持“钱销毁”旧行为），不猜测账户；升级前请备份 config |
| `lang-version` | `2` | `lang/zh_CN.yml`、`lang/en_US.yml` 头部 | **StateCharge 没有语言迁移步骤**（`migrateConfigAndLang()` 只跑 config 迁移）。新增语言键由 `cubex-i18n` 的“磁盘值优先、jar 内默认值兜底”解析；`lang-version` 目前只是标记，不构成回退契约 |
| `storage-version` | `2` | `StateStorage.STORAGE_VERSION`；`states.yml` 顶层键 | 见 §2.4 回退边界 |

### 2.2 `states.yml` v2 schema（基线）

```yaml
storage-version: 2
players:
  <玩家 UUID>:
    active: [small, fly]            # 可选：当前开启的状态 id 列表；离线不清除（离线不计费）
    accrued:                        # 可选：上次结算后已开启的秒数（结算成功归零）
      small: 37
    session-charged:                # 可选（v2 后加段）：本次开启以来累计扣掉的总金额
      small: 2.06
    guard: 500.0                    # 可选：余额保险阈值；缺省 = 用配置默认值
```

- 四个段都可缺省/省略；空集合不写盘。旧 v2 文件缺少 `session-charged` 仍能正常加载，
  升级前就开着的状态从 0 重新累计（`StateStorageTest` 有覆盖）。
- 金额以 YAML `double` 落盘（`session-charged` 与 `guard`），秒数为 `long`；
  这是基线边界：极端精度/极大金额的舍入以 double 行为为准，不承诺 BigDecimal 精度跨重启。
- 写盘：同目录唯一临时文件 → 原子 replace（不支持时降级 replace）；只把可读取的主文件复制到
  `states.yml.bak`，未来/无效版本禁止保存。`storage.flush-interval-seconds` 默认 60（最小 5），disable 时
  `bind()` 的 `Terminable` 会 flush；tick 每秒标 dirty，崩溃最多丢一个 flush 窗口的进度。

### 2.3 config 基线

- `config-version: 2`；v1→v2 唯一迁移：补 `economy.account: ""`（默认空 = 保持 v1 的
  销毁行为，不替服主猜收款账户），其余键不改。
- 首发锁定的顶层段：`timing.tick-seconds`、`billing.interval-seconds`、`billing.default-guard`、
  `economy.account`、`storage.flush-interval-seconds`、`notifications.charge-message`、`states.<id>`。
- `states.<id>` 的字段：`enabled`/`display`/`price`/`unit-seconds`/`permission`/
  `conflict-group`/`icon`/`effect`（`scale` 或 `fly`）。非法条目加载时记 SEVERE 并跳过该条，
  不炸服；`config-version` 高于当前版本的 config 不自动改写（MigrationRunner 行为），
  升级前请备份。
- 回退边界：回退到 v1 代码前先恢复升级前的 config 备份；v2 的 `economy.account` 在旧代码里
  可能被忽略，靠备份而不是靠“旧代码能读新文件”。

### 2.4 v1 预购存档告警与 v2 迁移/回退边界

| 场景 | 当前行为（源码事实） | 首发要求/边界 |
|---|---|---|
| 加载 v1 存档（`storage-version` 缺失或 <2，`players.<uuid>.<state>: 分钟数` 预购格式） | `StateStorage.parse()` 打 **WARN**：“states.yml 是旧版(v1)格式,存的是预购时长;现模型按实际开启时长计费,N 名玩家的旧记录无法换算,已忽略。” 然后**从空状态启动**，不做任何折算 | **明确告警 + 不误换算**是首发硬要求；告警必须能定位文件与玩家数。不要提供“自动换算比例” |
| v1 文件在首次 v2 写盘后的去向 | 首次 `save()` 会先把现有 `states.yml`（v1）复制为 `states.yml.bak`，再写 v2；若没有发生写盘（无 active 状态等），v1 主文件保持原样、下次启动重复告警 | 首发检查单要求备份 `states.yml` 与 `.bak`；v1 玩家数据不迁移属预期，不是丢档 bug |
| 回退到 v2 之前的 jar | v2 的 `players.<uuid>.active` 是列表、另有 `accrued/session-charged/guard`；旧代码没有 v2 读取/迁移路径 | **不支持在 v2 文件上直接回退**：必须停服、恢复升级前备份，再换旧 jar。不要在 v2 `states.yml` 上运行旧版本 |
| 主文件损坏 | 读失败 → 自动回退 `states.yml.bak` 并记 WARN（“Recovered N active states from ...”），随后继续启动 | 首发检查单要求“改坏一个字符 → 重启回退 .bak，不丢档”实测 |
| 主文件与 `.bak` 都损坏 | `read()` 拒绝并保留内存；没有可用内存的启动阶段失败自禁用。运行中 dirty reload 先 flush，成功时可从当前内存修复主文件，失败时不继续加载旧磁盘 | dirty / 非 dirty 两种路径均需记录；不清空状态、不把坏主文件覆盖最后有效备份 |
| 未来或无效版本文件 | 在读取 players 之前严格检查版本，只接受 1/2；load 不回退旧备份，保存前再检查主文件，dirty reload 同样拒绝覆盖 | 2026-10-20 已修复并以自动回归/隔离 Paper 文件探针验证；主文件、备份、dirty 内存保留，不能静默降级 |
| 写盘失败 | `flushIfDirty` 抛 `IOException`，reload 链的 `flush-store` 阶段失败会阻断后续阶段；disable 时记 WARN | 首发检查单要求磁盘只读/写失败演练；不得提示成功 |

### 2.5 与首发检查单的接口（`SC-B01` 的完成标准）

`SC-B01` 候选基线、存储兼容/损坏恢复与配置升级自动化、最终 jar hash 已于 2026-10-20
完成，见 [验证记录](storage-verification-2026-10-20.md)。下面保留的实际部署/插件生命周期
演练继续归 `SC-V01`，不与文件探针混为同一层证据：

1. 备份 `states.yml` + `.bak`；记录升级前后存档内容。
2. 放一份 v1 预购格式存档启动 → 明确告警、忽略、不误换算；首次写盘后 `.bak` 留 v1 原文。
3. 改坏主文件 → 回退 `.bak` 成功；主文件与 `.bak` 都改坏 → 启动自禁用且不覆盖磁盘；
   在运行服 `/sc admin reload` 同场景 → 失败但内存 active 状态保留。
4. 构造一份“v2 但没有 `session-charged`”的存档 → 正常加载、累计从 0 开始（预期行为）。
5. 升级路径：`config-version: 1` 的旧 config 启动 → 自动补 `economy.account: ""`、版本变 2、
   行为与升级前一致。
6. 记录最终 jar 名称、SHA-256、Paper/Folia/Java/Vault/provider 版本。

## 3. 声明核对（README / plugin.yml）

- `README.md` 只描述已实现行为（按开启时长计费、交易页、保险、经济路由、存档回退），
  与 §0 源码事实一致；没有把 `SC-D01` 的扩展写成已有功能。
- `README.md`“发布验证”写“Paper 与 Folia 都必须完成对应流程后再部署生产服”——这是验证要求，
  不是“已验证”声明，保留。
- README 已按 `plugin.yml api-version: '1.21'` 对齐为 Paper 1.21+；未扩大支持面。
  若以后支持更低版本，另立兼容实现与目标版本验收，不能只下调声明。
- `DESIGN.md` 顶部已声明计费模型重做、旧段落作废，但 §4.1/§5/§6/§7 仍残留预购模型描述
  （`max-stack-seconds`、`buy` 命令、旧 `states.yml` 结构、`lang-version: 1`）。
  本次不改 `DESIGN.md`（属设计文档重构，超出 task-4 边界），作为已知文档债记录：
  以 `README.md` 与源码为准。

## 4. 剩余证据与未决事项（不勾选）

- `SC-V01`（首发验收剩余矩阵）未完成：根 `REAL_SERVER_TEST.md` §3.2 的余额/保险/离线计费、
  Paper/Folia、多区域、Regions 交叉 scale/fly、损坏存档、provider 故障/reload/停服恢复
  仍需逐项记录；本记录不把这些项目标为通过。
- SC-D01 取舍与 SC-B01 候选基线已经完成；其勾选状态只维护在根 PLAN.md §5.8。
- 2026-10-18 观察到的未来版本 dirty reload 覆盖风险已修复；新证据明确区分普通坏 YAML
  修复和不允许覆盖的未来格式，不再等待该项实现决策。
