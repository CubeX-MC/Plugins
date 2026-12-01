# 兼容性

## 2026-12-01：Lands 9.4.0 与"活动中由 Regions 主导伤害"

- **Lands 9.4.0（2026-11-24 构建）实测兼容**：Regions 通过反射调用的 Lands API 已逐个核对 9.4.0 签名；
  在 Paper 26.1.2 上用机器人跑通真实两国 2 对 2 工会战（同国不同领地归队、队友伤害拒绝、全灭判胜、装备归还）、
  `diplomacy: enemy-only`（非敌对时拒绝报名，Lands 中设为敌对后可开赛）、绑定 Lands 领地的场地
  （主人可建、非主人被拒、进出领地效果生效/撤销）。Lands 9.4.0 在 Paper 26.3 与 Folia 26.1.2 上与 Regions 同时启动正常。
- **行为变化：活动进行中 Regions 主导参赛者之间的伤害。** 比赛开始后，同局对手之间的伤害只按 Regions 规则判定，
  领地保护（例如 Lands 访客没有 `ATTACK_PLAYER`）先取消的伤害会被放行；捉迷藏的"抓到"同理。
  Regions 的隔离（队友、候场、观战、局外人）和场地自己的 `pvp` Flag 仍然生效；与活动无关的伤害继续尊重 Lands 等插件的保护。
  只覆盖领地保护这一层：Regions 在 LOW 优先级记下已被取消的伤害（反作弊的距离/角度检查一般在 LOWEST），这类伤害保持取消，
  捉迷藏也不算抓到；Lands 9.4.0 的 PvP 保护在 NORMAL/HIGH（已从字节码核对），Regions 的判定在 HIGHEST，与插件加载顺序无关。
  Lands 仍会给攻击者发它自己的"这里不能攻击"提示（Lands 没有可拦截的 API 事件），但伤害照常结算；
  不想看到这条提示，可在场地所在领地给访客打开 `ATTACK_PLAYER`。
- Lands 9.x 的国家设置移到 `Lands/Modules/Nations/nations.yml`，建国等级用名字（如 `town`）；
  `/nations create <首都领地> <国名>` 一次给全参数即可（只给首都会弹出输入框）。Lands 8.0.2 的同一写法会误报"名字不能有空格"。

## 2026-11-30：Minecraft 26.x

- **一个 jar 覆盖 Paper 1.21.11 – 26.3**。仍按 1.21.11 API 编译（`api-version: '1.21.11'`，Java 17 字节码）；
  26.x 服务端需要 Java 25，插件本身不需要。对 26.3 / 26.1.2 / 1.21.11 的运行时类路径做字节码链接扫描，0 个无法解析引用。
- 已在隔离的 **Paper 26.3-270** 与 **26.1.2-53** 上完成加载、lang v11→v12 迁移、管理员命令与重载；
  26.1.2 上另用机器人跑通双人决斗、3 人大乱斗、断线重登归还装备与管理/大厅 GUI 爬取。
  26.3 的机器人对局未执行（mineflayer 只支持到 26.1 协议，ViaBackwards 桥接被服务端以移动包校验踢出）。
- **语言基线 11 → 12**：补 4 个键；只在值与旧默认逐字相同时更正帮助、胜者文案与中文标题；迁移前备份。装备、比赛与资金文件 schema 不变。
- **行为变化**：`/regions mode set` 遇到未知玩法直接拒绝，不再先写进草稿；装备预设里写了不存在的物品报 `item-unknown`，
  `物品:非数字` 现在判为格式错误（以前静默按 1 个处理），既有场地重新发布前可能被点名。
- 改了旧语言键的服主：`game.match.unready` / `game.match.eliminated` / `gui.detail.advanced` 原本就被同层带点键覆盖而不生效，
  现在的对应键是 `unready-notice` / `eliminated-notice` / `gui.detail.advanced.name`。
- **行为变化（第二轮）**：比赛进行中或回合间隔主动 `leave`／断线算整场弃权，对手直接获胜；弃权者的原装备照旧在收尾时归还，期间指令仍被封锁。
  插件 `reload` 中止的比赛结果原因从"服务器停止"改为"插件重载"。
