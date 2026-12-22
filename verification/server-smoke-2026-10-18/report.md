# CubeX 12 插件隔离 Paper 实服冒烟报告（2026-10-18）

> 任务：`task-5` — 对当前工作树构建出的 12 个插件候选包做「加载 → 启用 → 命令注册 → 插件 reload → 干净停服」的真实服务器冒烟，产出可复核证据。
>
> **本报告不替代真人 / 多人 / 资金验收。** 没有玩家客户端登录、没有 GUI 操作、没有 Vault 资金变动、没有多人流程、没有 Folia。未覆盖项见 §9，PLAN 勾选不得据此把对应项写成"已验收"。

---

## 0. 结论摘要

| 项 | 结果 |
|---|---|
| 12 个候选 jar 全部加载 → 启用 | ✅ 通过（Paper 26.1.2：分 A/B 两轮，12/12 唯一覆盖） |
| 命令注册（`/plugins` 可见、各插件 help/reload 有响应） | ✅ 通过；1 个第三方交互问题：全栈下 `/sc` 被 CMI 动态命令抢占（§7 F3） |
| 插件 reload（12 个插件的 reload 路径） | ✅ 12/12 命令返回成功；reload 后 `/plugins` 仍 17/17 在线、无插件被禁 |
| 干净停服 / disable 顺序 / 数据落盘 | ✅ 通过：全部插件执行 `Disabling`，store 文件在停服时写入；无残留 java |
| 本插件导致的 ERROR/SEVERE/Exception | **最终候选（第三遍）**：仅 **EcoBalancer「Could not rename the log file.」**（既有已知问题，§7 F5），其余 0；第二遍发现并已修复的 Metro/Railway fallback console 缺陷见 §7 F6.1 |
| 旧数据迁移 | ✅ 观测到 BookLite / Contract / EcoBalancer / Metro / MountLicense / Regions / RuleGems 的 config/lang/data 迁移及备份；Railway、StateCharge 旧数据已是当前版本（§5） |
| 真实缺陷 | 共 3 个，全部已修复并复跑验证：① StateCharge 无 economy provider 时 disable 抛出 `IllegalStateException: service not initialized`（§7 F1/F1.1）；② Metro/Railway 最终包 Bukkit fallback 在 console 上参数类型不匹配（§7 F6.1）；③ Railway zh_CN `help_header` 仍写 Metro（§7 F2，含 lang v3→v4 迁移修复）。第三遍最终候选 12/12 加载/启用/reload/停服通过 |
| 附加 Paper 1.18.2 / Java 17 最小版本冒烟 | ✅ 第一遍 5 插件×2 轮；第三遍用最终 Metro/Railway jar 各再跑一次启用+reload+停服，均通过（§7.1） |
| 候选包演进 | 第一遍快照 2026-10-18 09:41:56（12 jar）→ 第二遍 Lead 最终候选（6 个变化，§13）→ 第三遍 Metro/Railway 修复包（§14）。**最终结论只对第三遍 hash 成立**（[candidate-jar-sha256-final.csv](logs/candidate-jar-sha256-final.csv)）；10:35 复核 build/libs 仍与之逐字节一致 |

**环境（详见 [logs/environment.txt](logs/environment.txt)）**

| 项 | 值 |
|---|---|
| 主机 | Windows 11 10.0 (amd64)，24 逻辑核 / 32 GB RAM（冒烟期间空闲内存 1.3–3.1 GB，无 OOM） |
| 服务端 | 用户提供的 **Paper 26.1.2-53-main@39a1aa5**（MC 26.1.2，Implementing API version 26.1.2.build.53-stable，jar sha256 `69341888…A351CAF`） |
| Java | 测试服自带 **OpenJDK 25.0.2+10-69**（`test server 26.1.2\jdk-25.0.2`） |
| 启动参数 | `-Xms512M -Xmx2048M -Dfile.encoding=UTF-8 --add-modules=jdk.incubator.vector -jar paper-26.1.2-53.jar --nogui` |
| 服务端设置 | offline mode、`enable-rcon=true`（仅 harness 本机使用）、`level-type=minecraft:normal`、view/simulation distance=4、`allow-end=false`、`restart-on-crash=false`、每轮全新世界 |
| 附加平台 | **Paper 1.18.2-388**（jar sha256 `0578F18F…C9D01F05`）/ **Java 17.0.16 (Zulu)** |
| 隔离目录 | `%TEMP%\cubex-server-smoke-2026-10-18\servers\<run>`（仓库外）；仓库写入仅 `verification/server-smoke-2026-10-18/` |
| 第三方栈 | Vault `1.7.3-CMI`、CMI `9.8.7.5`、CMILib `1.5.9.6`、Lands `8.0.2`、LuckPerms `5.5.11`（只读复制自 26.1.2 测试服的 jar 与配置）；FAWEReplacer 的硬依赖 WorldEdit 使用本机 `worldedit-bukkit-7.4.2`（来源与 hash 见 environment.txt，测试服无 WorldEdit） |
| 旧数据 | 只读复制测试服 `plugins/<Plugin>` 到隔离服后再放新 jar；**未向用户测试服写入任何内容** |

---

## 1. 方法

1. **冻结候选包**：2026-10-18 09:41:56 把 12 个 `<Plugin>/build/libs` 非 plain shadow jar 复制到仓库外快照目录并算 SHA-256（[candidate-jar-sha256-snapshot.csv](logs/candidate-jar-sha256-snapshot.csv)）；之后所有服务器只安装快照 jar。报告中的"候选包"均指该快照（§11 给出期间被重建的 jar）。
2. **隔离服务器**：从用户测试服**只读复制** Paper jar、`eula/server/bukkit/spigot/commands` 配置、第三方插件 jar 与配置、`libraries/versions/cache`；在 `%TEMP%` 下启动，独立端口 + RCON 密码。世界每轮新生成（无 rail / 无地图 provider）。
3. **Metro / Railway 分轮**：两者 `plugin.yml` 的 main 都是 `org.cubexmc.metro.Metro`，**同服不能共存**（AGENTS.md 已定决策）。因此：
   - **run-a**：11 个插件（含 Metro，不含 Railway）
   - **run-b**：11 个插件（含 Railway，不含 Metro）
   - 12/12 唯一覆盖。
4. **迁移证据**：隔离服启动前把测试服旧 `plugins/<Plugin>` 整个复制进去；boot 日志记录 `Migrated … (backup: …)`，§5 对照旧/新版本号。
5. **驱动命令**：RCON（TCP 直连，harness 自带客户端）。Paper 26.1.2 接受带前导斜杠的命令；**Paper 1.18.2 的 RCON 只接受不带前导斜杠的命令**（`/plugins` → "Unknown command"，`plugins` → 正常，§8）。每条命令输出原文保存在 [logs/commands-*.txt](logs/)。
6. **停服**：RCON `stop` → 等待 java 进程退出（每轮确认 pid 消失后才启动下一轮）→ 检查 `Disabling` 顺序、ERROR 归属与数据文件落盘；最后一轮结束后检查 `Get-Process java`，**没有任何带 smoke 路径的 java 残留**。
7. **日志归属**：全量日志留在仓库外临时目录；仓库只保留精选摘录（[logs/run-*-<Plugin>.log](logs/)、[logs/run-*-errors.log](logs/)、[logs/run-*-platform.log](logs/)），每份文件带平台/`Done`/来源说明头。

**轮次时间线**

