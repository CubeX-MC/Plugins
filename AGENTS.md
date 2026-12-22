# CubeX-Plugins — agent 须知

> 本仓库由 **Claude Code 与 Codex 共同推进**。这份 `AGENTS.md` 是唯一权威的 agent 入口，
> `CLAUDE.md` 只是指向本文的薄封面。**新增的约定写进这里**，不要写进某个工具专属文件。

Minecraft 插件 monorepo（Gradle + `buildSrc` 约定插件）。产物是 **N 个可独立安装的插件 jar**，共享 `cubex-*` 模块 shade 进各 jar。

## 上手先看哪份

| 你要做的事 | 读 |
|---|---|
| 构建 / 跑测试 / 出 jar | [`README.md`](README.md) |
| 整体架构设计 / 隔离原则 / 跨插件模型 | [`ARCHITECTURE.md`](ARCHITECTURE.md) |
| 共享模块使用指南 / API 示例 / 接入矩阵 | [`MODULES.md`](MODULES.md) |
| 计划 / 待办 / 跨插件演进方向 | [`PLAN.md`](PLAN.md)（全仓总体计划；Regions 本轮实施例外见下文） |
| Kotlin 编码规范与 Java 互操作避坑 | [`KOTLIN_STYLE_GUIDE.md`](KOTLIN_STYLE_GUIDE.md) |
| 新增 / 修改命令、权限、help 与提示颜色 | [`COMMAND_PERMISSION_GUIDE.md`](COMMAND_PERMISSION_GUIDE.md) |
| 写 / 改某个插件的 README | [`README_TEMPLATE.md`](README_TEMPLATE.md)（章节顺序固定；README 只写已实现的行为） |

**Regions 计划例外（2026-09-07 用户明确要求）**：国际化、流程简化、Nation 工会战、双人 PVP 和单命大乱斗的具体实施任务写入 [`Regions/PLAN.md`](Regions/PLAN.md)。根 `PLAN.md` §5.2 保留索引与历史，不重复维护该轮任务；其余计划仍集中于根 `PLAN.md`。

## 常用命令

```powershell
.\gradlew.bat :<Plugin>:build              # 编译 + 测试 + shadowJar
.\gradlew.bat :<Plugin>:test --tests "..." # 过滤跑测试
.\gradlew.bat :<Plugin>:jarGate            # 部署 jar 门禁
.\gradlew.bat jarGateAll                   # 全部插件的门禁
.\gradlew.bat compatGateAll                # 部署 jar 对着较新的 paper-api 重新链接，查被删除/改形的 API
.\gradlew.bat compatGateAll "-PcompatServer=<服务端目录>"  # 改为核对本地某个启动过一次的服务端(ALPHA 版本用这个)
.\gradlew.bat :<Plugin>:runServer "-PmcVersion=26.3"      # 指定 MC 版本的测试服，Java 版本自动切换
.\gradlew.bat kotlinMigrationStatus        # 各插件 Java/Kotlin 文件数与 opt-in 状态
.\gradlew.bat createPlugin -PpluginName=X  # 新插件脚手架(可加 -Pmode=external -Pmodules=core,i18n)
.\gradlew.bat -p buildSrc test             # 构建逻辑自身的单测(根构建的 build 不含它)
.\gradlew.bat build                        # 全仓构建 + 测试
```

**Windows 必须用 PowerShell 跑 `.\gradlew.bat`**（仓库路径含空格，git-bash 下 `./gradlew` 会失败）。
Linux/CI 上是 `./gradlew`，任务名相同。

## 硬约束

- **两种打包模式，由插件自己声明**（`CubeXLib` 已落地；**当前 12 个插件仍全部是内嵌模式**，
  外置模式的打包、门禁与实服跨插件类可见性均已验证（2026-08-20），见 [`PLAN.md`](PLAN.md) §7.1）：
  - **内嵌（默认）**——无状态 `modules/cubex-*` shade + relocate 进自己的 jar，jar 可单独安装。**所有对外发布的插件必须用这个模式**。
  - **外置（opt-in）**——在自己的 build 脚本里写 `cubex { packaging.set(CubexPackagingMode.EXTERNAL) }`，
    不 shade 任何 `cubex-*`，直接类型调用。`depend: [CubeXLib]` **由构建注入，不要手写**。只给自服 / 团队内部插件用。
  - 判断规则一句话：**这插件会不会发给我们服务器以外的人？会 → 内嵌；不会 → 外置。**