- Folia 26.1.2-8 上机器人跑通决斗、大乱斗、竞速、捉迷藏、自由活动，服务端日志无 Regions 线程违规；Lands 8.0.2 与 Contract（Vault-CMI）连接实测见验证记录。
- 证据与未覆盖范围（真实两国工会战、船/马驾驶、真人客户端）见
  [验证记录](../../verification/regions-26x-2026-11-30/README.md)。

## 2026-09-22 候选包变更

- 语言基线 10→11，只补缺键并备份；装备与比赛文件 schema 不变。
- 新增跨玩法占位及临时装备容器保护，依赖临时装备存箱、放置或交给展示实体的玩法需要调整。
- 死亡恢复延到重生下一 tick，先保存玩家数据；写盘失败保留 escrow。
- 已在 Paper 1.21.11 build 132 / Java 21.0.5 完成隔离加载及命令验证；不扩大 Folia、Lands 或 Purpur 支持承诺。
- 未完成的真人门槛见 [本轮记录](completion-2026-09-22.md)。

## 支持矩阵

| 组件 | 状态 | 说明 |
| --- | --- | --- |
| Java 21 / 25 | 必需 | 构建用 21；1.21.11 服务端用 21，26.x 服务端用 25（插件字节码为 17） |
| Paper 1.21.11 | 支持 | 编译 API 基线与最低运行版本 |
| Paper 26.1.2 / 26.3 | 支持，需真人回归 | 2026-11-30 隔离加载、迁移、命令、链接扫描；26.1.2 机器人对局与 GUI |
| Folia | 支持，需真人回归 | `folia-supported: true`，实体操作使用统一调度器；Folia 26.1.2 已有机器人对局证据 |
| Lands | 可选，9.4.0 已实测 | 仅在插件已启用且配置允许时提供 Source/工会能力；活动中参赛者伤害由 Regions 主导 |
| RuleGems | 可选治理集成 | 日常管理仍由 Regions 权限与来源所有权共同判定 |
| Contract | 可选 WAGER 托管 | 仅 `dual_pvp`/`union_war`；缺席时无奖励场地仍可运行 |

## 原生能力

`scale` 依赖服务端存在对应原生 Attribute；默认 `require-native-support: true`。Potion、Sound、Material 与 World 名称在可获得 Bukkit registry/server 时于发布前校验，在纯单元测试环境使用结构校验。

## 升级与回退

升级前备份 `plugins/Regions`。配置含 `config-version`；region 存储、revision、审计、Effect lease 和装备 escrow 都应随备份保留。回退 JAR 前确认旧版本是否识别新 schema；不确定时先在测试服用备份副本验证，禁止直接删除 escrow 文件来“解决”恢复问题。

Lands 或 RuleGems reload 后运行 `/regions validate` 并观察 Source 可用性。外部依赖短暂不可用不应使 Regions 丢失 revision；是否阻止启动由 `required-for-startup` 决定。

Contract 或 Vault 不可用时保留 `reward-funding.yml`，恢复服务后 reload/restart 以相同 operation id 继续。降级旧 Regions JAR 前先确认没有 funding lease；降级 Contract 前先退款或结算所有带 `region-funding-*` metadata 的 WAGER。


### 2026-09-13 行为补充

- `/regions game <id> end`（含 `stop`）改成**两步确认**：第一次执行只打印会结束哪一场、影响多少参赛者与版本号，30 秒内对同一场地再执行一次才真的结束。命令语法与权限没变；本来就没有进行中的比赛时仍直接提示"没有进行中的游戏"。
- 活动大厅新增筛选按钮（玩法循环＋只看可报名＋清除），默认不筛选，老玩家的操作路径不变。
- 创建向导新增阶段 3：选择玩法与地块后进入"设置必填项"页，只列当前玩法需要的格子；缺项时不放行到发布页。中途关闭 GUI 后再次 `/regions create` 会回到该阶段。
- 报名新增一道闸门：如果玩家还有上一局的装备待恢复，报名会被拒绝并说明原因；恢复完成后即可正常报名。
- 装备托管期间禁止丢弃与拾取物品（比赛发的是临时装备）。
- 装备恢复、开赛屏障与结算判定的时序见 [架构](architecture.md) 的"判定时序与保护"。

## 玩法补齐升级要点（2026-09-19，服主侧）

