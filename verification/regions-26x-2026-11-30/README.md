# Regions：Minecraft 26.x 兼容与机器人实服验证（2026-11-30）

> 第一轮：版本兼容与常用流程；第二轮（文末）：剩余玩法、Folia、Lands、Contract 与边界场景。

> 范围：只有 Regions。目标是"在最新 Paper 上能用，玩家和管理员常规操作不出问题"。
> **这不是真人验收**：玩家由 mineflayer 机器人扮演，没有图形客户端、没有 Lands/Contract/Vault、
> 没有 Folia。`Regions/PLAN.md` §10.2 的 RG-V 真人项不因本记录勾选。

## 结论

| 项 | 结果 |
|---|---|
| 最新版本 | Paper **26.3-270**（2026-11-29，stable，Java 25）；26.1.2-53 同测 |
| 字节码链接 | 最终 jar 对 26.3 / 26.1.2 / 1.21.11 运行时类路径：1049 个 API 引用 **0 个无法解析**（对照：1.18.2 报 19 个，证明扫描有效） |
| 加载 / 迁移 / 命令 | 26.3 与 26.1.2 均启用成功；lang v11→v12 迁移带备份；`doctor`/`create`/`bind`/`mode set`/`validate`/`publish`/`reload`/`history`/`audit` 正常 |
| 双人决斗（26.1.2，2 机器人，中英各一） | 报名→准备→托管装备→倒计时→击杀→结算→原物品归还，无掉落物、无复制；断线后重登自动归还 |
| 大乱斗（26.1.2，3 机器人） | 玩家击杀 + 岩浆死亡 → "最后存活"胜者正确；淘汰者再报名被拒；三人原物品归还 |
| GUI 爬取（管理员中/英 + 玩家中） | 10 + 10 + 3 个不同页面，无原始键名、无 `MemorySection`、无未解析 `<标签>` |
| 自动化 | `:Regions:test` 全绿（新增回归见下），`:Regions:build`、`:Regions:shadowJar --rerun-tasks`、`:Regions:jarGate` 通过 |

最终候选 jar：`Regions/build/libs/regions-0.1.0.jar`
SHA-256 `88C3FD80F138C897BF4CAA789E3D51A641DFFDC83F8AD8CE5EBBBEFBC01D150C`（机器人与实服跑的是 `86F58C32…`；之后只按代码审查把运行时装备解析的数量 `trim()` 与校验对齐，重建后 `88C3FD80…` 重新做了三版本链接扫描与全量自动化）。

## 发现并修复的问题

| # | 现象（谁会遇到） | 根因 | 修复与回归 |
|---|---|---|---|
| 1 | **所有带装备托管的比赛开赛即中止**（玩家）：`Failed to prepare … Empty itemstack cannot be serialized`，见 `logs/run1-prefix-26.1.2.txt` | CraftBukkit 对空护甲/副手槽给 AIR，Paper ≥1.20.5 的 `serializeAsBytes()` 拒绝空物品。**不是 26.x 独有**，1.21.11 同样会触发；单测用 mock 物品没覆盖 | `CombatGearStore.encodeItems` 把空物品按空槽写；`ModeGearEscrowTest` 新增用例 |
| 2 | **3 人及以上大乱斗开赛必失败**（玩家）：`Index 2 out of bounds`，见 `logs/ffa-prefix-26.1.2.txt` | 出生点分配用"已分配数 % 总点数"去索引缩小后的空闲列表 | `MatchSpawns.nextFree`；`MatchSpawnsTest` 新增用例 |
| 3 | 报名提示写 `/regions game <id> ready`（玩家） | 调用点没传 `id` | 补参数；新增 `MessagePlaceholderCoverageTest` 扫描全部字面量调用点 |
| 4 | 被淘汰时聊天栏出现 `MemorySection[path='game.match.eliminated'…]`（玩家）；"取消准备"广播丢失；详情页"高级设置"按钮显示键名（管理员） | 同层 `eliminated` 与 `eliminated.broadcast` 等带点键冲突，Bukkit 把后者当子路径覆盖字符串 | 改名为 `eliminated-notice` / `unready-notice` / `gui.detail.advanced.name`；`LanguageFileTest` 新增冲突检测 |
| 5 | 管理详情页三个按钮显示 `gui.detail.manage.name` 等（管理员） | 单行字符串键被当成 name/lore 节读取 | 改用 `named(text(...))`；新增 GUI 键覆盖测试 |
| 6 | 玩法卡片标题露出 `<dark_gray>`（管理员） | 旧式 `&` 颜色串里混入 MiniMessage 标签 | 改用 `Ui.DARK_GRAY` |
| 7 | 英文玩家看到 "reward: 无"；胜者被称为 "Beaten:"/"对手/败者"；中文界面标题 "Region:"/"Source:"（玩家/管理员） | 标签按服务器语言渲染；文案错误；漏翻 | 改按接收者语言（`labelFor`/`GameArg.key`）；更正文案 |
| 8 | `mode set x dual-pvp` 回"已设为 dual-pvp"，到 validate 才报两条错（管理员） | 未知玩法直接存进草稿 | 当场拒绝并列出可选玩法；草稿不动 |
| 9 | 物品 ID 拼错报"格式不对"；`IRON_SWORD:abc` 被当成 1 个放行（管理员） | 校验把"不存在"和"格式错"混成一条 | 新错误码 `item-unknown`；非数字数量判为格式错 |
| 10 | `help` 里 `mode set` 漏了 `free_event`、`free_for_all`；重载日志只有一个总数（管理员） | 文案过时；日志信息不足 | 更新帮助；日志分出错误/警告数与涉及场地 |