| 轮次 | 平台 | 启动–就绪 | 停服 | 结果 |
|---|---|---|---|---|
| preflight | Paper 26.1.2 / Java 25 | 09:48:21–09:48:42（21.8 s） | 09:48:57 | 第三方栈基线：6 插件加载，Vault→CMIEconomy、Lands 集成 WorldEdit。注：09:47 第一次尝试因端口 25600 已被本机其它进程占用（`BindException`）而失败，本轮未计为插件问题，改用 25810 端口重跑 |
| run-a | Paper 26.1.2 / Java 25 | 09:49:02–09:49:32（28.8 s） | 09:53:03 | 11 插件 + Metro |
| run-b | Paper 26.1.2 / Java 25 | 09:53:11–09:53:49（32.1 s） | 09:54:30 | 11 插件 + Railway |
| run-118a | Paper 1.18.2 / Java 17 | 09:54:51–09:55:29（28.3 s） | 09:56:33 | 5 插件 + Metro |
| run-118b | Paper 1.18.2 / Java 17 | 09:56:58–09:57:58（45.4 s） | 09:58:26 | 5 插件 + Railway |
| alias-with-cmi | Paper 26.1.2 / Java 25 | 09:58:46–09:59:11 | 09:59:22 | `/sc` 别名隔离对照（CMI 在） |
| alias-no-cmi | Paper 26.1.2 / Java 25 | 09:59:34–10:00:44 | 10:01:28 | `/sc` 对照（CMI 不在）+ StateCharge 缺陷复现 |

---

## 2. 逐插件结果（Paper 26.1.2 主目标）

> 本表是**第一遍 09:41:56 快照**的结果；第二遍最终候选（Contract/EcoBalancer/Metro/Railway/Regions/StateCharge 新包）与第三遍 Metro/Railway 修复包均已按同样流程复跑，结果见 §13/§14。最终候选 hash 见 §11。


| 插件（jar / plugin.yml 版本） | 轮次 | 加载+启用 | `/plugins` | reload 命令 → 结果 | 本插件 ERROR/SEVERE/Exception | 迁移 | 停服 |
|---|---|---|---|---|---|---|---|
| **BookLite** 0.1.0 | A+B | ✅ `BookLite 0.1.0 enabled.` | ✅ | `/booklite reload` → `配置与语言已重新加载。` | 0 | config v1→v2、lang zh_CN/en_US v1→v2（均留备份） | ✅ clean |
| **FAWEReplacer** 1.0.4 | A+B | ✅（依赖 WorldEdit 7.4.2 已加载）`FAWEReplace 已启用！` | ✅ 显示为 Paper Plugin | `/fawereplace status` → `当前没有正在进行的清理任务。`；`/fawereplace reload` → `配置已成功重新加载！` | 0（WorldEdit 自身有"未测试该 MC 版本"WARN，第三方） | 测试服无旧数据目录 → 新建默认 config/lang | ✅ clean |
| **MountLicense** 0.1.0 | A+B（+1.18） | ✅ `MountLicense 0.1.0 enabled.` | ✅ | `/ml admin reload` → `配置已重新加载。` | 0 | config v2→v3（备份）；载入旧 `vehicles.yml` 2 条记录、9 个 profile | ✅ clean |
| **Contract** 0.1.0 | A+B（+1.18） | ✅ `Contract enabled with 3 stored contracts.` | ✅ | `/contract admin reload` → `配置已重新加载，旧 GUI 会话已关闭。` | 0（1 条 `Could not save templates.yml …already exists` WARN，见 §6） | lang zh_CN/en_US v3→v7（各补 48 个 SALE 键，留备份）；Vault→CMIEconomy 已连接；Reputations 桥已连接 | ✅ clean |
| **EcoBalancer** 1.2.1 | A+B | ✅ | ✅ | `/eb reload` → `Configuration file has been successfully reloaded.`；`/eb migrate check` → config v5 / lang v7 up to date | **2 条 ERROR（既有问题）**：enable + disable 各一条 `Could not rename the log file.` | lang en_US v4→v7（迁移 + 补键）；config v5 已最新 | ✅ clean |
| **RuleGems** 1.1.1 | A+B | ✅ | ✅ | `/rg help`、`/rg reload` → `配置已重新加载！`、`/rg doctor` → 8 宝石/8 实例/后端 LuckPerms/0 警告 0 错误 | 0（`/rg reload` 回归通过，历史崩溃未复现） | lang zh_CN/en_US v2→v3（备份） | ✅ clean |
| **Metro** 1.1.9 | A（B 不装） | ✅ `Metro(Modern) has been enabled!` | ✅ | `/m help`、`/m reload` → `Configuration reloaded successfully.`；reload 后重载 6 stops/2 portals/7 语言 | 0 | config v3→v5、`lines.yml` 数据迁移（备份 `lines.yml.bak-1.4`）、7 个 lang v3→v4 | ✅ clean |
| **Railway** 0.4.0 | B（A 不装） | ✅ `Railway has been enabled!` | ✅ | `/rw help`、`/rw reload` → `配置重新加载完成。`；reload 后重载 3 stops/语言，未再生成列车 | 0 | config v3 已最新（无迁移）；旧 lines/stops/journeys/fare-journal/travel_times 正常载入 | ✅ clean，`No active train locations to persist` |
| **Clarity** 1.0.0 | A+B | ✅ `Clarity enabled. auto-clean-on-join=false dry-run=true` | ✅ | `/clarity reload` → `Clarity config reloaded. …` | 0 | 旧 config 无版本号，原样加载 | ✅ clean |
| **Reputations** 1.0.0 | A+B（+1.18） | ✅ `Reputations enabled.` | ✅ | `/reputation reload` → `配置已重载。`；`/reputation fields` → 4 个 Contract 字段 | 0 | 测试服无旧数据目录 → 新建 config；**Contract 注册的 4 个字段全部注册成功**（跨插件 API 通路） | ✅ clean |
| **Regions** 0.1.0 | A+B | ✅ `Regions enabled with 1 configured regions.` | ✅ | `/regions validate` → `区域配置校验通过。`；`/regions reload` → `Regions 已重载。` | 0（lang 迁移 WARN 见 §6） | templates v1→v2（备份）、lang zh_CN/en_US v6→v11；载入旧 `regions.yml` 1 个场地；Lands 集成 "3rd party plugin hooking into Lands: Regions" | ✅ clean |
| **StateCharge** 0.1.0 | A+B | ✅ `StateCharge enabled with 3 configured states (3 enabled), 0 active states, billing every 60s.` | ✅ | `/statecharge admin reload` → `重载完成。`；`/statecharge list` → 3 个状态/费率 | 0 | config v2 / states v2 已最新；旧 `economy.account: cubex_bank` 解析为 CMIEconomy 账户（升级路径正常） | ✅ clean |

补充：
- `/plugins` 在两轮里均为 **17/17**（11 个候选 + CMI/CMILib/Lands/LuckPerms/Vault/WorldEdit），reload 后再次检查仍 17/17、无红色（被禁）插件。
- Metro/Railway 在 Paper 26.1.2 启动时都打印 `Registered Metro Bukkit fallback commands.` / `已为 Minecraft 26.1+ 启用 Bukkit 命令兼容层。`——说明该版本上 cloud/Brigadier 命令注册走的是候选包内置的 Bukkit 兼容层，且实测命令可用（§6 注）。
- 全栈下 `/sc` 别名失效（CMI 抢占），`/statecharge` 正常；详见 §7 F3。

**命令注册/响应明细**（原文见 [commands-run-a.txt](logs/commands-run-a.txt)、[commands-run-b.txt](logs/commands-run-b.txt)）：

