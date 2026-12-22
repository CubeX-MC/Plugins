# MountLicense 首发决策与数据基线（2026-10-18）

> 任务：task-4 / `ML-D01`（可选扩展取舍）+ `ML-D02`（v1 Folia 支持决策），根 `PLAN.md` §5.6。
> 范围：**只做文档与声明对齐**，不修改玩法行为代码、不新增命令；
> 不把“决定不做”写成“已实现”，也不编造任何实服结果。

## 0. 核对到的当前事实（源码/资源为准）

| 项 | 事实 | 依据 |
|---|---|---|
| 版本 | `0.1.0` | `MountLicense/build.gradle.kts` |
| 服务端基线 | Spigot API 1.18.2 编译，`api-version: '1.18'`，Java 17；**无 `folia-supported`** | `build.gradle.kts`、`src/main/resources/plugin.yml` |
| 版本键 | `config-version: 3`、`lang-version: 2`（有 YAML 迁移步骤） | `src/main/resources/config.yml`、`MountLicensePlugin.kt`（`migrateConfigAndLang`） |
| 数据 | `vehicles.yml`（`SCHEMA = 1`），含 `stationId` 字段；PDC 标记；`/ml admin reindex` 可从已加载实体重建索引 | `persistence/VehicleIndex.kt`、`service/PdcKeys.kt` |
| 经济 | Vault 可选（`softdepend: [Vault]`）；注册费经 `cubex-economy` 的 `economy.account` 路由（空 = 销毁） | `plugin.yml`、`MountLicensePlugin.applyEconomyAccount()` |
| 已实现 | 注册、保护（骑乘/伤害/破坏/容器/牵绳）、停车/锁定、钥匙与召回、定位、Phase 5a 信任列表 | `README.md` §当前实现状态；`service/`、`listener/` |
| bStats | ID `31450` | `MountLicensePlugin.kt` |
| 文档 | `README.md`、`docs/manual-regression.md`；无 `CHANGELOG.md` / `docs/release-checklist.md` / `REAL_SERVER_TEST.md` | 目录清点 |

**预留/遗留的“未实现”表面（避免误判为已完成）**：

- `VehicleRecord.stationId` 会随 `vehicles.yml` 读写（`VehicleIndex.kt:67,186`），但没有任何业务路径设置它。
- `VehicleFeature.STATION` / `VehicleFeature.RENTAL` 可从 `vehicle-profiles.yml` 解析
  （`ProfileRegistry`、`VehicleFeature.kt`），但代码只消费 `SUMMON`（`RecallService.kt:48,77`）；
  `vehicle-profiles.yml` 默认 `station: true` 只是未消费的配置位。
- `PdcKeys.ITEM_ROLE_STATION_PERMIT`（`station_permit`）已定义但无使用点。
- `VehicleState.RENTAL/MISSING/RELEASED` 枚举已定义但无状态迁移路径。
- `config.yml` 中 `economy.recall_cost` 注释写 “Reserved for Phase 3 (key recall) and Phase 4
  (station rental)”、`registration.reject_already_registered` 注释提到 “admin key (Phase 6)”，
  均为早期阶段注释，不代表已有功能（本记录不改 `config.yml`）。

## 1. `ML-D01` 可选扩展逐项取舍

结论：**Phase 4 公共 station、Phase 5b 出租、Phase 6 的 Vault 公共账本 / Dynmap / Lands
全部不进入 core MVP，也不进入下个版本**。core MVP 的边界就是当前已实现的能力
（注册/保护/停车/钥匙召回/定位/信任列表）。

