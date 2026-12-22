# 首发取舍决策与数据基线汇总（2026-10-18）

> 任务：共享任务板 `task-4`（负责人 `release-decisions`，2026-10-18）。
> 范围：根 `PLAN.md` §5.5–§5.10 的“可选扩展取舍 / 支持声明 / 首发数据基线”类待办；
> **只做文档与声明对齐，不改玩法行为代码、不新增命令、不勾选未执行的实服项**。
> 未修改：根 `PLAN.md`、`AGENTS.md`、`MODULES.md`、其他插件（含 `Contract/`、`EcoBalancer/`、
> `Metro/`、`Railway/` 与 `verification/server-smoke-2026-10-18/`）。
> 工作树中 `RuleGems/` 既有大量未提交 WIP：本次只新增其 `docs/` 文件，未触碰其
> README/CHANGELOG/源码。

## 1. 逐项结论

| 任务 ID | 结论（一句话） | 决策记录 |
|---|---|---|
| `BL-D01` | `export` / `import` / `scanloaded` **三项均不纳入下个版本**，保留长期候选；源码无实现、README 无承诺，无需撤下发布承诺；以后纳入的完成标准已列 | [BookLite 决策](../../BookLite/docs/decision-baseline-2026-10-18.md) |
| `ML-D01` | Phase 4 公共 station（保持取消）、Phase 5b 出租、Phase 6 Vault 公共账本/Dynmap/Lands **均不纳入 core MVP 与下个版本**；纳入顺序建议：5b → 账本 → Dynmap/Lands；不删任何现有兼容 | [MountLicense 决策](../../MountLicense/docs/decision-baseline-2026-10-18.md) |
| `ML-D02` | **v1 不支持 Folia、未验证**：`plugin.yml` 保持不声明 `folia-supported`，README 已删“Folia 兼容”暗示；以后支持需过 8 项验收矩阵 | 同上 |
| `SC-D01` | BossBar / PlaceholderAPI / MySQL / bStats / 跨服同步 **v1 均不纳入**；各自前置条件与纳入顺序已列 | [StateCharge 决策](../../StateCharge/docs/decision-baseline-2026-10-18.md) |
| `SC-B01` | 数据基线已登记：`storage-version: 2`（active/accrued/session-charged/guard）、`config-version: 2`、`lang-version: 2`、v1 预购告警/忽略、v2 迁移与回退边界；**仍缺**存档兼容/损坏回退实测记录 | 同上 |
| `RGEMS-D01` | 当前大版本（1.1.x）**继续保留全部旧语法兼容**；退出条件=两个旧服在完整周期内不再出现 legacy WARNING；迁移指引纲要与拒绝反馈方式已定；不删任何兼容 | [RuleGems 决策](../../RuleGems/docs/decision-baseline-2026-10-18.md) |
| `RGEMS-V01` | 只整理“仍需哪些实服证据”清单（产物/环境、真实经济双向与拒付、原服数据升级、权限/GUI、历史/CoreProtect、reload/故障、Folia 条件项），**全部未勾选** | 同上 |
| `CL-V01` | **v1 接受仅英文硬编码管理命令反馈、不把 i18n 作为首发阻塞**（存在玩家可见文本但全是管理诊断；i18n 另立任务）；同时整理检查单全部未执行项与可执行验证步骤（未勾选）；Java 21 目标与 `jarGate` 未动 | [Clarity 决策](../../Clarity/docs/decision-baseline-2026-10-18.md) |
| `REP-V01` | 保留 `Spigot / Paper 1.18+` 兼容目标但**明确 1.18.x 未实测、不得声明已验证**（首发唯一实测基线是 Paper 1.20.1 启动级）；无/有 PAPI 两轮证据清单已列，全部未勾选；Java API 面保持原样 | [Reputations 决策](../../Reputations/docs/decision-baseline-2026-10-18.md) |

## 2. 逐项依据（源码/文档路径）