| 插件 | 执行的命令 | 响应 |
|---|---|---|
| BookLite | `/booklite reload` | ✅ `配置与语言已重新加载。` |
| FAWEReplacer | `/fawereplace status` / `reload` | ✅ 任务状态 / 配置重新加载 |
| MountLicense | `/ml admin reload` | ✅ `配置已重新加载。` |
| Contract | `/contract admin reload` | ✅ `配置已重新加载，旧 GUI 会话已关闭。` |
| EcoBalancer | `/eb reload` / `/eb migrate check` | ✅ 重载成功 / v5+v7 up to date |
| RuleGems | `/rg help` / `/rg reload` / `/rg doctor` | ✅ 帮助 / 重载 / 0 警告 0 错误 |
| Metro | `/m help` / `/m reload` | ✅ 帮助 / `Configuration reloaded successfully.` |
| Railway | `/rw help` / `/rw reload` | ✅ 帮助 / `配置重新加载完成。` |
| Clarity | `/clarity reload` | ✅ `Clarity config reloaded. auto-clean-on-join=false dry-run=true` |
| Reputations | `/reputation reload` / `/reputation fields` | ✅ 重载 / 4 个字段 |
| Regions | `/regions validate` / `/regions reload` | ✅ 校验通过 / 已重载 |
| StateCharge | `/statecharge admin reload` / `/statecharge list` | ✅ 重载完成 / 3 状态列表 |

---

## 3. jar SHA-256 与 plugin.yml 关键字段（第一遍快照）

快照时间 **2026-10-18 09:41:56**（CSV：[candidate-jar-sha256-snapshot.csv](logs/candidate-jar-sha256-snapshot.csv)）。全部为**非 plain** shadow jar。 本表是**第一遍**测试包；最终候选（第二/三遍）hash 与复跑证据见 §11/§13/§14。

| 插件 | jar | SHA-256 | plugin.yml version | api-version | depend / softdepend | folia-supported |
|---|---|---|---|---|---|---|
| BookLite | booklite-0.1.0.jar | `049DBE167AB0B3245F65F641638B805317A441ED6DAB1E25E14E743CA4D867E0` | 0.1.0 | 1.18 | — | — |
| FAWEReplacer | FAWEReplace-1.0.4.jar | `5BAE168CA3DE8B370657A2DE825E6E8DDCCD670676DC0193418276A396B0B824` | 1.0.4 | 1.20 | depend: WorldEdit | — |
| MountLicense | mountlicense-0.1.0.jar | `D5E53AE5B91B909678CC02CD48B2913CC572F7D822D66B2EFCC4A55984571E1A` | 0.1.0 | 1.18 | soft: Vault | — |
| Contract | contract-0.1.0.jar | `7C8CFF2C2E7117FACA58CFB5B2BBC0946B6785C34788FFB781BEBF248D194D04` | 0.1.0 | 1.18 | depend: Vault；soft: Essentials, CMI, EssentialsX, Reputations, PlaceholderAPI | true |
| EcoBalancer | EcoBalancer-1.2.1.jar | `234DD59648169D0C683500C3030EFCA14F5F7BFF2BBF638D5B51C2EF7D2D21CC` | 1.2.1 | 1.16 | depend: Vault；soft: Essentials, CMI, CMIEconomy, XConomy, TheNewEconomy, iConomy, Gringotts, PlaceholderAPI | true |
| RuleGems | RuleGems-1.1.1.jar | `FCCB57E6DDBE6C546ADA15D60D559A6F90FAE0278DCC74F999BEF89715D7A0CE` | 1.1.1 | 1.16 | soft: LuckPerms, Vault, QuickShop-Hikari, CoreProtect | — |
| Metro | metro-1.1.9.jar | `237126B7ED6CF8BB2D284925DBF6DE4E94538920EEBA54261BA32A4D289140DE` | 1.1.9 | 1.18 | soft: ViaVersion, Geyser-Spigot, floodgate, Vault, BlueMap, dynmap, squaremap | true |
| Railway | railway-0.4.0.jar | `4DF39817D6279E08DC3BCDC91657EE8AB3E9B460517D5A8D7E5812556922D982` | 0.4.0 | 1.18 | soft: ViaVersion, Geyser-Spigot, floodgate, Vault, BlueMap, dynmap, squaremap, PlaceholderAPI | true |
| Clarity | Clarity-1.0.0.jar | `27ED5C891A181029710DE30EA3056D8F0B70D73EC84429DC69F90C12C473A4F7` | 1.0.0 | 1.21 | — | — |
| Reputations | Reputations-1.0.0.jar | `9366127AA63758998B56D0FE2A69C2BA4BCE81B36BE51286FE63494DE84D790A` | 1.0.0 | 1.18 | soft: PlaceholderAPI | — |
| Regions | regions-0.1.0.jar | `F41D9F0A38E07B40F1C952BC86D71F2DD81EBE07B7EB971CFFF6E0CA33310C41` | 0.1.0 | 1.21.11 | soft: Lands, RuleGems, Contract | true |
| StateCharge | statecharge-0.1.0.jar | `16339A54EF8B450D73ED115AE0F6C33048C36B33CEDA6B591C46057EA16D3D27` | 0.1.0 | 1.21 | depend: Vault；soft: Essentials, CMI, EssentialsX | true |

- plugin.yml 的 version 与 jar 文件名/`/plugins` 显示版本一致；无 plain jar 被误装。
- Metro/Railway 的 `commands:` 段不在 plugin.yml 中（cloud 命令框架动态注册），因此用 `/m`、`/rw` 实测而非从 plugin.yml 静态核对；Regions 同样没有 `commands:` 段，`/regions` 动态注册实测可用。
- FAWEReplacer 的 `depend: [WorldEdit]` 在本环境靠额外本地 WorldEdit `7.4.2` 满足（测试服 26.1.2 的 `plugins/` 没有 WorldEdit）；WorldEdit 启动有 `not been tested with the current Minecraft version` WARN，但加载/Lands 集成/命令均正常。
- **Regions 打包差异（Lead 已修的 `net/kyori` 副本问题，证据）**：第一遍快照 `regions-0.1.0.jar`（`F41D9F0A…`）含 **541 个 `net/kyori/**` 条目**（Paper 已提供 Adventure，release-checklist 明确要求 jar 内不得有额外 Adventure 副本）；冒烟期间重建的 `A884272A…` 已降到 **0 个 `net/kyori` 条目**，总条目 2131→1589。本报告第一遍冒烟用的是旧包 `F41D9F0A…`（加载/启用/reload/停服结果见 §2），**最终候选需以 `A884272A…`/最终 hash 复跑**（§13）。

---

## 4. 迁移证据（旧数据 = 测试服 26.1.2 的 `plugins/<Plugin>` 副本）