| 扩展 | 决定 | 理由 | 以后若要纳入的完成标准（先实现再承诺） |
|---|---|---|---|
| Phase 4 公共 station | **不纳入**（保持取消） | README 已记录“已决定取消”：私人马厩用栅栏 + Phase 2 已足够，公共驿站需求并入 5b；实现会引入 station 身份、权限、冲突与持久化，却不一定有真实玩法需求 | 若要复活：先给出与 5b 的职责划分（station = 固定点位？还是租赁入口？），再定 station 配置/持久化（`stationId` 已有字段但没有语义）、权限节点、创建/绑定/删除与跨区恢复，最后按“真实 Spigot/Paper + 重启”验收；不应与 5b 并行草率拆两个半成品 |
| Phase 5b 出租 | **不纳入下个版本**（长期候选，优先级最高于其他三项） | 需要完整的租约模型（owner/renter/时长/价格/归还）、归还与超时、离线/未加载/死亡、失败补偿、权限与滥用防护，并会改动 `vehicles.yml` schema（当前 `SCHEMA = 1`）与索引一致性；“市政自行车”场景目前没有证据表明必要 | ① 写出状态机（RENTAL 状态与租约持久化、schema 升版与回退边界）；② 支付走既有 `economy.account` 路由并定义失败/退款/不确定结果；③ 权限（谁可租、谁可收回）；④ 离线/跨重启/未加载实体行为；⑤ 在真实 Vault provider + 重启 + 玩家双人流程验收；⑥ README 只写已实现部分 |
| Phase 6 Vault 公共账本 | **不纳入** | 当前 `economy.account` 已把注册费送进指定服务器账户，满足“内循环经济不销毁”的主要诉求；“公共账本”是额外的逐车/逐账户记账与展示，涉及金额幂等、对账、隐私与导出，属新玩法面而非核心 MVP | 若纳入：先定义账目粒度与幂等键、失败/补偿语义、与 `economy.account` 的关系、只读查询权限与导出；再决定存储（YAML/SQLite 的 schema 版本）与回滚；实服逐笔核对余额与账本 |
| Phase 6 Dynmap 标记 | **不纳入** | 需要可选地图 provider 的 API/ClassLoader 解析、标记生命周期与刷新、无 provider 降级；当前连 `cubex-integrations` 都未接入，属纯可选展示，不影响核心价值 | 若纳入：按 `cubex-integrations` 的可选 provider 模式连接（不打包对方 API、不 hard depend），定 marker 层级/刷新/清理与 reload 行为，并在真实 Dynmap 上验证无 provider 与有 provider 两条路径 |
| Phase 6 Lands 区域校验 | **不纳入** | 当前保护已按实体/事件粒度工作；引入 Lands 校验会把领地插件的规则带进核心流程，还可能改变现有保护语义；且 Lands 不在依赖/softdepend 中 | 若纳入：只作为 integration/provider 层可选校验（不进入玩法模型），定义“区域拒绝”的提示与失败语义、与 owner/trustee/bypass 的优先级，并在真实 Lands 数据上验证；不得变成硬依赖 |

**纳入顺序建议（仅当需求出现）**：Phase 5b 出租（唯一可能改动核心模型）→ Vault 公共账本
（在经济语义稳定后）→ Dynmap / Lands（纯可选集成，最后做）。Phase 4 station 不再单独复活，
如复活必须先与 5b 合并设计。

**不删除现有兼容**：本决策不动任何代码、配置键或 `vehicles.yml` 字段；`stationId` 等预留面保留。

## 2. `ML-D02` Folia 支持决策

结论：**MountLicense v1 不支持 Folia，且未在 Folia 验证**。
`plugin.yml` 继续**不声明** `folia-supported: true`；README 不得暗示支持（2026-10-18 已修正）。

### 2.1 实际调度/实体/区域路径核对（源码）