| 任务 | 主要依据 |
|---|---|
| `BL-D01` | `BookLite/build.gradle.kts`（0.1.0）、`src/main/resources/plugin.yml`、`command/BookLiteCommand.kt`（无 export/import/scanloaded 分支）、`docs/build-notes.md` §导出/导入与离线扫描工具、`README.md`（无相关承诺） |
| `ML-D01` | `MountLicense/README.md` §当前实现状态（Phase 4 已取消、5b/6 未实现）、`service/RecallService.kt`（仅消费 `SUMMON`）、`model/VehicleFeature.kt`、`model/VehicleState.kt`、`model/VehicleRecord.kt`（`stationId` 预留）、`persistence/VehicleIndex.kt`（`SCHEMA=1`）、`src/main/resources/config.yml`（Phase 注释）、`vehicle-profiles.yml`（`station: true` 未消费） |
| `ML-D02` | `plugin.yml`（无 `folia-supported`）、`persistence/VehicleIndex.kt:214`（`Bukkit.getScheduler().runTaskTimerAsynchronously`）、`listener/LicenseHintListener.kt:40`（`runTaskLater`）、`service/RecallService.kt:52,73,99,133`（`Bukkit.getEntity`/`getNearbyEntities`/同步 `entity.teleport`）、业务代码无 Region/EntityScheduler（vendored bStats `Metrics.java` 自带 Folia 检测，仅影响统计）；[Paper Folia 支持文档](https://docs.papermc.io/paper/dev/folia-support/) |
| `SC-D01` | `StateCharge/DESIGN.md` §9（范围外）、`src/main` grep 无 BossBar/PAPI/MySQL/bStats/跨服代码、`build.gradle.kts`（无 bStats 依赖/ID） |
| `SC-B01` | `storage/StateStorage.kt`（`STORAGE_VERSION=2`、写盘/`.bak`/回退/未来版本拒绝、v1 WARN）、`StateChargePlugin.kt`（`config-version` 1→2 迁移、`lang-version` 无迁移）、`config.yml`、`lang/{zh_CN,en_US}.yml`、`docs/release-checklist.md` |
| `RGEMS-D01` | `manager/GemDefinitionParser.kt`（`detectLegacySyntax`、逐点 deprecation 警告、粗兼容解析）、`manager/ConfigManager.kt:275-290`、`update/BackupHelper.kt`、`model/RedeemRecipe.kt`、`README.md` §已知边界/配置升级、`PLAN.md` §5.3（C1 兼容级别） |
| `RGEMS-V01` | `docs/release-1.1.1-verification-2026-10-12.md`（自动化/产物证据 + 未实服声明）、`docs/gem-audit-verification-2026-10-12.md`、`docs/public-history-verification-2026-10-12.md`、`docs/cubex-integration-evidence.md` §实服覆盖与剩余风险、`PLAN.md` §5.3 |
| `CL-V01` | `Clarity/src/main/resources/`（无语言文件）、`command/ClarityCommand.kt` 与 `service/ClarityService.kt`（英文硬编码消息）、`build.gradle.kts`（`options.release.set(21)`、bStats 31800）、`README.md`、`docs/release-checklist.md`、根 `REAL_SERVER_TEST.md` §2.4/§2.7 |
| `REP-V01` | `Reputations/REAL_SERVER_TEST.md`（2026-08-24 启动基线 + 两轮流程）、`docs/release-checklist.md`、`build.gradle.kts`（spigot-api 1.18.2、PAPI compileOnly、bStats 31877）、`plugin.yml`、`storage/ReputationStore.kt`、`src/main/java/.../api/*.java` |

## 3. 声明修正（README/检查单）

只改了“声明与事实不符”的地方；**未改任何 `plugin.yml`**（因此未触发 `jarGate` 构建需求）。

| 文件 | 修正 | 依据 |
|---|---|---|
| `BookLite/README.md` | 删除 `Folia-supported` 徽章；“运行要求”Folia 行改为“未支持（`plugin.yml` 未声明 `folia-supported`，未在 Folia 验证）”；代码实际用 Bukkit 全局/异步调度器 | `plugin.yml`、`listener/BookListener.kt`、`service/BookRestorer.kt`、`docs/agent-project-profile.md`、[Paper Folia 文档](https://docs.papermc.io/paper/dev/folia-support/) |
| `MountLicense/README.md` | §兼容性新增 Folia“不支持/未验证”行；删掉“保证…Folia 兼容”的暗示，只保留“不开 chunk-load”设计理由 | `plugin.yml`、调度/召回源码（见 §2） |
| `Clarity/README.md` | 删除 `Folia-supported` 徽章；运行要求 Folia 行改为“未支持（未声明 `folia-supported`，未在 Folia 验证；内部按 EntityScheduler 设计）”；已知边界补“命令反馈仅英文硬编码（v1 取舍）” | `plugin.yml`、`build.gradle.kts`、源码硬编码消息 |
| `Reputations/README.md` | `/reputation reload` 说明去掉“与语言”（源码只 `reloadConfig()`，无语言文件）；已知边界补“1.18.x 未实测，不得声明已验证” | `ReputationCommand.kt:181-189`、`REAL_SERVER_TEST.md` |
| `StateCharge/docs/release-checklist.md` | 新增“首发数据基线（`SC-B01`）”一节：版本键、schema、v1 告警与回退边界、仍缺的实测记录 | `StateCharge/docs/decision-baseline-2026-10-18.md` §2 |
| `Clarity/docs/release-checklist.md` | 顶部加 2026-10-18 证据盘点入口；i18n 行改为“确认 v1 仅英文取舍”；Folia 行改为“若计划支持需先声明再验证” | `Clarity/docs/decision-baseline-2026-10-18.md` §3 |

**未改的说明**：`StateCharge/README.md` 的 `Paper 1.20.5+` 与 `plugin.yml api-version: '1.21'`
互相矛盾（1.21 以下服务器会拒绝加载），属“扩大支持面”决策，作为待用户确认项保留原文（见 §5）；
`RuleGems/README.md`、`README_en.md`、`CHANGELOG.md` 是工作树既有 WIP，本次不触碰。

## 4. 剩余待验收证据（全部未勾选 / 未执行）

> 共同纪律：所有“已实服使用”类历史陈述只作为历史记录引用；本次没有执行任何真实服务器
> 安装、启动、玩家流程、PAPI/经济 provider、Folia 或崩溃恢复验证。自动化测试也未本轮重跑。

- **BookLite**：`BL-D01` 三项工具若要纳入，先按 §完成标准实现（导出格式/权限/冲突策略/dry-run/
  实服演练）；不纳入则无需新证据。另：Folia 若要恢复声明，需调度迁移 + 双区域实测。
- **MountLicense**：`ML-V01` 尚未清账——本工作树只有 `docs/manual-regression.md` 的
  2026-05-22“未在实服运行”记录，没有根 `PLAN.md` 所提 2026-08-17 回归的逐项证据；
  2026-09-09 新增的 `economy.account` 路由未验。Folia 若要做，按 8 项矩阵（调度迁移、跨区域召回、
  加载边界、事件/保护、持久化、经济、版本记录、文档）逐项留证。
- **StateCharge**：`SC-B01` 完成条件“首发检查单与存档兼容/损坏回退测试记录齐备”仍缺：
  v1 存档告警/忽略、`.bak` 回退、主+备份都坏、reload 时保留内存状态、v2 缺 `session-charged` 加载、
  `config-version: 1→2` 升级、未来版本文件的 reload 行为；`SC-V01` 的余额/保险/离线计费、
  Paper/Folia、多区域、Regions 交叉 scale/fly、provider 故障/reload/停服恢复同样未验。
  另需注意：`StateStorage.reload()` 先 flush 再 load，dirty 时“未来版本/主+备份都坏”可能被
  写回 v2（原文件进 `.bak`）而不是失败——首发前要确认接受与否（详见 SC 决策文档 §4）。
- **RuleGems**：`RGEMS-V01` 的 A–G 七组清单全部未勾选；当前 WIP 需重新构建候选 jar 并记录
  SHA-256（旧 1.1.1 记录只对应 2026-10-12 产物）。
- **Clarity**：发布检查单全部条目无本轮证据（自动门禁、JAR 人工确认、部署前、真人验收）；
  需按决策文档 §3 逐步执行并用最终 jar 记录。
- **Reputations**：无/有 PAPI 两轮的玩家流程、GUI/排行榜、事件、持久化与 1.18.x 最低线
  验证全部未执行；2026-08-24 只有启动/注册级证据。
- **构建/门禁**：本次只改 Markdown，没有改 `plugin.yml` 与行为代码，因此**未跑**
  `:Plugin:jarGate`（不需要）；也没有重跑各插件测试。若 Lead 要在本轮统一收口，
  建议对 6 个插件跑 `:Plugin:test`（不改代码时属可选）。

## 5. 待用户确认（无法安全替用户拍板的点）

> **2026-10-18 Lead 决策（按 PLAN“README 只写已实现/可验证行为”保守收口）**：
> 1. StateCharge 支持面已按建议改为 `Paper 1.21+`（`README.md` 徽章与前置两处），与
>    `plugin.yml api-version: '1.21'` 的加载门禁一致；若以后确需 1.20.5/1.20.6，须先实测再把
>    `api-version` 降到 `'1.20.5'` 并另立验收任务。
> 2. Clarity v1 接受“仅英文硬编码管理命令反馈”，i18n 另立任务（与 §1 决策一致）。
> 3. Reputations 保留 `Spigot / Paper 1.18+` 兼容目标并明确“1.18.x 未实测”；不把它写成已验证。
> 以下原文保留作为决策依据。

1. **StateCharge 支持面**：`README.md` 写 `Paper 1.20.5+`，但 `plugin.yml api-version: '1.21'`
   会让 1.20.5/1.20.6 拒绝加载。建议：README 改为 `Paper 1.21+`（保守、与加载门禁一致）；
   若确需 1.20.5，则须在 1.20.5/1.20.6 实测后把 `api-version` 降为 `'1.20.5'`（扩大支持面，
   另立验收任务）。本次未改。
2. **Clarity i18n**：v1 是否接受“仅英文硬编码管理命令反馈”？建议接受（管理向工具、默认 OP），
   i18n 另立任务；若要求中文体验则需首发前完成 i18n。
3. **Reputations 最低支持线口径**：保留 `Spigot / Paper 1.18+` 兼容目标并标注“1.18.x 未实测”
   （建议），还是收窄为 `Paper 1.20.1+`（更保守）？两者都不改 `plugin.yml` 与 Java API 面。
4. （已按事实处理、无需拍板）BookLite / MountLicense / Clarity 的 Folia 声明已按“未声明→不支持/
   未验证”收窄；若以后要做 Folia，各自按决策文档的验收矩阵执行。

## 6. 建议写入根 `PLAN.md` 的文本（**未修改根 PLAN**，供 Lead 决定）

### §0 索引行（第 45 行附近）建议改为

```markdown
| `BL-D01`、`ML-D01/02`、`SC-D01`、`RGEMS-D01` | 可选扩展/支持声明取舍：**2026-10-18 已全部定稿**，见各插件 `docs/decision-baseline-2026-10-18.md`；未选中的扩展不影响 core MVP | 需拍板项见汇总 §5（StateCharge Paper 版本、Clarity i18n、Reputations 最低线） |
| `SC-B01`、`RGEMS-V01`、`CL-V01`、`REP-V01` | 数据基线/实服证据：SC-B01 基线已登记、其余清单已整理；**实服证据仍全缺，保持未勾选** | 见 `verification/release-decisions-2026-10-18/README.md` §4 |
```

### §5.5 BookLite

```markdown
- [x] **`BL-D01` 扩展工具取舍**（2026-10-18 决策）：`export` / `import` / `scanloaded`
      **三项均不纳入下个版本**，保留长期候选；源码无实现、README 无相关承诺。
      以后纳入的完成标准（格式/权限/冲突策略/dry-run/实服演练）见
      [决策与数据基线](BookLite/docs/decision-baseline-2026-10-18.md)。本次不改行为代码。
```

### §5.6 MountLicense

```markdown
- [x] **`ML-D01` 可选扩展取舍**（2026-10-18 决策）：Phase 4 公共 station（保持取消）、
      Phase 5b 出租、Phase 6 Vault 公共账本/Dynmap/Lands **均不纳入 core MVP 与下个版本**；
      完成标准/纳入顺序见 [决策与基线](MountLicense/docs/decision-baseline-2026-10-18.md)。
      未删除任何现有兼容（`stationId`/feature 预留面保留）。
- [x] **`ML-D02` v1 Folia 支持决策**（2026-10-18）：核对调度/召回路径后判定
      **不支持、未验证**；`plugin.yml` 保持不声明 `folia-supported`，README 不再暗示兼容；
      以后支持的 8 项验收矩阵见 [决策与基线](MountLicense/docs/decision-baseline-2026-10-18.md)。
```

### §5.8 StateCharge

```markdown
- [x] **`SC-D01` 后续扩展取舍（v1 范围外）**（2026-10-18 决策）：BossBar、PlaceholderAPI、
      MySQL、bStats、跨服同步**均不纳入 v1**；前置条件与纳入顺序（PAPI → bStats → BossBar →
      MySQL → 跨服）见 [扩展取舍与数据基线](StateCharge/docs/decision-baseline-2026-10-18.md)。
- [ ] **`SC-B01` 首发数据基线**：2026-10-18 已登记 `storage-version: 2`
      （active/accrued/session-charged/guard）、`config-version: 2`、`lang-version: 2`、
      v1 预购存档告警/忽略与 v2 迁移/回退边界，见
      [扩展取舍与数据基线](StateCharge/docs/decision-baseline-2026-10-18.md)。
      **仍缺**：存档兼容/损坏回退/配置升级实测记录（与 `SC-V01` 一并执行）。
```

### §5.3 RuleGems

```markdown
- [x] **`RGEMS-D01` 旧语法退出取舍（后续大版本）**（2026-10-18 决策）：当前大版本 1.1.x
      **继续保留全部旧语法兼容**；退出条件 = 两个旧服启动日志在完整发布周期内不再出现
      legacy 配置 WARNING + 迁移指引/拒绝反馈方案/新语法回归齐备；删除只在下一个大版本执行。
      见 [退出策略与证据清单](RuleGems/docs/decision-baseline-2026-10-18.md)。
- [ ] **`RGEMS-V01` 本轮升级实服验收**：2026-10-18 已整理仍需证据清单（A 产物/环境、
      B 真实经济双向/拒付/不确定结果、C 原服数据升级、D 权限/GUI、E 历史/CoreProtect、
      F reload/故障、G 恢复 Folia 声明时的双区域项），**全部未勾选**；需重新构建并记录
      当前 WIP 候选 jar 的 SHA-256。见 [退出策略与证据清单](RuleGems/docs/decision-baseline-2026-10-18.md)。
```

### §5.9 Clarity

```markdown
- [ ] **`CL-V01` 首发验证与语言取舍**：2026-10-18 已确定 v1 **接受仅英文硬编码管理命令反馈**
      （管理向工具、默认 OP；i18n 若要中文体验另立任务），并整理检查单全部未执行项与可执行
      验证步骤；Java 21 目标与 `jarGate` 未动。**仍未执行**检查单的自动门禁与实服项。
      见 [决策记录](Clarity/docs/decision-baseline-2026-10-18.md)。
```

### §5.10 Reputations

```markdown
- [ ] **`REP-V01` 首发真人验证**：2026-10-18 已完成支持声明取舍与两轮证据清单：保留
      `Spigot / Paper 1.18+` 兼容目标但**明确 1.18.x 未实测**（不得声明已验证），首发唯一
      实测基线为 Paper 1.20.1 启动/注册/停服（2026-08-24）；无/有 PAPI 两轮的玩家流程、
      GUI/排行榜、事件、持久化与 1.18.x 验证**全部未勾选**。Java API 面保持原样。见
      [支持声明取舍与证据清单](Reputations/docs/decision-baseline-2026-10-18.md)。
```

## 7. 本次文件清单

新增（7 个）：

- `BookLite/docs/decision-baseline-2026-10-18.md`
- `MountLicense/docs/decision-baseline-2026-10-18.md`
- `StateCharge/docs/decision-baseline-2026-10-18.md`
- `RuleGems/docs/decision-baseline-2026-10-18.md`
- `Clarity/docs/decision-baseline-2026-10-18.md`
- `Reputations/docs/decision-baseline-2026-10-18.md`
- `verification/release-decisions-2026-10-18/README.md`（本文件）

修改（6 个，均为声明/检查单，无代码）：

- `BookLite/README.md`
- `MountLicense/README.md`
- `StateCharge/docs/release-checklist.md`
- `Clarity/README.md`
- `Clarity/docs/release-checklist.md`
- `Reputations/README.md`

未改：所有 `plugin.yml`、所有源码、`config.yml`/语言文件、根 `PLAN.md`/`AGENTS.md`/`MODULES.md`、
其他插件目录（含 `Contract/`、`EcoBalancer/`、`Metro/`、`Railway/`、`verification/server-smoke-2026-10-18/`）、
`RuleGems/` 的既有 WIP 文件。

## 8. 验证说明

- 本次改动全部为 Markdown（README/检查单/决策文档），没有改 `plugin.yml` 或任何构建配置，
  因此**不需要** `:Plugin:jarGate`，也没有触发全仓构建。
- 文中所有源码引用均按当前工作树实际文件核对（含 `RuleGems` 未提交 WIP 的当前内容）；
  未把任何“决策纳入”写成“已实现”，未勾选任何未执行的实服项。
- 建议 Lead 在合并/收口时：① 用 `git status --short` 确认只出现 §7 的文件；② 视需要统一
  重跑各插件测试；③ 把 §6 的文本按需落进根 `PLAN.md`（本次未改）。