| 插件 | 测试服旧版本 | 新 jar 版本 | 观测到的迁移/结果 | 备份 |
|---|---|---|---|---|
| BookLite | config v1 / lang v1 | v2 / v2 | `Migrated config.yml from v1 to v2`、两个 lang v1→v2 | `plugins\BookLite\backups\migrations\20261018-094931\` |
| Contract | config v6 / lang v3 | v6 / v7 | lang zh_CN/en_US v3→v7（含 `Added 48 SALE language keys`）；3 份旧合同正常载入 | `plugins\Contract\backups\migrations\20261018-094925\` |
| EcoBalancer | config v5 / lang v4 | v5 / v7 | lang en_US v4→v7（en_US 是旧数据里唯一语言文件）；`/eb migrate check` 复核 v5/v7 up to date | `plugins\EcoBalancer\backups\migrations\20261018-094930\` |
| Metro | config v3 / lang v3 / lines schema 1 | v5 / v4 / schema 1 | config v3→v5；`Migrated Metro data file: lines.yml`；7 个语言文件 v3→v4 | `plugins\Metro\backups\migrations\20261018-094930\`、`lines.yml.bak-1.4` |
| MountLicense | config v2 / lang v2 | v3 / v2 | config v2→v3；载入 9 profiles + 2 条旧载具记录 | `plugins\MountLicense\backups\migrations\20261018-094929\` |
| Railway | config v3 / lang v3 / data schema 1 | v3 / v3 | 无版本迁移；旧 lines/stops/journeys/fare-journal/travel_times 全部载入（3 stops），economy.account 空 → 提示票房销毁 | — |
| Regions | config v4 / templates v1 / lang v6 | v4 / v2 / v11 | templates v1→v2、lang v6→v11（分步补键 WARN）；载入 1 个旧场地；旧 `effect-escrow.yml` v1 保留 | `plugins\Regions\backups\migrations\20261018-094928\`（templates）与 `…094929\`（lang） |
| RuleGems | config v3 / lang v2 | v3 / v3 | lang zh_CN/en_US v2→v3 | `plugins\RuleGems\backups\migrations\20261018-094926\` |
| StateCharge | config v2 / states v2 | v2 / v2 | 无迁移；`economy.account: cubex_bank` 升级路径解析为 CMIEconomy 账户并打印 | — |
| Clarity | 无版本键 | — | 旧 config 原样加载，dry-run 状态保持 | — |
| FAWEReplacer | 无旧数据目录 | — | 生成默认 config/lang（首次安装路径） | — |
| Reputations | 无旧数据目录 | — | 新建 config；Contract 注册 4 字段成功 | — |

> 上表是**第一遍**（09:41:56 快照）的迁移版本。最终候选的迁移变化：**Contract lang v3→8**（ALLIANCE，§13）、**EcoBalancer config v5→6 + lang v4→8**（事件税，§13）、**Railway lang v3→4**（品牌迁移，§14，自定义文案保留）；其余插件迁移路径与第一遍一致。1.18.2 附加轮对同一旧数据再次执行了 BookLite/Contract/Metro/MountLicense/Railway 的迁移路径，结果与 26.1.2 一致（迁移日志见 [logs/run-118a-*.log](logs/)、[logs/run-118b-*.log](logs/)）。

---

## 5. 日志错误归属（Paper 26.1.2 两轮全量扫描）

| 归属 | 行 | 判定 |
|---|---|---|
| **EcoBalancer（本插件，既有问题）** | `[ERROR] [EcoBalancer] Could not rename the log file.`（run-a 09:49:30/09:53:03；run-b 09:53:47/09:54:30） | 真实缺陷但**非本轮引入**：REAL_SERVER_TEST §2.6 已记录为"它自己的文件 logger，与本轮无关"；不影响启用/停服，仅文件 logger 归档失败 |
| Contract（本插件，预期 WARN） | `Could not save templates.yml … because templates.yml already exists.` | 旧服已有 `templates.yml` 时保存默认资源被 Bukkit 拒绝，属升级场景预期提示；无功能影响，旧模板未被覆盖 |
| Regions（本插件，迁移 WARN） | lang v7→11 分步 `added 576/0 missing key(s)` | 语言迁移器的正常日志（补缺失键、不改服主已有值）；迁移后 `/regions validate` 通过 |
| 第三方（CMI/Lands/WorldEdit/Vault） | `[CMILib] New version …`、`[Lands] There is a new version available`、`WorldEdit … not been tested with the current Minecraft version` | 第三方插件自身提示，与候选包无关 |
| 平台/环境 | Offline mode 警告、`*** You are running an outdated version of Minecraft，which is 4 release(s) and 21 build(s) behind!`、spark `async-profiler engine is not supported for your os/arch` | 用户提供的 Paper 构建/环境自带，非插件问题 |
| 本插件 Exception / 堆栈 | **0**（run-a、run-b 均无 `org.cubexmc` 堆栈） | ✅ |

Paper 1.18.2 轮的错误归属见 §7；第二遍（已修复）的 Metro/Railway fallback console 错误与 Railway 旧 lang 品牌问题分别见 §7 F6.1/F2；最终候选（第三遍）全量扫描中，除 EcoBalancer 既有 ERROR 外无本插件 ERROR/SEVERE/Exception。

---

## 6. 发现的问题

### F1（真实缺陷，已报 Lead）StateCharge：Vault 在但无 economy provider 时，disable 路径抛异常

- **jar**：`statecharge-0.1.0.jar`，sha256 `16339A54EF8B450D73ED115AE0F6C33048C36B33CEDA6B591C46057EA16D3D27`（09:41:56 快照；10:03 时 build/libs 已被重建为新 hash，见 §11，需确认新包是否仍存在）。
- **最小复现环境**：隔离 Paper 26.1.2-53 / Java 25.0.2；插件仅 LuckPerms 5.5.11 + **Vault 1.7.3-CMI（无经济 provider，移除 CMI）** + StateCharge；无旧数据。
- **日志原文**（完整控制台：[logs/defect-statecharge-no-provider-console.log](logs/defect-statecharge-no-provider-console.log)）：

  ```
  [10:00:42 INFO]: [StateCharge] Enabling StateCharge v0.1.0
  [10:00:44 WARN]: [StateCharge] Vault economy provider not found. StateCharge will be disabled.
  [10:00:44 INFO]: [StateCharge] Disabling StateCharge v0.1.0
  [10:00:44 WARN]: [StateCharge] Failed during plugin disable.
  java.lang.IllegalStateException: service not initialized
      at org.cubexmc.statecharge.StateChargePlugin.states(StateChargePlugin.kt:186)
      at org.cubexmc.statecharge.StateChargePlugin.suspendOnlineEffectsForDisable(StateChargePlugin.kt:286)
      at org.cubexmc.statecharge.StateChargePlugin.disablePlugin(StateChargePlugin.kt:110)
      at org.cubexmc.statecharge.libs.cubex.core.CubexPlugin.onDisable(CubexPlugin.kt:30)
      at org.cubexmc.statecharge.libs.cubex.core.CubexPlugin.onEnable(CubexPlugin.kt:21)
  ```
- **根因（只读源码判断，未改代码）**：`onEnable` 因无 economy provider 主动请求禁用；此时 `service`（StateChargeService）尚未初始化，而 `disablePlugin()` 无条件调用 `suspendOnlineEffectsForDisable()`，其主线程分支 `states().suspendAll(...)` 通过 `states()` 的 `?: throw IllegalStateException(...)` 抛出。正常全栈（CMI economy 存在）不触发。
- **影响**：配置错误（Vault 在、经济插件被移除/禁用）时，启用失败本身符合预期，但 disable 过程再抛异常并打印 `Failed during plugin disable.`，违反 `StateCharge/docs/release-checklist.md`「启动日志无 … Vault … 错误」的发布要求；同时失败后 `/sc`、`/statecharge` 命令仍留在命令表，执行会得到 `CommandException: Cannot execute command … plugin is disabled.`（次生现象，属探测行为）。
- **未改代码**；建议 owner 在 `disablePlugin()` 对 `service`/`scheduler` 未初始化做 guard，或让 enable 失败路径不进入 suspend。

### F1.1（Lead 修复后的复跑验证，2026-10-18 10:06）✅

- **修复声明（Lead）**：`StateChargePlugin.disablePlugin()` 改为按实际初始化状态清理（新增 `runDisableCleanup()`：`service`/`scheduler` 未构造直接返回，Folia 分支保留），并加 `StateChargePluginLifecycleTest` 两条回归；`:\StateCharge:test/build/jarGate` 通过。
- **修复包**：`StateCharge/build/libs/statecharge-0.1.0.jar` sha256 **`BE907C32ABD1D9DBAD27DFCC66D26D52EC399D99BEC6B72E18F2A3D18955FE48`**（10:03:18）。
- **复跑场景**（与缺陷复现完全同构）：隔离 Paper 26.1.2-53 / Java 25.0.2；仅 LuckPerms 5.5.11 + Vault 1.7.3-CMI（无经济 provider）+ 新 StateCharge；**全新数据目录**。
- **AFTER 日志原文**（完整：[fix-verify-statecharge-no-provider-AFTER-console.log](logs/fix-verify-statecharge-no-provider-AFTER-console.log)）：

  ```
  [10:06:16 INFO]: [StateCharge] Enabling StateCharge v0.1.0
  [10:06:17 WARN]: [StateCharge] Vault economy provider not found. StateCharge will be disabled.
  [10:06:17 INFO]: [StateCharge] Disabling StateCharge v0.1.0
  [10:06:17 INFO]: Done (…)! For help, type "help"
  ```

  复跑日志中 **0 条 `ERROR`、0 条 `Failed during plugin disable`、0 条 `service not initialized`、0 条 `org.cubexmc` 堆栈**；插件仍按设计在缺失 provider 时自禁用（`/plugins` 中显示为红色 disable 状态），符合预期降级。
- **BEFORE/AFTER 对照**：[fix-verify-statecharge-before-after.log](logs/fix-verify-statecharge-before-after.log)（BEFORE 日志保留：[fix-verify-statecharge-no-provider-BEFORE-console.log](logs/fix-verify-statecharge-no-provider-BEFORE-console.log)）。
- 结论：**F1 已在 jar `BE907C32…` 上修复并验证**；该 jar 仍需进入最终候选包的第二遍全栈冒烟（§13）以确认正常启用路径无回归。

### F2（已修复并验证）Railway `/rw help` 标题曾仍写 "Metro"

- **问题（第一遍）**：第一遍快照 jar 的 `lang/zh_CN.yml` `help_header` 为 `Metro 管理员命令帮助`（en_US 已是 Railway）；第二遍最终候选早期构建（`F86497BD…`）里仍是旧文案。
- **修复（Lead）**：7 个语言 `command.help_header` 与 `gui.main_menu.title` 改为 Railway 品牌，并把 `lang-version` 从 3 升到 4，新增 `RailwayBrandingLanguageStep` 迁移：**只替换逐字仍等于旧官方默认值**的字段，服主自定义文案保留。
- **第三遍验证（最终 jar `70699FDF…`）**：
  - 旧 lang 数据（v3，zh_CN help_header 仍是旧 "Metro 管理员命令帮助"）+ 人为加入自定义 `gui.main_menu.title: 服主自定义主菜单XYZ` 启动；
  - 7 个语言全部 `lang-version: 3→4` 并留备份（`plugins\Railway\backups\migrations\20261018-102341\…`）；
  - help_header 全部变 Railway（zh_CN `Railway 管理员命令帮助`、en_US `Railway Admin Command Help`、de_ES/es_ES/nl_NL/tr_TR/zh_TW 各自本地化 Railway）；
  - `gui.main_menu.title` 的官方旧默认 → Railway，**自定义 zh_CN title 原样保留**；
  - 运行时 `/rw help` zh 与 en 均显示 Railway 头部（[commands-run-b3-zh.txt](logs/commands-run-b3-zh.txt)、[commands-run-b3-en.txt](logs/commands-run-b3-en.txt)）。
- BEFORE/AFTER： [railway-language-migration-BEFORE.txt](logs/railway-language-migration-BEFORE.txt) / [railway-language-migration-AFTER.txt](logs/railway-language-migration-AFTER.txt)。
- 结论：**F2 关闭**（升级旧 lang 与新装/重置语言两条路径均验证）。

### F3（第三方交互问题）全栈下 `/sc` 别名被 CMI 动态注册的命令抢占

- run-a/run-b 全栈（CMI 在）中：`/sc admin reload`、`/sc list` **无任何响应/不执行**；`/statecharge admin reload`、`/statecharge list` 正常。
- 隔离对照（同 jar、同 Paper）：
  - `alias-with-cmi`（Vault+CMI+CMILib+StateCharge）：`/sc` 无响应，`/help sc` 显示为一个 **Description/Usage 为空**的命令；`/statecharge` 正常 → [alias-with-cmi.txt](logs/alias-with-cmi.txt)
  - `alias-no-cmi`（移除 CMI/CMILib 后 StateCharge 因无 provider 未启用，无法在干净环境复测成功路径；但结合 `run-a` 的 `/help Bukkit` 分组可见 `/afk`、`/air`、`/actionbarmsg` 等一串**无描述动态命令**，与 CMI 动态命令注册特征一致）
- 判定：**环境/第三方问题，不是 StateCharge 代码回归**；但用户真实测试服同时安装 CMI，README/文档大量示例用 `/sc`，在真实服上这些示例会落到 CMI 的命令。建议文档与 PLAN 注明 `/statecharge` 为可靠入口，并在 CMI 配置中排查 `sc` 命令别名冲突。

### F4（1.18.2 观察项，待确认归属）`CraftLegacy Initializing Legacy Material Support`

- Paper 1.18.2 的 5 次 boot（第一遍 118a/118b、第二遍 118a2、第三遍 118a3/118b3）都在 **Contract enabling 之后约 1 秒**出现：
  `[ERROR]: [STDERR] [org.bukkit.craftbukkit.v1_18_R2.legacy.CraftLegacy] Initializing Legacy Material Support. Unless you have legacy plugins and/or data this is a bug!`
- A/B 两轮唯一共同的变化点是 Contract；但日志没有堆栈，无法直接定位调用方（Metro/MountLicense/Railway 等也使用可配置 Material 名称）。**不宣称已归属**，建议后续用最小插件集（仅 Contract）确认；Paper 26.1.2 上无此问题。

### F5（既有已知问题复现）EcoBalancer 文件 logger `Could not rename the log file.`

- enable + disable 各一条 ERROR；REAL_SERVER_TEST §2.6 已记录为既有问题（"它自己的文件 logger，与本轮无关"）。本轮只复现，不重复归因。

### F6（信息）Metro/Railway 在 Paper 26.1.2 走 Bukkit 命令兼容层

- 启动日志：`Registered Metro Bukkit fallback commands.` + `已为 Minecraft 26.1+ 启用 Bukkit 命令兼容层。`
- `/m help`、`/m reload`、`/rw help`、`/rw reload` 实测均可用；若未来移除该 fallback，需要重新验证 26.1.2 的命令注册。

### F6.1（第二遍发现 / 第三遍已修复并验证）fallback 命令在 console 上 `argument type mismatch`

- **症状（第二遍最终候选 Metro `571D766A…` / Railway `6CE4C8F6…`）**：控制台执行 `/m gui`、`/m line info l1`、`/rw gui`、`/rw board`、`/rw line info l1` 时，日志出现
  `ERROR [Metro|Railway] Failed to execute fallback Metro command` + `java.lang.IllegalArgumentException: argument type mismatch`
  （`org.cubexmc.metro.lifecycle.BukkitFallbackCommandRegistration$MetroFallbackCommand.execute(BukkitFallbackCommandRegistration.kt:152/153)`），控制台只收到 help 头，无法执行这些子命令。
- **根因（Lead）**：参数构建先判 `CommandSender` 再判 `Player`（Player 继承 CommandSender），控制台被填进 `Player` 形参 → 反射类型不匹配。
- **修复（Lead）**：Player 优先；需要玩家上下文的子命令在 console 直接返回本地化 `players_only` 文案。
- **第三遍验证（最终 Metro `F7EC3118…` / Railway `70699FDF…`）**：console 上述 5 条命令全部返回
  zh `§c该命令仅限玩家使用。` / en `§cThis command can only be used by players.`；日志 **0 条** `Failed to execute fallback` / `IllegalArgumentException` / SEVERE 堆栈；`/m help`、`/m reload`、`/rw help`、`/rw reload` 仍正常。
- 证据：[fix-verify-metro-railway-fallback-before-after.log](logs/fix-verify-metro-railway-fallback-before-after.log)、[commands-run-a3-zh.txt](logs/commands-run-a3-zh.txt)、[commands-run-b3-zh.txt](logs/commands-run-b3-zh.txt)、[commands-run-b3-en.txt](logs/commands-run-b3-en.txt)。
- 结论：**F6.1 关闭**。该缺陷只影响 console/命令方块等非 Player 来源；玩家来源路径无法在无客户端环境验证（§8 未覆盖项）。

---

## 7. 附加：Paper 1.18.2 / Java 17 最小版本冒烟

**目的**：验证 1.18 声明（`api-version: 1.18`）的插件在最低支持线能加载/启用/reload/停服。环境：Paper `1.18.2-388`（jar sha256 `0578F18F…C9D01F05`）+ `C:\Users\Angus\.jdks\azul-17.0.16`（17.0.16+8-LTS），Vault `1.7.3-b131` + EssentialsX `2.20.1-dev+27`（旧测试服提供）。

| 插件 | run-118a（Metro 轮） | run-118b（Railway 轮） |
|---|---|---|
| BookLite 0.1.0 | ✅ 启用，`/booklite reload` OK，config/lang v1→v2，停服 clean | ✅ 同左 |
| MountLicense 0.1.0 | ✅ 启用，`/ml admin reload` OK，config v2→v3；`CAMEL/HAPPY_GHAST` 等新 EntityType 警告（1.18 无该实体，按 profile 降级，非崩溃） | ✅ 同左 |
| Contract 0.1.0 | ✅ 启用 `Contract enabled with 3 stored contracts.`，`/contract admin reload` OK，lang v3→v7 | ✅ 同左 |
| Reputations 1.0.0 | ✅ 启用，`/reputation reload` / `/reputation fields` OK（4 个 Contract 字段） | ✅ 同左 |
| Metro 1.1.9 | ✅ 启用，`/m help`、`/m reload` OK | —（不装） |
| Railway 0.4.0 | —（不装） | ✅ 启用，`/rw help`、`/rw reload` OK |

- 两轮均 `Done`，停服 `Disabling` 顺序正常，无 `org.cubexmc` 异常；`/plugins` = 7（5 候选 + Vault + Essentials）。
- **RCON 差异**：Paper 1.18.2 的 RCON 只接受**不带前导斜杠**的命令；带 `/` 会得到 vanilla "Unknown command. Type \"/help\" for help."（不是插件问题，harness 已适配）。
- 观察：`[STDERR] CraftLegacy…`（§6 F4）；MountLicense 新实体 profile 警告（预期降级）；Vault 更新检查 `FileNotFoundException https://api.papermc.io/...`（网络/环境）。
- 未包含：EcoBalancer/RuleGems（1.16 声明但本轮按任务只装指定 1.18 声明集）、Clarity/Regions/StateCharge（编译目标 1.21+/1.21.11，不适用 1.18）、FAWEReplacer（api-version 1.20）。