- **语言基线 9 → 10**。升级时 `LangV9ToV10Step` 会把新增的键按同语言内置文本补进服主文件
  （带备份、幂等，自定义值与未知键不动）。跳过这一步会让新文案在真机上显示成键名。
- **新增 `race-escrow.yml`**。竞速现在真的会托管装备，备份与回退时要把它一并纳入；
  和 `combat-escrow.yml`、`round-escrow.yml` 一样，**禁止直接删除它来"解决"恢复问题**。
- **参数校验收紧**。每种玩法只接受自己读取的键。写在别的玩法上的历史参数
  （决斗里的 `seeker-ratio`、工会战里的 `checkpoint-vehicles` 之类）会在
  `/regions validate` 与发布时被点名，需要移除后重新发布。
  **已发布的 revision 继续按原样运行**，收紧只挡住"重新发布"，不会让运行中的场地突然停摆。
- **接管装备的竞速／捉迷藏场地必须配返回点**。没有它，被淘汰的选手会留在赛道里，
  恢复也无处可去。既有场地会在校验时如实报错。
- **行为变化**：走进竞速／捉迷藏场地不再自动报名，必须 `join`；这两类玩法进行期间
  不再放行玩家造成的伤害与负面状态（生物与环境伤害不受影响）。
  依赖"进区即参赛"的自动化脚本需要修改。

## M3–M7 升级要点（服主侧）

- **新玩法模式**：`free_for_all`（单命大乱斗）已登记完整链路——模式 registry、capability descriptor 与参数、校验器、内置模板、双语文案、GUI 玩法页与向导卡片、命令补全。`free_event` 及其他既有玩法语义不变。
- **新权限节点**：`regions.game.join`、`regions.game.spectate`，挂在 `regions.use` children 下默认开放，并由命令实际检查。这两个节点此前被删除过（声明了却没人检查的权限是假承诺），现在随报名与观战的实现一起加回；权限插件里若还留着它们的显式条目，请重新确认取值符合预期。退出比赛不设额外权限：失去参与权限的玩家仍然能退出并拿回装备。
- **新配置键**：`modes.entry-prompt-cooldown-seconds`，默认 60，缺失时按 60 处理，无需版本迁移。走入战斗场地只显示一次带冷却的提示；报名必须显式执行 `/regions game <id> join` 或点大厅按钮。
- **出生点要求**（发布校验，点位格式沿用 `world,x,y,z[,yaw,pitch]`，多个点用 `;` 分隔）：
  - `dual_pvp`：`spawn-points` 必须恰好两个点，否则报错。
  - `union_war`：`spawn-points` 与 `spawn-points-b` 各需至少一个不重复的点；少于每队人数只是警告。
  - `free_for_all`：不重复出生点数不得少于 `max-players`（否则报错），点位间距小于 6 格给警告而不是阻断。
- **人数与时限校验**：`dual_pvp` 的 `best-of` 只接受 `1` 或 `3`，`round-seconds` 必须为正；`union_war` 的 `team-size` 必须在 2–10，`min-unions` 不得大于 `min-players`；`free_for_all` 的 `max-players` 上限 16。
- **模板变化**：内置 `dual_pvp` 带 `best-of: 1`、`round-seconds: 180`、`intermission-seconds: 5` 与两个出生点；内置 `union_war` 用 `team-size`（默认 5）表示每队人数；新增 `free_for_all` 模板（`min-players: 4`、`max-players: 4`、`timeout-seconds: 600`，要开到 16 人需在玩法页继续补出生点）。重新应用模板仍会整体替换草稿中的 Mode、Flags、Effects 与 Triggers，发布前先在预览里确认 diff。
- **已有场地**：已发布 revision 与草稿都保留，不会被后台静默改写。决斗的“恰好 2 人”由服务层强制，不再只依赖模板写 `max-players: 2`。旧场地若缺少新模式要求的出生点或人数设置，`/regions validate` 会报错并阻止重新发布，补齐后再发布。
- **重启与升级**：未收尾的比赛会被中止，不续打半局；中断资金经既有 lease 退款；未确认的装备恢复保留给离线玩家，登录后继续。备份时除既有文件外，把 `matches.yml` 一并纳入；它与装备 escrow、`reward-funding.yml` 是三个独立的真相来源。
- **奖励范围**：`free_for_all` 不接奖励，设置 `reward-source` / `reward-contract` 直接校验失败。
