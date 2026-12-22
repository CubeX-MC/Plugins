# Reputations 首发支持声明取舍与两轮证据清单（2026-10-18）

> 任务：task-4 / `REP-V01`，根 `PLAN.md` §5.10。
> 范围：**只做文档与声明对齐**；不改玩法行为代码；
> `org.cubexmc.reputations.api` 的 4 个 `.java` **保持原样**（故意保留的 Java API 面）。
> 本记录不勾选任何未执行的实服项。

## 0. 核对到的当前事实（源码/资源为准）

| 项 | 事实 | 依据 |
|---|---|---|
| 版本 | `1.0.0`（待首个正式 release） | `Reputations/build.gradle.kts` |
| 平台基线 | 编译 Spigot API 1.18.2、`api-version: '1.18'`、Java 17 字节码 | `build.gradle.kts`、`src/main/resources/plugin.yml` |
| 已实测 | **仅 Paper 1.20.1（git-Paper-196）+ Java 21 的启动/停服基线**：无 PAPI 独立启用、PAPI 2.11.6 expansion 注册、`/papi list` 出现 `reputations`、正常 `stop` | `REAL_SERVER_TEST.md` §已验证启动基线（2026-08-24） |
| 未实测 | 1.18.x、Paper/Spigot 生产版本、玩家流程/权限/GUI、真实 Contract 字段排行榜、PAPI 返回值、异步事件、异常恢复、损坏存档 | `REAL_SERVER_TEST.md` §准备之后各节 |
| 数据 | `plugins/Reputations/reputation-data.yml`：`<uuid>: {name, values.<fieldKey>: double}`；`storage.flush-interval-seconds` 默认 30（代码读取，但默认 `config.yml` 未包含该键）；保存为直接 `yaml.save(file)`，**无原子写/无 `.bak` 自动恢复** | `storage/ReputationStore.kt`、`ReputationsPlugin.kt` |
| 版本键 | `config-version: 1`（`config.yml` 有，但代码未跑 MigrationRunner；`saveDefaultConfig()` 只补文件） | `config.yml`、`ReputationsPlugin.kt` |
| 依赖/集成 | `softdepend: [PlaceholderAPI]`；PAPI 编 `compileOnly`；bStats ID `31877` | `plugin.yml`、`build.gradle.kts`、`ReputationsPlugin.kt` |
| Java API 面 | `org.cubexmc.reputations.api` 4 个 `.java`：`ReputationChangeEvent`/`ReputationField`/`ReputationProfile`/`ReputationService` | `src/main/java/org/cubexmc/reputations/api/` |
| 已知边界（README 已写） | 字段注册不持久化、只有 Contract 一个字段提供方、排行榜只含已有持久化值的记录、无独立镜像 repo | `README.md` §已知边界 |

## 1. `REP-V01` 最低支持版本 / 支持声明取舍

### 1.1 结论

**保留 `Spigot / Paper 1.18+` 作为兼容目标（编译与 `api-version` 基线），但首发不得把它写成“已验证”。**
首发唯一可写的“已实测基线”是 **Paper 1.20.1 + Java 21 的启动/注册/停服**（2026-08-24）；
1.18.x 必须明确标注“未实测”。如果用户要求更保守的发布口径，可把首发声明收窄为
`Paper 1.20.1+`，等 `REP-V01` 在 1.18.x 跑通后再写回 1.18+——这是可选的更保守方案
（见 §4 待确认项）。

理由：

- 编译依赖（spigot-api 1.18.2）与 `api-version: '1.18'` 只能证明**编译/声明基线**，
  不能证明 1.18.x 运行时行为（GUI、PAPI、事件、存档路径都未在 1.18.x 跑过）。
- README 的“服务端 | Spigot / Paper 1.18+”是要求/兼容目标，不是“已验证”；
  本次只补“1.18.x 未实测”的边界，不做无证据的扩大或缩窄声明。
- 首发声明必须与 `REAL_SERVER_TEST.md` 的证据一致：2026-08-24 只覆盖启动、可选依赖降级与
  expansion 注册，明确不能替代玩家流程验收。