---

### 7.1 第三遍（最终 Metro/Railway 修复包，Paper 1.18.2）

- `run-118a3`（Metro `F7EC3118…`）/ `run-118b3`（Railway `70699FDF…`），插件集合同 §7，Vault+EssentialsX：
  - 两轮均正常启用、`m reload`/`rw reload` 成功、`plugins` 显示 7/7、正常 `stop` 且 disable 顺序完整；无 `org.cubexmc` 异常；
  - Railway 在 1.18.2 上也执行了 lang v3→v4 迁移（7 语言、留备份），`/rw help` 显示 `Railway 管理员命令帮助`；
  - 1.18.2 原生命令注册下，console 执行 `/rw gui`、`/rw line info l1` 返回平台级提示 `CraftRemoteConsoleCommandSender is not allowed to execute that command. Must be of type Player`（非异常、无堆栈，属 1.18 命令框架行为）；
  - `CraftLegacy` 观察项（F4）仍出现，归属未定；
  - 环境观察：`run-118a3` 首次 `/m` 命令时 Paper 1.18.2 出现一次 server-thread watchdog dump（"not responded for 11 seconds"），栈为 cloud 类懒加载；主机当时有并行 Gradle 构建、IO 争用，服务器随后恢复并完成 reload/stop，无插件异常。摘录见 [run-118a3-environment-threaddump-excerpt.log](logs/run-118a3-environment-threaddump-excerpt.log)。