既有安装：lang **11 → 12**（`LangV11ToV12Step`）补 4 个新键，并**只在值与旧默认逐字相同时**替换帮助清单、胜者文案与中文标题；服主自定义过的值不动，迁移前自动备份。

## 复现

服务器都在仓库外的隔离目录（`%TEMP%\cubex-regions-26.3\servers\{a,b}`）运行，离线模式、RCON 只在本机使用
（脚本里的 RCON 口令是这台一次性测试服的，不是任何真实服务器的凭据）。

1. Paper 26.3-270：`https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest`
   （sha256 `23a8affe…2610cb3`）；Java 25.0.2（`test server 26.1.2\jdk-25.0.2`）。
2. 链接扫描（JDK 25 的 ClassFile API，无第三方依赖）：
   `java tools/linkcheck/LinkCheck.java <regions.jar> <已启动过一次的服务器目录>`。
3. 机器人：`tools/bots` 里 `npm install` 后 `node duel.js` / `node ffa.js` / `node gui.js <名字> <en_us|zh_cn> "regions gui" 2`。
   mineflayer 4.39.0 只支持到 26.1 协议，所以玩家流程在 **Paper 26.1.2** 上跑；
   26.3 上用 ViaBackwards 5.12.3 桥接时机器人被以 `invalid_player_movement` 踢出（工具链限制，与 Regions 无关），
   因此 26.3 只覆盖加载/迁移/管理员命令/链接扫描，不覆盖机器人对局。

## 未覆盖（仍按 Regions/PLAN.md §10.2 执行）

真人客户端与 GUI 手感、Folia 26.x、Lands Nation 工会战、Contract/Vault 奖励、竞速/捉迷藏机器人对局、
16 人容量、停服/崩溃故障矩阵、Purpur。既有安装的中文 `gui.item.region.lore` 里 `Source:` 一行仍是英文（新装已译；列表值未纳入逐字替换），
淘汰提示把击杀者名字直接接在句尾、双方同时断线被记为"同归于尽"——均为文案细节，未改。

## 第二轮：剩余玩法与边界（同日）

用户要求"检查并修复剩余的全部 case 和玩法"。最终 jar SHA-256
`C2FC64E633E106A98700DC74A7181B9AE69BF062EBCAF9A2B3F9D1AE918D46C9`，`:Regions:test` **399 例**全绿，
build / `shadowJar --rerun-tasks` / jarGate 通过；对 Paper 26.3、Folia 26.1.2、Paper 1.21.11 运行时类路径链接扫描 0 失败；Paper 26.3 重新启动、校验、重载通过。