### 1.2 本次 README 声明修正

1. “命令”表中 `/reputation reload` 原写“重新加载配置与**语言**”：源码只调用
   `plugin.reloadConfig()`，**没有语言文件/语言重载逻辑**，已改为“重新加载配置”。
2. “已知边界”补一条：最低支持线 1.18.x 只有编译/`api-version` 基线、尚未实测；
   已完成的启动级验证在 Paper 1.20.1，不得把 1.18.x 写成已验证。
3. 其余命令/权限/配置/数据说明与 `plugin.yml`、`config.yml`、源码核对一致。

## 2. `REP-V01` 无 PAPI / 有 PAPI 两轮证据清单（**全部未执行，不勾选**）

两轮都必须使用**同一个最终候选 shadow JAR**（记录文件名 + SHA-256），并记录服务端版本、
Java、PlaceholderAPI（第二轮）/字段提供方（Contract）版本。

### 2.0 两轮共同前置（各做一次）
- [ ] 备份测试服与 `plugins/Reputations`（尤其 `reputation-data.yml`），只部署最终 shadow JAR；
- [ ] 准备普通玩家 Alice、Bob、管理员，记录各自 UUID；准备会注册字段的 Contract；
- [ ] 保存测试前 `reputation-data.yml`、服务端版本、完整启动日志；
- [ ] 记录最终 jar：`Reputations-1.0.0.jar` + SHA-256（不是 `*-plain.jar`）。

### 2.1 第一轮：**不装 PlaceholderAPI**
- [ ] 启动：Reputations 独立启用，无缺类/反射错误；`ReputationService` 注册成功；
- [ ] `/papi list` 不适用（无 PAPI），确认插件**不尝试**注册 expansion 且不受影响；
- [ ] 正常 `stop`：disable 路径无异常，存档 flush 成功（`reputation-data.yml` 最新值可见）。
- 命令、权限与 GUI：
  - [ ] Alice 仅有 `reputation.use`：`/rep`、`/rep Bob`、`/rep fields`、`/rep top Contract:completed`
    可用；set/add/reset/reload 被拒绝；
  - [ ] 管理员 set、正负 add、reset；非法玩家/字段/数值/页码返回明确错误且不改数据；
  - [ ] GUI 字段图标/说明/默认值/目标玩家名正确；超过 54 个字段时记录“只显示前 54 个”的既有边界；
  - [ ] 同值共享名次；`higherIsBetter=false` 时低值排前；reset 后退出排行榜；
    从未写入的默认值玩家不进榜。
- 事件与持久化：
  - [ ] 用测试消费方从 Reputations 的 ClassLoader 解析 `ReputationChangeEvent`（不可 shade/直接依赖）；
  - [ ] 触发 SET/ADD/RESET，核对 UUID、field key、previous/new、delta、change type；
  - [ ] 相同值、add 0、默认值上再 reset → 不得广播“数值变化”事件；
  - [ ] 从异步测试任务调用 add → 事件 `isAsynchronous()==true`；监听方回到自己的调度域；
  - [ ] 正常重启后数值、缓存名、GUI、排行榜一致；
  - [ ] 卸载 Contract 重启：字段不再展示但旧值保留；装回后恢复展示；
  - [ ] flush 前后检查文件，确认 `storage.flush-interval-seconds` 生效；
  - [ ] 保留备份后改坏 YAML，记录实际加载行为（当前**没有**自动备份恢复能力，
    任何整文件数据丢失都阻断首发）。

### 2.2 第二轮：**安装 PlaceholderAPI（与生产一致，仓库基线 2.11.6）**
- [ ] 启动日志出现 `Successfully registered internal expansion: reputations [1.0.0]`；
- [ ] `/papi list` 必须包含 `reputations`；两插件均正常启用；
- [ ] 对 Alice 验证 `%reputations_value_Contract:completed%`、`%reputations_rank_Contract:completed%`；
- [ ] `%reputations_top_name_1_Contract:completed%` / `%reputations_top_value_1_Contract:completed%`
      与 `/rep top` 一致；