- 结论：最终 Metro/Railway jar 在 1.18.2 最低支持线的启用/reload/停服路径通过。
## 8. 未覆盖项（**不得**当作已验收）

- **无玩家客户端**：没有 Java/Bedrock 图形客户端登录；所有命令来自控制台（console op）。因此未覆盖：
  - 玩家侧命令/选择器（`@s`/`@p`/`@r`/`@a`）、玩家权限节点与 LuckPerms 命中、玩家聊天输入（Contract/Regions/Metro/Railway/EcoBalancer 的聊天提问链）。
  - GUI：所有插件的主菜单/交易页/合同大厅/线路设置界面等；Clarity 的 scan/sweep/purge 实际清理、StateCharge 状态开关与计费（体型/飞行效果、离线不计费、保险），MountLicense 钥匙/召回/停车/多人信任，Regions 比赛全流程、装备与资金托管，RuleGems 兑换/委任，BookLite 书籍读取/转换。
  - 世界相关：无铁轨/无载具，Metro/Railway 只验证了 reload 与旧数据载入，**没有发车/载客/票款**；Regions 只验证 1 个旧场地载入与 validate，无战斗；RuleGems 未放置/兑换宝石。
- **无 Vault 资金变动**：仅验证 Vault provider 连接日志（CMIEconomy / Essentials Economy），未做任何 withdraw/deposit、余额核对、税款路由、退款/双付核账。WAGER/托管（Regions↔Contract）仍以既有隔离证据为准。
- **无多人**：没有第二名玩家、没有 Folia、没有跨区域/线程矩阵。
- **迁移矩阵有限**：只覆盖用户测试服当前旧数据版本；未覆盖更老版本组合、损坏存档、`.bak` 回退、崩溃中断后的恢复（StateCharge/Regions/Contract/Contract journal 等）。FAWEReplacer、Reputations 无旧数据，首次安装路径之外未验。
- **停服只测了正常 `stop`**：未做 kill -9/断电式崩溃、未做 shutdown 中途异常；Railway 的 dirty-shutdown 回收、Regions/Contract 的资金恢复不在本轮。
- **reload 只从控制台**：未验证玩家执行 reload 的权限差异、活跃 GUI 会话/进行中比赛的 reload 行为。
- **第三方交互有限**：Vault+CMI+CMILib+Lands+LuckPerms+WorldEdit 加载成功；未验证 Lands 真实领地流程、CMI 与插件命令冲突全表、ViaVersion/Bedrock、地图 provider、PAPI（本环境未装 PAPI，Reputations/Contract 的 PAPI 连接仅按 softdepend 缺席降级）。
- **FAWEReplacer**：只验证状态/重载，未启动任何清理任务（且测试服无 WorldEdit，本次用外部 7.4.2 满足依赖；用户真实服若装 FAWE 而非 WorldEdit，`depend: [WorldEdit]` 的满足方式需要单独确认）。
- **Paper 26.1.2 是用户提供的构建**（自带提示"4 releases/21 builds behind"）；未来版本行为变化不在本轮范围。
- 机器内存偏紧（空闲 1.3–3.1 GB），未做压力/TPS/长稳测试；世界为新生成（无旧世界结构）。
- 快照之后被重建的 6 个 jar（§11）**未用新包复跑**，其结论只对快照 hash 有效。

---

## 9. 如何复现

仓库内提供可复现脚本 [`run-smoke.ps1`](run-smoke.ps1)（参数化，不写死用户桌面路径；默认值指向本机位置，可覆盖）。要点：

```powershell
pwsh -File verification/server-smoke-2026-10-18/run-smoke.ps1 `
  -Scenario all `
  -TestServer26 'C:\Users\Angus\Desktop\MC server\test server 26.1.2' `
  -TestServer118 'C:\Users\Angus\Desktop\MC server\test server 1.18' `
  -WorldEditJar 'C:\Users\Angus\Desktop\cubex_community\plugins\worldedit-bukkit-7.4.2.jar'
```