| 玩法 / 场景 | 平台 | 结果（日志在 `logs/round2/`） |
|---|---|---|
| 自由活动：进入加 scale 0.5 + 速度 II、PvP 拒绝、离开全部撤销 | Paper 26.1.2、Folia 26.1.2 | 通过；Folia 上逐 0.5 秒采样四次进出，生效/撤销均在 1 秒内 |
| 跑步竞速：两人投票开赛、检查点、终点名次与用时、全员完赛、原物品归还 | Paper、Folia | 通过 |
| 划船竞速：须先上船才能准备、开赛、退出后按阵容变化中止并归还 | Paper | 通过；机器人无法驾驶船只，完赛判定改为核对 Paper 26.1.2 字节码：`handleMoveVehicle` 会为骑乘者触发 `PlayerMoveEvent`，竞速进度据此推进（马赛同理） |
| 捉迷藏：3 人、躲藏期攻击不计、释放后被找到转为寻找者、全员找到寻找者胜 | Paper、Folia | 通过 |
| 双人决斗 BO1 / BO3（回合超时平局、跨回合比分）、中途 `leave`、`reload`、停服重启 | Paper（BO1 另在 Folia） | 通过（修复后） |
| 大乱斗 3 人 | Paper、Folia | 通过 |
| 工会战 + 真实 Lands 8.0.2 | Paper | Lands 来源与工会提供方可用；无 Nation 时发布通过、选队命令说明原因、非国家成员报名被拒（中英各自语言）。**机器人无法创建 Nation**（`/nations create` 无任何回应），真实两国对战仍未验 |
| Contract WAGER 奖励（Vault-CMI 经济） | Paper | 开赛锁定、胜者结算一次：`payouts {PARTY_A=190.00}; sink 10.00`，同一 operation id，lease 清空，余额 +190 与账本一致 |

第二轮修复：

| 现象 | 修复 |
|---|---|
| 三局两胜里主动 `leave` 只淘汰当回合，下一回合又被拉回场上，打满 5 回合判平局；断线同理 | 主动退出/断线（进行中与回合间隔）记为整场弃权 `LEFT`；`MatchRules.afterForfeit` 判剩下一方胜（"对手弃权"）；弃权者看到自己的"按弃权判负"，收尾前仍保持指令封锁（装备仍在托管） |
| 回到场上提示显示 `<players>` 原文；开赛传送到出生点也弹"你已回到" | 状态行带数值渲染；只有真的离场计时中才提示 |
| 插件重载中止比赛时显示"服务器停止" | 新原因"插件重载"（战斗/竞速/捉迷藏三处） |
| 大乱斗/BO1 显示"第 1/1 回合"，BO3 显示"第 1/5 回合" | 单局显示"战斗开始！"；多局显示"第 N 回合（先赢 2 回合者胜，最多 5 回合）" |
| 捉迷藏默认"被找到转为寻找者"，身份提示却说"被攻击会出局" | 按设置选择提示 |
| 淘汰提示把击杀者名字光秃秃接在句尾 | "击败你的是 X。" |

lang v11→v12 迁移在 Paper 26.1.2 上从原始 v11 文件实测：补齐新增键，并只在值与旧默认逐字相同时替换帮助清单、胜者文案、回合开始文案与中文标题，迁移前自动备份。

仍未覆盖：真人客户端、真实两个 Lands Nation 对战、船/马实际驾驶完赛、Purpur、16 人容量、崩溃（非正常停服）注入。
`logs/round2/folia-hide.txt` 来自评审修正前一版 jar（`57CA45A8…`），该修正不涉及捉迷藏。

## 第三轮：Lands 9.4.0（2026-12-01）

用户提供 `Lands-9.4.0.jar`（SHA-256 `152b8c89…b2b3b3`）。在隔离 Paper 26.1.2 上：
- 反射 API 逐项对照 9.4.0 签名；`OptionalApi` 统一按参数类型选重载（`Land.getArea(String)`/`getArea(Location)`）。
- 两国 Alphania（alphaone+alphatwo）/Betania（betaone+betatwo）2 对 2：同国不同领地归队、队友伤害拒绝、全灭判胜、装备归还。
- `enemy-only`：非敌对时报名被拒（双语），`/nations relation enemy add` 后可开赛。
- Lands 领地场地：主人可建、非主人被拒；进出领地 scale 生效/撤销（Lands 9 建地自动 3×3 区块）。
- 基线：访客无 `ATTACK_PLAYER` 的领地里决斗被 Lands 取消伤害、只能超时。改为活动中 Regions 主导后：同一场景决斗分出胜负、
  捉迷藏抓到计数；局外人（同国、无比赛）仍被 Lands 保护（血量不变）。Lands 自己的提示仍会发给攻击者。
- Paper 26.3、Folia 26.1.2 上 Lands 9.4.0 与 Regions 同时启动正常，`doctor` 显示 lands 来源/工会可用。
- 日志含 Lands 授权编号，未复制进本目录。