- [ ] 字段 key 大小写不敏感；越界榜位返回空串；未知字段/格式错误交还 PAPI；无玩家上下文返回 `0`；
- [ ] 卸载或禁用 PlaceholderAPI 后重启：Reputations 仍完整运行（回到第一轮降级路径）；
- [ ] 记录第二轮的 PAPI 版本、expansion 注册日志、每个占位符返回值样本。

### 2.3 最低支持线（1.18.x）与目标生产版本
- [ ] 在 **Spigot/Paper 1.18.x** 完成一次启动 + 基本命令（`/rep`、`/rep top`、set/add/reset）
  与一次重启存档验证——**未执行前，README 不得写 1.18.x 已验证**；
- [ ] 在目标生产版本重复同一套冒烟；两处记录 jar hash、服务端版本、Java、日志；
- [ ] 若 1.18.x 无法通过，按 §1.1 收窄支持声明（README/plugin.yml 的 `api-version` 不变，
      只改文档口径），并在 `REAL_SERVER_TEST.md` 记录原因。

### 2.4 Java API 面（保持原样）
- [ ] 4 个 `api/*.java` 不改、不迁 Kotlin；最终 jar 仍包含这 4 个类（发布检查单已列）；
- [ ] 消费方按 README 的 ClassLoader/`cubex-integrations` 方式连接，不 shade API。

**证据形式**：每项记录日期、jar hash、服务端/依赖版本、执行命令、玩家 UUID、前后
`reputation-data.yml`、事件载荷、日志摘录。`REAL_SERVER_TEST.md` 2026-08-24 的启动基线可
注明版本后复用，但**不能替代**上述玩家流程、PAPI 返回值与异常恢复项。

## 3. 与 `REAL_SERVER_TEST.md` / 发布检查单的对齐

- `REAL_SERVER_TEST.md` 已有“已验证启动基线（2026-08-24）”与两轮准备/流程说明，本记录
  在其上补齐**逐项证据清单**；不修改其已完成标记。
- `docs/release-checklist.md` 的自动门禁与实服项保持未勾选；`REP-V01` 完成条件是
  “当前 jar 在无/有 PAPI 两轮的玩家流程与存档/事件记录齐备，最低版本实测或支持声明明确收窄”。
- 已实测基线（Paper 1.20.1 启动）与未实测项在 README/本记录中分开，不混写。

## 4. 剩余证据与未决事项

- `REP-V01` 全部实服项仍未执行；本次只做支持声明取舍与证据清单，不改变 `PLAN.md` §5.10 的
  未勾选状态。
- 待用户确认（1 项）：首发口径是否保留 `Spigot / Paper 1.18+` 兼容目标并标注“1.18.x 未实测”
  （建议），还是收窄为 `Paper 1.20.1+`（更保守，但会缩小支持面）。两者都不改变
  `plugin.yml` 的 `api-version: '1.18'` 与 Java API 面。
- 观察（非本次改动）：默认 `config.yml` 未包含代码读取的 `storage.flush-interval-seconds`；
  README 配置表因此未列该键。若要让服主可发现，应随下一次配置改动同时补默认文件与 README
  （属配置改动，超出本次文档范围）。
- 数据面观察：`reputation-data.yml` 为直接 `yaml.save`，无原子写与 `.bak` 恢复；
  `REAL_SERVER_TEST.md` 已把“整文件数据丢失”列为首发阻断项，本次不改代码。

## 5. 建议写入根 `PLAN.md` §5.10 的文本（由 Lead 决定是否落地）

```markdown
- [ ] **`REP-V01` 首发真人验证**：2026-10-18 已完成支持声明取舍与两轮证据清单：
      保留 `Spigot / Paper 1.18+` 兼容目标但**明确 1.18.x 未实测**（不得声明已验证），
      首发唯一已实测基线为 Paper 1.20.1 启动/注册/停服（2026-08-24）；
      “无 PAPI / 有 PAPI”两轮的玩家流程、GUI/排行榜、事件、持久化与 1.18.x 验证
      **全部未勾选**。Java API 面保持原样。清单见
      [支持声明取舍与证据清单](Reputations/docs/decision-baseline-2026-10-18.md)。
```