- **内嵌模式的插件必须能单独安装**：不引入插件间的编译期依赖；CubeXLib 对它们是**可选**服务，缺席时降级并完整运行。
- **有状态的共享能力只放 CubeXLib**（单实例持数据）；无状态共享代码才走 `modules/cubex-*` shade。把有状态服务做成 shade 模块会让各插件各持一份、互不共享。
  Reputations 维持独立插件——它持有的是**玩法状态**（信誉分），不是基础设施。
- **跨插件 API 面不得出现任何 Kotlin 类型**：jarGate 强制每个插件把 `kotlin/**` relocate 进自己的命名空间，
  因此 `kotlin.Unit`、Kotlin 函数类型（**所有 lambda / 回调**）、`Result` 在两侧是**不同的类**，连接必然失败。
  只能用 `String`/`double`/`UUID`/`java.util.*`/Bukkit 类型/provider 自己包里的接口与 data class——
  这就是 `org.cubexmc.reputations.api` 这些文件是 Java 的原因。
  **回调式 API 跨不过这条边界**；需要通知就用 Bukkit 事件或轮询。
- **可选连接不是依赖**：通过 `cubex-integrations` 使用提供方插件 ClassLoader 解析 Bukkit service；消费方不 `implementation`/`compileOnly` 另一个插件，也不 shade 对方 API。`softdepend` 只用于可选加载顺序。
- **新插件要加进 `buildSrc/src/main/kotlin/CubexRelocations.kt` 的 pluginIds**，否则 shadowJar 报 `Key X missing`。
- **新增 `modules/cubex-*` 要改四处**：`settings.gradle.kts`、`buildSrc/.../CubexPackaging.kt` 的
  `CubexModules` 名单、`buildSrc/.../CubexScaffold.kt` 的 `KNOWN_MODULES`（与前者同源），
  以及 `CubeXLib/build.gradle.kts` 的依赖列表。
  漏第二处，该模块的类会被拿插件自己的 java release 去校验字节码（Clarity 是 release 21，一接入就误判失败）；
  漏第三处，`createPlugin -Pmodules=<新模块>` 会报"未知模块"；
  漏第四处，外置模式插件在运行时找不到这个模块，且 `CubeXLib:jarGate` 会报缺模块。
  模块的**包名由名字机械推导**为 `org/cubexmc/<name>/`，所以起名前先 grep 一遍全仓有没有同名包
  （`cubex-economy` 就和 RuleGems 自带的 `org.cubexmc.economy` 撞了，见 `PLAN.md`）。
- **新 MC 版本只改一处**：`buildSrc/src/main/kotlin/CubexCompat.kt` 登记要核对的 paper-api 版本，然后跑 `compatGateAll`。
  插件仍按最低 API 编译。白名单 `rewritten` 只收"服务端加载时会自动改写"的引用，加之前要在真实服务端上验证。
- **可选插件用 `isPluginEnabled("X")` 判断，不用 `getPlugin("X") != null`**：对方装了但自己启动失败时，后者仍返回对象。
  引用对方类型的监听器也要在确认启用后才注册，否则缺少该插件时会抛 `NoClassDefFoundError`（Metro 1.1.x 无 Vault 即踩中）。
- **YAML 键不要用裸 `on/off/yes/no`**：会被读成布尔值。`jarGate` 检查所有随包 `.yml`。
- **提交严格按插件 scope**（`git add -A -- <Plugin>`）：工作区经常有别的项目的并行 WIP，别卷进来。
- **不要把重构和玩法/配置/文案改动混在一个提交里**。
- 推 `main` 会触发 CI 与 **10** 个公开镜像仓同步（[`.github/workflows/mirror.yml`](.github/workflows/mirror.yml) 的 `repos` 数组；Reputations、StateCharge 尚无镜像 repo）—— **推送前先跟用户确认**。
- 改了 `buildSrc` 会触发全量重编；异常时 `.\gradlew.bat --stop` 后重试。

## 共享模块的参考实现

**Contract 是 `modules/cubex-*` 的参考适配插件**（2026-08-06 确立）。写别的插件时按它抄；两边不一致以 Contract 为准。

具体含义：