- 服务器目录在 `%TEMP%\cubex-server-smoke-<yyyy-MM-dd>\servers\<run>`；仓库只写 `verification/server-smoke-<date>/logs/`。
- `-DryRun` 只落目录/打印命令计划不启动；`-Scenario a` 可只跑单轮。
- 脚本自带 RCON 客户端、Done 等待、per-plugin 证据摘录、jar SHA-256 台账，结束前检查无 smoke java 残留。
- 手工复现步骤等价于 §1：复制→冻结 jar→按 A/B 两轮装插件→RCON 命令→stop→比对日志。
- **注意**：脚本默认复制测试服的 `libraries/versions/cache` 以复用 paperclip 运行时；第一次运行时 Paper 也可能自行下载/补丁（需要能访问 Mojang/Paper 源）。
- Railway 旧数据里的 `service.enabled: true` 在**隔离副本**中改成 false（新生成世界无铁轨，避免无关的刷车重试）；除此之外不改旧数据。

---

## 10. 过程卫生与残留检查

- 只读性：本任务的复制方向全部是 `用户测试服 → %TEMP% 隔离目录`；未对 `test server 1.18`、`test server 1.21.11`、`test server 26.1.2`、`folia test server` 执行写操作。
- 每轮 `stop` 后确认 java pid 退出才启动下一轮；最终 `Get-CimInstance Win32_Process` 过滤 `cubex-server-smoke-2026-10-18` 路径 → **0 残留**（机器上其余 java 是 Gradle/Kotlin daemon 与 teammate 的进程，未触碰）。
- 仓库写入仅 `verification/server-smoke-2026-10-18/`；未改任何插件源码/根文档/构建脚本；未 `git commit/push/add`；未 `clean`。
- 内存：无 OOM；每轮 `Done` 时间 28–45 s，停服 15–25 s。

---

## 11. 候选包 hash 演进（三遍）与最终候选

| 插件 | 第一遍 09:41:56 快照 | 第二遍最终候选（v2） | 第三遍 Metro/Railway 修复包（最终） | 最终复跑证据 |
|---|---|---|---|---|
| BookLite | `049DBE16…4D867E0` | 未变 | 未变 | 第一遍 §2（hash 未变） |
| FAWEReplacer | `5BAE168C…96B0B824` | 未变 | 未变 | 第一遍 §2（hash 未变） |
| MountLicense | `D5E53AE5…84571E1A` | 未变 | 未变 | 第一遍 §2（hash 未变） |
| Contract | `7C8CFF2C…8D194D04` | `061BBE29EB3DCEDDF7FCC7AEFD14A99838299289F2F977698AE3DE64D75AC869` | 未变 | §13（run-a2/run-b2） |
| EcoBalancer | `234DD596…7D2D21CC` | `351567814D162446AD1A9CFBE887C2A79B21C62A87725B4BA188847E6B2F6A44` | 未变 | §13（run-a2/run-b2） |
| RuleGems | `FCCB57E6…715D7A0CE` | 未变 | 未变 | 第一遍 §2（hash 未变） |
| Metro | `237126B7…289140DE` | `571D766A790933888C47675E3585AEF31CD3897C45C2787136064E158CAD7E06` | **`F7EC3118B5F3BA8529619693CE19CEE301FAF1AED5E48D838AB3785B8FC97462`** | §13（v2）+ §14（第三遍修复验证） |
| Railway | `4DF39817…6922D982` | `6CE4C8F6CB7AA5C86C06A9EC2BC1239A195A51C3832E90EDBBCB709D6BD89026` | **`70699FDF8155A6B3BFF14D5501CCE2C22658FAE69378CA3FB0994332CFE3DDA2`** | §13（v2）+ §14（第三遍修复验证） |
| Clarity | `27ED5C89…473A4F7` | 未变 | 未变 | 第一遍 §2（hash 未变） |
| Reputations | `9366127A…DE84D790A` | 未变 | 未变 | 第一遍 §2（hash 未变） |
| Regions | `F41D9F0A…3310C41` | `A884272A6AA835D5D4844856A89CB2B697FD9D2F7EB591497EB61C6228B4DB86` | 未变 | §13（run-a2/run-b2） |
| StateCharge | `16339A54…16D3D27` | `BE907C32ABD1D9DBAD27DFCC66D26D52EC399D99BEC6B72E18F2A3D18955FE48` | 未变 | F1.1 + §13（run-a2/run-b2） |

- 最终候选 hash 台账：[candidate-jar-sha256-final.csv](logs/candidate-jar-sha256-final.csv)（含 12 个最终 jar 的完整 SHA-256）。
- 2026-10-18 **10:35 复核**：`build/libs` 的 12 个 jar 仍与第三遍实际测试 hash **逐字节一致**（第三遍之后没有新的构建落盘）。
- 第一遍快照台账：[candidate-jar-sha256-snapshot.csv](logs/candidate-jar-sha256-snapshot.csv)；第二遍/第三遍 hash 见 §13/§14。
- 第二遍新增的打包修复证据（Regions）：第一遍 `F41D9F0A…` jar 内有 **541 个 `net/kyori/**` 条目**（总条目 2131），最终 `A884272A…` 为 **0 个**（总条目 1589），见 §3。
## 12. 建议写入根 PLAN 的证据文本（供 Lead 采用，本任务未改 PLAN）

> **2026-10-18 隔离 Paper 26.1.2 实服冒烟（12 插件最终候选包，三遍）**：在仓库外 `%TEMP%` 隔离服（用户提供的 Paper `26.1.2-53-main@39a1aa5` / 自带 JDK `25.0.2+10-69`；Vault 1.7.3-CMI + CMI 9.8.7.5 + CMILib 1.5.9.6 + Lands 8.0.2 + LuckPerms 5.5.11 + WorldEdit 7.4.2；Metro 与 Railway 因同包名分 A/B 两轮）对最终候选 12 个 shadow jar 完成「加载 → 启用 → 命令注册 → 插件 reload → 正常 stop」冒烟：**12/12 启用成功、12/12 reload 成功、`/plugins` 17/17 无被禁、全部 clean shutdown 且 store 落盘、无 `org.cubexmc` 异常**。最终候选 hash：Contract `061BBE29…`、EcoBalancer `35156781…`、Metro `F7EC3118…`、Railway `70699FDF…`、Regions `A884272A…`、StateCharge `BE907C32…`，其余 6 个沿用 09:41:56 快照 hash（`candidate-jar-sha256-final.csv`）。旧数据迁移：BookLite config/lang v1→2、Contract lang v3→8（ALLIANCE 语言与命令已注册）、EcoBalancer config v5→6 + lang v4→8（event-tax 默认关闭）、Metro config v3→5 + lines + lang v3→4、MountLicense config v2→3、Regions templates v1→2 + lang v6→11（`net/kyori` 541→0）、RuleGems lang v2→3、Railway lang v3→4（品牌迁移，自定义文案保留）；Contract→Vault(CMIEconomy)/Reputations 桥、Regions→Lands 正常。Paper 1.18.2-388/JDK17 最小版本：BookLite/MountLicense/Contract/Reputations/Metro/Railway 启用+reload+clean stop 通过。**本轮发现并已修复验证**：① StateCharge 无 economy provider 时 disable 抛 `IllegalStateException: service not initialized`（无 provider 场景复跑已无异常）；② Metro/Railway Bukkit fallback 在 console 上 `argument type mismatch`（修复后返回本地化 players-only，无 ERROR/堆栈）；③ Railway zh_CN `help_header` 仍为 Metro（含 lang v3→v4 迁移，升级旧 lang 与新装均验证）。**范围限制**：无玩家登录/GUI/多人/Vault 资金/Folia/地图 provider，不替代 REAL_SERVER_TEST 的真人验收。证据：[verification/server-smoke-2026-10-18/report.md](verification/server-smoke-2026-10-18/report.md)。最终结论只对 `candidate-jar-sha256-final.csv` 的 hash 成立。

## 13. 第二遍复跑（最终候选 v2：Contract / EcoBalancer / Metro / Railway / Regions / StateCharge）

