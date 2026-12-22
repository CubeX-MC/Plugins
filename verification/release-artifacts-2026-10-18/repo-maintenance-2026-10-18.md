# 仓库维护审计（REPO-V01 / REPO-M01）— 2026-10-18

## REPO-V01 候选包人工检查

- 检查脚本：[`audit-jars.ps1`](audit-jars.ps1)；报告：[`report.md`](report.md)、机读结果 `audit.json`。
- 覆盖全部 12 个插件 + `CubeXLib` 的最终非 `plain` shadow jar：SHA-256、`plugin.yml`
  （version/main/api-version/depend/softdepend/folia-supported/命令与权限条目/关键资源）、
  bStats 注册 id 与打包类、SQLite `org/sqlite/**`（含 native）、Adventure 副本
  （原始 `net/kyori/**` vs relocate 后）、未 relocate 的 `kotlin/**`。
- 结论：修复一项真实打包缺陷后，全部候选包通过四项人工检查。
  - **Regions 旧候选包曾打入 541 个未 relocate 的 `net/kyori/**` 类**（来自 `cubex-i18n` 的
    `implementation` adventure 依赖；Regions 编译到 paper-api，本应由 Paper 提供 Adventure）。
    已在其 `build.gradle.kts` 显式 `exclude("net/kyori/**")` 并声明 `inputs.property`
    （ShadowJar 的 exclude 不被 Gradle 当任务输入，否则改取舍仍 UP-TO-DATE）。
    新 hash `A884272A6AA835D5D4844856A89CB2B697FD9D2F7EB591497EB61C6228B4DB86`，复查 0 项。
  - 其余插件：bStats id 与发布检查单一致（BookLite 31451、FAWEReplacer 28977、
    MountLicense 31450、Contract 31491、EcoBalancer 20269、RuleGems 27483、
    Metro/Railway 25825、Clarity 31800、Reputations 31877）；Regions/StateCharge/CubeXLib
    无 bStats 注册 id（StateCharge 的取舍见 `SC-D01`），报告标记 `n/a` 而非"缺失"。
  - SQLite 只在 BookLite/EcoBalancer/RuleGems/CubeXLib 出现（`org/sqlite`），其余无；
    打包了 `org/sqlite/native/**` 的插件均为预期使用方。
  - Kotlin 仅 `CubeXLib` 保留 `kotlin/**`（LIB 模式），其余 0；嵌入式插件的 Cubex 模块
    全部 relocate。
- **仍需人工/运行时确认**（报告未覆盖）：bStats 后台项目名与发布名一致、jar 内配置/语言资源
  能被真实服务器读取（由 `verification/server-smoke-2026-10-18/` 覆盖）、`plugin.yml` 命令与
  README 权限表逐项对照（各插件 release-checklist 的真人/部署检查项）。
- 复用方式：任何候选包重建后重跑 `audit-jars.ps1`，按新 hash 重签证据，不能沿用旧 hash 记录。

## REPO-M01 历史 worktree 目录

- `git worktree list` 只有主工作树 `C:/Users/Angus/Desktop/MC server/plugins [main]`，没有注册的额外 worktree。
- `Railway/.claude/worktrees/` 有 2 个历史 agent 副本：`crazy-feynman-5cb7ab`、`elegant-greider-a699cb`，
  合计 1506 个文件 / 19.9 MB，最后写入 2026-05-18，位于 gitignore 的 `**/.claude/` 下，
  因此不污染 git 状态，但会污染全目录 grep 与文件计数（AGENTS 已知脆弱点）。
- 仓库根 `.claude/` 只有 `settings.local.json`，无残留副本。
- 本轮已清理根目录两个**未跟踪**的历史解包产物：`META-INF/`、`net/milkbowl/vault/**`
  （Vault API class 被误解包到仓库根；删除后 `git status` 不再出现）。
- **待用户确认**：上述 2 个 `Railway/.claude/worktrees/` 目录未注册 git worktree，按
  PLAN REPO-M01"施工前未确认状态不得递归删除"，本轮只审计不删除。建议归档（zip 后移出仓库）
  或直接删除；在此之前，统计口径继续只用 `kotlinMigrationStatus` 或 `<Plugin>/src`。