| 路径 | 现状 | 依据 |
|---|---|---|
| 索引自动保存 | `Bukkit.getScheduler().runTaskTimerAsynchronously(...)` —— Bukkit 全局调度器 | `persistence/VehicleIndex.kt:214` |
| 进服提示 | `plugin.server.scheduler.runTaskLater(...)` —— Bukkit 全局调度器 | `listener/LicenseHintListener.kt:40` |
| 召回 | `entity.teleport(destination)` **同步传送**；`Bukkit.getEntity(...)`、`player.getNearbyEntities(...)` 在命令/事件线程直接调用 | `service/RecallService.kt:52,73,99,133` |
| 保护/停车/注册 | 全部 Bukkit 事件监听器（`ProtectionListener`/`AutoParkListener`/`RegistrationListener`/`KeyItemListener`），默认主线程语义；直接读写实体、PDC、实体名/AI | `listener/`、`service/` |
| Folia 原生 API | 业务代码全仓 grep 无 `RegionScheduler` / `EntityScheduler` / `runAtEntity` / `teleportAsync` / `folia-supported`（vendored bStats `Metrics.java` 自带 Folia 检测分支，只影响统计上报，不改变插件业务线程模型） | `MountLicense/src` |
| descriptor | `plugin.yml` 无 `folia-supported`；Folia 会拒绝加载未声明的插件 | `plugin.yml`；[Paper 文档](https://docs.papermc.io/paper/dev/folia-support/) |

因此“按 Bukkit 单线程主线程假设写的插件”在 Folia 上会同时遇到**加载门禁**与**线程模型**两重问题，
不能靠“它没做全局轮询”推断成 Folia 安全。

### 2.2 本次声明修正（README）

- 原文 `README.md` §已知限制：“……不开 chunk-load 召回，保证服务端性能和 Folia 兼容。”
  → 已改为只陈述“不开 chunk-load 召回”的设计理由，不再暗示 Folia 兼容。
- 在 §兼容性 增加 Folia 一行：不支持（未声明 `folia-supported`；调度/召回路径为 Bukkit
  全局/异步调度 + 同步传送，未在 Folia 验证）。
- `plugin.yml` **未改**（不添加 `folia-supported`）。

### 2.3 以后要支持 Folia 的验收矩阵（全部通过才可加声明；现在一项都不勾）

| # | 验收项 | 通过标准（证据） |
|---|---|---|
| F1 | 调度迁移 | 自动保存改用异步调度、进服提示/召回/停车等实体操作改用**目标实体所在区域的 EntityScheduler**；全仓无 `Bukkit.getScheduler()`/`server.scheduler` 调用；补线程断言测试 |
| F2 | 跨区域召回 | 玩家在区域 A、已加载载具在区域 B：`/ml recall` 与钥匙右键均成功；传送/唤醒在载具区域线程执行；无跨线程访问警告 |
| F3 | 加载边界 | 载具未加载时召回仍失败且提示一致（保持现有语义）；不引入 chunk-load 召回；`/ml locate` 只读行为一致 |
| F4 | 事件/保护 | 双区域同时有玩家时，骑乘/伤害/开箱/牵绳保护、自动停车、死亡清理均按 owner/trustee/bypass 语义工作 |
| F5 | 持久化 | 双区域运行 + 正常停服/重启后 `vehicles.yml` 索引一致；autosave 与 disable flush 无线程违规；`/ml admin reindex` 正常 |
| F6 | 经济（如启用） | Folia 上 Vault provider 扣费不重复、不丢失（含失败/拒付）；与本决策无关但同一轮一起记录 |
| F7 | 版本记录 | 记录目标 Folia 构建号、Java 版本、测试 jar 的 SHA-256；至少两轮独立启动，日志无 thread-check 违规 |
| F8 | 文档 | F1–F7 证据齐备后才改 `plugin.yml` 加 `folia-supported: true` 并更新 README；否则 README 保持“不支持” |

## 3. 剩余证据与未决事项（不勾选）

- `docs/manual-regression.md` 仍停留在 2026-05-22 的“未在实服运行”记录；根 `PLAN.md` §5.6
  提到“真实 Spigot/Paper 服务器回归已完成（2026-08-17）”，但本工作树没有该回归的逐项记录。
  因此**不能**据 PLAN 的历史结论声称 2026-09-09 之后的经济路由改动（`economy.account`）
  已在实服验证——这属于 `ML-V01`，本次不勾选。
- 根 `REAL_SERVER_TEST.md` §2.2.2（损坏 PDC 不崩）有 2026-08-20 Paper 26.1.2 记录；
  §3.2 的 MountLicense `economy.account` 一组仍是未执行项。
- 待用户确认：无（两项决策均已在源码事实范围内判定；Folia 支持若将来要做，按 §2.3 执行）。

## 4. 建议写入根 `PLAN.md` §5.6 的文本（由 Lead 决定是否落地）

```markdown
- [x] **`ML-D01` 可选扩展取舍**（2026-10-18 决策）：Phase 4 公共 station（保持取消）、
      Phase 5b 出租、Phase 6 Vault 公共账本/Dynmap/Lands **均不纳入 core MVP 与下个版本**；
      各自完成标准与纳入顺序见 [决策与基线](MountLicense/docs/decision-baseline-2026-10-18.md)。
      未删除任何现有兼容（`stationId`/feature 预留面保留）。
- [x] **`ML-D02` v1 Folia 支持决策**（2026-10-18）：核对调度/召回路径后判定
      **不支持、未验证**；`plugin.yml` 保持不声明 `folia-supported`，README 不再暗示兼容；
      以后支持的 8 项验收矩阵见 [决策与基线](MountLicense/docs/decision-baseline-2026-10-18.md)。
```