> 状态：**已完成**。时间 10:09–10:15；run-a2（Paper 26.1.2，Metro 轮）/ run-b2（Paper 26.1.2，Railway 轮），插件集合同 §2，旧数据仍从用户测试服只读复制。最终候选 hash 与 Lead 清单逐字节核对一致。

| 插件 | 第二遍 hash | 轮次 | 启用 | reload 命令 | 本插件错误 | 停服 | 复跑要点 |
|---|---|---|---|---|---|---|---|
| Contract | `061BBE29…` | A2+B2（+1.18） | ✅ | `/contract admin reload` ✅ | 0 | ✅ | lang v3→v8 迁移留备份；ALLIANCE 命令已注册（console 返回"这个命令只能由玩家执行"）；`/contract help` 在升级服仍使用旧 help 文案（迁移保留旧值，新装 jar 默认含 alliance 行） |
| EcoBalancer | `35156781…` | A2+B2 | ✅ | `/eb reload` ✅ | 仅既有 `Could not rename the log file.` | ✅ | config v5→6、lang v4→8 迁移；`/eb migrate check` v6/v8 up to date；`event-tax.enabled: false`（默认关闭，无事件监听注册/无异常） |
| Metro | `571D766A…` | A2 | ✅ | `/m help`、`/m reload` ✅ | **F6.1 fallback console 缺陷**（第三遍已修） | ✅ | 命令注册正常；console `/m gui` 等报 `argument type mismatch`（见 F6.1） |
| Railway | `6CE4C8F6…` | B2 | ✅ | `/rw help`、`/rw reload` ✅ | **F6.1 fallback console 缺陷** | ✅ | lang 迁移 v3→4；但**旧 lang 文件保留旧 Metro 文案**（迁移保留已有值；`lang-version` 当时未升），见 F2 |
| Regions | `A884272A…` | A2+B2 | ✅ | `/regions validate`、`/regions reload` ✅ | 0 | ✅ | 启用/validate/reload 正常；jar 内 `net/kyori` 541→0 |
| StateCharge | `BE907C32…` | A2+B2 | ✅ | `/statecharge admin reload`、`/statecharge list` ✅ | 0 | ✅ | F1 修复包正常启用路径无回归（无 provider 场景另见 F1.1） |
| BookLite / FAWEReplacer / MountLicense / RuleGems / Clarity / Reputations | 未变（与第一遍相同） | A2+B2 | ✅ | 各自 reload ✅ | 0 | ✅ | hash 未变，复用第一遍结论并在此确认 |
| （1.18.2 第二遍） | Contract `061BBE29…`/Metro `571D76…` | run-118a2 | ✅ | `/contract help`/`alliance`/`m reload` 等（部分响应受环境卡顿影响） | 仅 `CraftLegacy` 观察项 | ✅ | Contract lang v3→v8 在 1.18.2 也成功；RCON 批量在 1.18 首次 class 加载时遇到一次 watch-dog 卡顿（主机并行构建 IO 争用，服务器恢复） |

第二遍日志摘录：[logs/run-a2-*.log](logs/)、[logs/run-b2-*.log](logs/)、[commands-run-a2.txt](logs/commands-run-a2.txt)、[commands-run-b2-zh.txt](logs/commands-run-b2-zh.txt)、[commands-run-b2-en.txt](logs/commands-run-b2-en.txt)。

---

## 14. 第三遍复跑（Metro / Railway 修复包，最终候选）

> 状态：**已完成**。时间 10:23–10:33；Metro `F7EC3118…`、Railway `70699FDF…`，其余 10 个 jar 与第二遍相同。Paper 26.1.2：run-a3（Metro 轮）/ run-b3（Railway 轮）；Paper 1.18.2：run-118a3 / run-118b3（最小集）。

| 验证点 | 结果 |
|---|---|
| 12 个最终 jar 的 SHA-256 | ✅ 与 Lead 第三遍清单逐字节一致（[candidate-jar-sha256-final.csv](logs/candidate-jar-sha256-final.csv)） |
| run-a3 / run-b3 全栈加载+启用 | ✅ 17/17（11 候选 + 6 第三方），无 `org.cubexmc` 异常 |
| 各插件 reload 命令 | ✅ 全部成功（`/contract admin reload`、`/eb reload`/`migrate check`、`/rg reload`/`doctor`、`/booklite reload`、`/ml admin reload`、`/clarity reload`、`/reputation reload`、`/regions validate`+`reload`、`/statecharge admin reload`+`list`、`/fawereplace status`+`reload`、`/m reload`/`/rw reload`） |
| **F6.1 fallback console 修复** | ✅ Metro `/m gui`、`/m line info l1`；Railway `/rw gui`、`/rw board`、`/rw line info l1`：console 返回 zh `该命令仅限玩家使用。` / en `This command can only be used by players.`；日志 **0** 条 `Failed to execute fallback Metro command` / `IllegalArgumentException` / SEVERE 堆栈；BEFORE/AFTER 见 [fix-verify-metro-railway-fallback-before-after.log](logs/fix-verify-metro-railway-fallback-before-after.log) |
| **F2 Railway 语言迁移** | ✅ 旧 lang（v3 + 旧 Metro 头 + 人为自定义 zh title）启动→7 语言 v3→4（留备份）、help_header 全部 Railway 本地化、自定义 title 保留；`/rw help` zh/en 运行时均显示 Railway；BEFORE/AFTER 见 [railway-language-migration-BEFORE.txt](logs/railway-language-migration-BEFORE.txt) / [AFTER](logs/railway-language-migration-AFTER.txt)、[commands-run-b3-zh.txt](logs/commands-run-b3-zh.txt)、[commands-run-b3-en.txt](logs/commands-run-b3-en.txt) |
| 其他插件错误 | 仅 EcoBalancer 既有文件 logger `Could not rename the log file.`（enable/disable 各 1 条，非本轮引入） |
| 停服 | ✅ run-a3/run-b3 全部插件 `Disabling` 顺序完整、数据落盘、无残留 java |
| 1.18.2 最终 Metro/Railway | ✅ run-118a3/run-118b3：启用 + reload + 停服通过；Railway lang v3→4 在 1.18.2 同样执行；1.18 原生命令下 console player-only 子命令返回平台级提示（无堆栈）；`CraftLegacy` 观察项仍在（F4）；一次 IO 争用导致的 1.18 server-thread 卡顿已恢复（[run-118a3-environment-threaddump-excerpt.log](logs/run-118a3-environment-threaddump-excerpt.log)） |

第三遍日志摘录：[logs/run-a3-*.log](logs/)、[logs/run-b3-*.log](logs/)、[logs/run-118a3-*.log](logs/)、[logs/run-118b3-*.log](logs/)、命令输出 [commands-run-a3.txt](logs/commands-run-a3.txt)、[commands-run-a3-zh.txt](logs/commands-run-a3-zh.txt)、[commands-run-b3-zh.txt](logs/commands-run-b3-zh.txt)、[commands-run-b3-en.txt](logs/commands-run-b3-en.txt)、[commands-run-b3-rest.txt](logs/commands-run-b3-rest.txt)、[commands-run-118a3.txt](logs/commands-run-118a3.txt)、[commands-run-118b3.txt](logs/commands-run-118b3.txt)。

**最终结论（只对最终 hash 成立）**：12 个插件最终候选包在隔离 Paper 26.1.2（JDK25）+ 用户第三方栈下全部通过「加载 → 启用 → 命令注册 → reload → 正常停服」冒烟；新增的 ALLIANCE/EcoBalancer 事件税/StateCharge 修复/Metro-Railway fallback 修复/Railway 品牌迁移/Regions 瘦身均在最终包上复验通过；仅剩 EcoBalancer 既有文件 logger ERROR（预期外但非本轮引入）与 1.18 的 `CraftLegacy` 观察项待归属。**本报告不替代真人/多人/资金验收**，未覆盖项见 §8。

*报告最终版生成时间：2026-10-18 10:37 (America/New_York)；作者：server-smoke（task-5）。*