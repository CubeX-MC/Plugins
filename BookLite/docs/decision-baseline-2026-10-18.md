# BookLite 首发决策与数据基线（2026-10-18）

> 任务：task-4 / `BL-D01`（根 `PLAN.md` §5.5）。
> 范围：**只做文档与声明对齐**，不修改玩法行为代码、不新增命令。
> 结论性质：决策记录；未实现的能力不得写成发布承诺，实服结论一律不在此编造。

## 0. 核对到的当前事实（源码/资源为准）

| 项 | 事实 | 依据 |
|---|---|---|
| 版本 | `0.1.0` | `BookLite/build.gradle.kts`（`version = "0.1.0"`） |
| 服务端基线 | Spigot API 1.18.2 编译，`api-version: '1.18'`，Java 17 | `BookLite/build.gradle.kts`、`src/main/resources/plugin.yml` |
| 数据 | SQLite `books.db`（`books` 表：id/content_hash/title_raw/author/pages_json/total_pages/created_at/updated_at/last_accessed_at/deleted_at）；空壳物品 PDC 只有 `book_id`/`generation`/`version` | `src/main/java/org/cubexmc/booklite/storage/BookRepository.kt`、`README.md` §数据模型 |
| 版本键 | `config-version: 2`、`lang-version: 2`、PDC `SCHEMA_VERSION = 1` | `src/main/resources/config.yml`、`src/main/resources/lang/{zh_CN,en_US}.yml`、`service/PdcKeys.kt` |
| 已实现命令面 | `help`/`convert`/`restore`/`status`/`reload`/`info`/`read`/`get`/`delete`/`purge`/`list`/`restorecontainer` | `src/main/java/org/cubexmc/booklite/command/BookLiteCommand.kt`（`when` 分支） |
| 扩展工具 | **没有** `export` / `import` / `scanloaded` 的命令分支、权限或实现 | 同上；全仓 grep 只有 import 语句与历史笔记命中 |
| bStats | ID `31451` | `BookLitePlugin.kt`（`Metrics(this, 31451)`） |
| 文档 | 只有 `README.md`，没有 `README_en.md`、`CHANGELOG.md`、`docs/release-checklist.md`、`REAL_SERVER_TEST.md` | 目录清点 |
| 历史决策 | 工具“不进入 0.1.x，列为后续版本候选” | `docs/build-notes.md` §导出 / 导入与离线扫描工具 |

## 1. `BL-D01` 逐工具取舍

结论：**`export` / `import` / `scanloaded` 三项均不纳入下个版本**，保留为长期候选。
理由：三项都没有实现（代码里不存在命令分支与权限），纳入即等于把“未实现”写成发布承诺；
它们各自都涉及数据格式契约或全存档扫描，风险等级不低于现有核心路径，不适合在首发前拆成半个功能。

| 工具 | 决定 | 不纳入的理由 | 以后纳入时的完成标准（先实现再承诺） |
|---|---|---|---|
| `export` | **不纳入下个版本**（长期候选） | 无实现。需要自定义可移植格式与版本号、导出权限、按书/按玩家/全库的范围语义、软删除记录是否导出、大库分批与磁盘占用边界；任何一项未定都会变成服主的迁移陷阱 | ① 写出带格式版本与校验和的独立格式文档，并覆盖 `books` 全部字段（含 `deleted_at`/`last_accessed_at`）；② 权限节点独立（建议 `booklite.admin.export`）；③ 导出写临时文件 + 原子替换，失败不产生半份文件；④ 单测锁 round-trip 与损坏拒绝；⑤ 在真实服用一份生产库副本演练“导出→清空→导回”，核对书数、哈希、软删除状态 |
| `import` | **不纳入下个版本**（长期候选） | 无实现。导入必须定义 id 冲突、content_hash 重复、同名不同书、非法 pages JSON、版本不兼容、半途失败回滚等规则；这些规则不确定就会污染现网库，且无 dry-run 时不可撤销 | ① 先有 `export` 的稳定格式；② 冲突策略文档化（保留现有 id / 生成新 id / 按 hash 去重三选一必须显式配置）；③ 默认 dry-run，只有 `confirm` 才落库；④ 导入前自动备份 `books.db`；⑤ 单测覆盖冲突、坏数据、版本过新拒绝；⑥ 实服在库副本上演练后核对数量与读取结果 |
| `scanloaded` | **不纳入下个版本**（长期候选） | 无实现。只读报告“已加载区块/容器里的空壳书 ↔ 数据库记录”看似安全，但会诱导服主把它当成引用计数或自动清理依据；README 已明确不会依据扫描自动物理删除 | ① 只读报告（不删数据），输出“有物品无记录/有记录无物品/可读损坏”三类清单；② 权限独立（建议 `booklite.admin.scan`）；③ 明确只覆盖**已加载**区块与在线玩家可及容器，报告里写清未覆盖范围；④ 分 tick/限流上限，Folia 适配另行验收；⑤ 与 `list`/`purge` 的职责边界写进 README；⑥ 实服在一份存档副本上执行并人工核对抽样 |