- 插件里**不留共享工具的本地副本**。Contract 已删掉自己的 `Text`，改用 `CubexText`（`plugin.text()`）。发现共享模块缺能力，**改 `modules/`，不要在插件里绕过**。
- 新 Kotlin 源码放 `src/main/kotlin`。部分早期迁移插件的 `.kt` 仍在 `src/main/java`，Gradle 已兼容；不要只为移动目录制造大范围无行为 diff。厂商 vendored 的 `Metrics.java` 留在 `src/main/java`。
- 有状态的 store 实现 `Reloadable` + `Terminable`，直接 `bind(store)`，别再手写 `bind(Runnable { store.flush() })`。
- reload 用 `ReloadChain`：分阶段命名、`addIf` 表达"上一步失败就别跑这几步"、`ReloadReport` 告诉服主是哪一段炸的。
- 语言文件所有段（不只 `messages.*`）都走 `I18nService`，值用 MiniMessage。
- 帮助、用法、纠错和子命令补全走 `CommandGuide` + `CommandGuideView`（`ContractCommandHelp` 是参考写法），不要再手写帮助列表。
- 根命令补全走 `CubexCommandSuggestions.root(...)`；它统一处理 Paper `BasicCommand` 的空参数数组与 Bukkit 的空首参数形态，调用方不要在根补全门禁前读取 `args[0]`。
- 可选服务适配器按 Contract 的 Reputations bridge：本地行为先完成、桥失败只降级、不得缓存跨 reload 的 provider；事务型连接另做幂等领域 API。

这一轮为此补的共享 API（都带测试）：`CubexPlugin.text()/log()/messager()` 放开为 public；`ReloadChain` 加 `ReloadFailurePolicy`/`addIf`/`ReloadReport`；`I18nService.rawOrNull`；`LegacyTextToMiniMessageStep.AngleBrackets.PRESERVE`。

## 已定决策（别"顺手修"）

- **Railway 的源码包就是 `org.cubexmc.metro`，主类 `org.cubexmc.metro.Metro`，与 Metro 完全同名——这是有意保留的**（2026-08-02 用户确认）。理由：Metro 的线路控制等功能更新可以直接搬到 Railway；Metro 与 Railway **本就不支持同时安装**。同理 Railway 的 `build.gradle.kts` 把 cloud / scoreboardlibrary / geantyref relocate 到 `org.cubexmc.metro.lib.*` 也**不要改**。
- **Reputations 的 4 个 `.java` 是故意的 Java API 面**（`org.cubexmc.reputations.api`），不要迁 Kotlin。
- **Contract 的 Regions escrow API 是 provider-owned Kotlin API 面**：Regions 只能经 `cubex-integrations` 反射连接，不能增加 Contract 项目依赖；资金 operation id 和两边 lease/metadata 不得绕过。
- **Clarity 编译到 Java 21**（用 1.21 属性 API），全仓其余插件是 17；`jarGate` 已按各插件的 java release 分别校验。

## 当前迁移基线

- **Kotlin 迁移与 `cubex-core` 接入已于 2026-08-16 收口**：全部插件 opt-in Kotlin 并继承 `CubexPlugin`；**10 个** `cubex-*` 模块均使用 Kotlin。剩余 `.java` 仅为 vendored `Metrics.java`、Reputations 的公开 Java API，以及 Metro/Railway 的必要互操作 shim；不要为了文件计数迁掉它们。
- Railway 的迁移批次、共享能力审计和“能不能复用 Metro `.kt`”的两步判据原在 `KOTLIN_MIGRATION_RUNBOOK.md`，该文件已于 `484c1f6` 随 13 份计划文件一并删除；**需要时从 git 历史取**（`git show 2783844:KOTLIN_MIGRATION_RUNBOOK.md`）。它们不是待办清单。

## 已知脆弱点

- `Metro:TrainTravelDisplayControllerTest.shouldThrottleUpdatesToConfiguredInterval` 偶发 `World unloaded`（Bukkit `Location` 对 mock World 持弱引用，被 GC 即抛），重跑即过。
- `Railway/.claude/worktrees/` 有历史 agent worktree 副本（已 gitignore、未跟踪），会污染全目录 grep 与文件计数；统计以 `kotlinMigrationStatus` 或 `<Plugin>/src` 为准。
- **Kotlin 的块注释可以嵌套**：KDoc 里写 glob（例如把 `org/cubexmc/core/` 和两个星号连写）会因为
  `/` 后面紧跟 `*` 而**打开一个嵌套注释**，之后的 `*/` 只关掉内层，外层注释把文件剩下的部分全吃掉。
  症状是编译器在**完全不相关的行**报 `Missing '}'` / `Identifier expected` / `Unclosed comment`
  （2026-08-19 在 `buildSrc/CubexPackaging.kt` 实际踩到）。注释里要写 glob 就用 `//` 行注释。
- PowerShell 5.1 的 `Set-Content -Encoding utf8` 会写 BOM，javac 直接报 `illegal character: '﻿'`；脚本改源码文件请用 `[System.IO.File]::WriteAllText($p, $t, (New-Object System.Text.UTF8Encoding($false)))`。