**决策不是实现**：本项勾选只表示“取舍已完成”，不表示工具已可用。`README.md` 功能表、命令表、
权限表继续保持现状（不新增条目）。

## 2. 发布承诺核对（README / README_en / CHANGELOG）

- 全仓 grep 与 README 全文核对：`README.md` **没有任何** `export`/`import`/`scanloaded` 的
  功能、命令、权限或兼容性承诺，因此**无需从文档移除**。`docs/build-notes.md` 的历史记录
  “当前 README 未对这些功能做发布承诺”仍然成立，保留不动。
- 没有 `README_en.md` 与 `CHANGELOG.md`，不存在需要同步的第二语言承诺。
- **额外发现并修正的声明不符（Folia）**：`README.md` 头部有 `Folia-supported` 徽章、
  “运行要求”表写 `Folia | 支持`；但 `plugin.yml` **没有** `folia-supported: true`，而
  Folia 会拒绝加载未声明的插件（[Paper 文档](https://docs.papermc.io/paper/dev/folia-support/)），
  且 `BookListener`/`BookRestorer` 使用的是 Bukkit 全局/异步调度器
  （`server.scheduler.runTask/runTaskLater/runTaskAsynchronously`），不是 Folia 的区域/实体调度。
  因此按事实收窄为“未支持/未验证”，不添加支持声明。`docs/agent-project-profile.md`
  的既有约定（“Folia declaration: none in plugin.yml; do not strengthen Folia support
  claims without evidence”）与此一致。

## 3. 以后要恢复 Folia 支持时的最小验收条件（不勾选）

1. `plugin.yml` 加 `folia-supported: true` **之前**：把 `BookListener` 的 `runTask`/`runTaskLater`
   与 `BookRestorer` 的异步回调改为 `CubexScheduler`/Folia 的实体/全局调度等价路径，并补线程断言测试。
2. 在目标 Folia 版本验证：签书转换、右键阅读、工作台复制、讲台读取、卸载模式被动恢复
   （背包/容器）全部无 region-thread 违规；至少覆盖两个不同区域。
3. 同一份 `books.db` 在 Paper 与 Folia 之间往返一次，确认 SQLite 写入与读取结果一致。
4. 只有以上证据齐备才改 README/plugin.yml；否则保持“未支持”。

## 4. 剩余证据与未决事项

- `docs/build-notes.md` 的“1.20.5+ data component 兼容探索”仍是**待执行**表（不是实服结论），
  本次未执行、未勾选。
- BookLite 没有独立的 `REAL_SERVER_TEST.md`/`docs/release-checklist.md`；
  本记录不代替实服验证。`PLAN.md` §5.5 中已完成的讲台与卸载模式实服验证属历史记录，
  不自动覆盖后续候选包。
- 待用户确认：无（`BL-D01` 三项取舍在本记录内已可判定）。

## 5. 建议写入根 `PLAN.md` §5.5 的文本（由 Lead 决定是否落地）

```markdown
- [x] **`BL-D01` 扩展工具取舍**（2026-10-18 决策）：`export` / `import` / `scanloaded`
      **三项均不纳入下个版本**，保留为长期候选；源码无实现、README 无相关承诺，
      因此无需从发布承诺移除。以后纳入的完成标准（格式/权限/冲突策略/dry-run/实服演练）
      见 [决策与数据基线](BookLite/docs/decision-baseline-2026-10-18.md)。本次不改行为代码。
```
