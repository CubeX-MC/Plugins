<div align="center">
  <img src="img/ecobalancer.webp" width="112" alt="EcoBalancer Logo">
  <h1>EcoBalancer</h1>
  <p>智能的 Minecraft 经济平衡插件</p>
  <p>
    <a href="https://github.com/CubeX-MC/EcoBalancer"><img src="https://img.shields.io/github/stars/CubeX-MC/EcoBalancer?style=flat-square&logo=github&label=Stars" alt="GitHub Stars"></a>
    <a href="https://github.com/CubeX-MC/EcoBalancer/network/members"><img src="https://img.shields.io/github/forks/CubeX-MC/EcoBalancer?style=flat-square&logo=github&label=Forks" alt="GitHub Forks"></a>
    <a href="https://github.com/CubeX-MC/EcoBalancer/issues"><img src="https://img.shields.io/github/issues/CubeX-MC/EcoBalancer?style=flat-square&label=Issues" alt="GitHub Issues"></a>
    <img src="https://img.shields.io/badge/Java-17%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+">
    <img src="https://img.shields.io/badge/Spigot%20%2F%20Paper-1.16%2B-5D8AA8?style=flat-square" alt="Spigot / Paper 1.16+">
  </p>
  <p>
    <a href="README_en.md">English</a>
    ·
    <a href="https://github.com/CubeX-MC/EcoBalancer">项目主页</a>
    ·
    <a href="https://github.com/CubeX-MC/EcoBalancer/issues">问题反馈</a>
    ·
    <a href="https://modrinth.com/plugin/ecobalancer">Modrinth</a>
  </p>
</div>

EcoBalancer 是一个智能的 Minecraft 经济插件，通过对不活跃玩家实施智能税收系统来优化服务器经济。它促进公平竞争，创造活跃的游戏环境，并为服务器经济提供智能管理解决方案。

## 定位

服务器跑久了会沉淀大量"死钱"——长期不上线玩家账户里锁着的货币。这些钱不参与流通，
却实实在在推高了物价基准。EcoBalancer 的目标是**把死钱重新纳入调控**，
而不是简单地惩罚离线玩家。

它提供的是一套可解释的经济治理机制：服主用策略定义"哪些钱要处理、怎么处理"，
执行过程有互斥保护与进度可查，每一笔扣税进账本，经济影响（基尼系数、集中度、中位数）
在操作前后都有快照，玩家和公告系统能通过 PlaceholderAPI 看到税制状态。

**不做什么**（避免误装）：

- 不自己实现经济，只通过 Vault 操作余额。
- 不做玩家间交易税以外的商业系统。
- 不替服主决定税率——所有阈值与策略都在配置里。

## 主要特点

- 自动化且可配置的税收设置
- 税收收入存入公共账户
- 可配置的**事件税**（默认关闭）：例如 `keepInventory` 生效时的死亡税
- 财富分配直方图
- 玩家余额的基本统计数据（如平均值和标准差）

![Imgur](https://i.imgur.com/0eXcPeO.gif)

![Imgur](https://imgur.com/L7wagZ9.gif)

## 功能特性

- 自动定期（每日/每周/每月）对不活跃玩家账户征税
- 根据余额等级和活跃度自定义扣除率
- 手动征税命令，可按需调整

**注意**：\
EcoBalancer 目前正在测试中。我们建议在部署前进行严格评估。如有bug反馈或建议，请提交 issue。
更新时请保留旧的配置和语言文件；插件启动时会迁移并备份，缺失的语言键也可通过 `/eb migrate run` 合并。

**前置插件**：Vault

## 命令

所有命令需要使用 `/ecobal` 前缀（或别名 `/eb`）：

### 基础命令
- `/ecobal help [命令]`：只列出你能用的命令；写命令名则只看那一条。`tax help`、`tax policy help` 查看税收子命令
- `/ecobal reload`：重新加载配置和语言文件，并重新安排任务；失败时提示出错阶段，详情见服务端日志
- `/ecobal checkall [filters...]`：根据配置与过滤参数更新玩家余额
- `/ecobal checkplayer <player>`：根据配置设置更新指定离线玩家的余额
- `/ecobal gui`：打开 GUI 仪表盘/策略菜单
- GUI 文案可在 `lang/en_US.yml` 或 `lang/zh_CN.yml` 的 `messages.gui` 中调整
- `/ecobal migrate <check|run|backup>`：检查/执行迁移并创建备份
- `/ecobal tax ...`：管理税收配置与策略执行
- `/ecobal tax filter [filters...|clear]`：查看、设置或清空默认征税过滤器，直接写入 `config.yml`
- `/ecobal tax save`：保存所有改过的策略
- `/ecobal tax status`：查看当前征税任务进度
- `/ecobal tax fund`：查看税款账本余额、累计征收和最近一次征税
- `/ecobal tax stats [player]`：查看玩家最近缴税与累计缴税
- `/ecobal policy <list|set|execute>`：转发到 tax 策略管理

### 经济分析命令
- `/ecobal gini [filters...]`：计算基尼系数（衡量贫富差距）。支持可选过滤参数（见下文“过滤参数”）。
- `/ecobal concentration [percentages...] [filters...]`：财富集中度分析，默认显示 Top 1%, 5%, 10%, 20%，也可自定义百分比并附加过滤参数。
- `/ecobal stats <bars> [filters...]`：显示描述性统计和财富分布直方图，bars 为柱数，其余为过滤参数。
- `/ecobal interval [filters...] [alphabet|balance] [page]`：按过滤参数筛选玩家余额并分页显示，可选按名称或余额排序。
- `/ecobal perc <balance> [filters...]`：在给定过滤条件集合下，显示指定余额所处的百分位数。
- `/ecobal report [operation_id]`：查看税收操作报告，显示征税总额、影响人数、税阶分布等
- `/ecobal health [filters...]`：通过多项指标检查服务器经济健康状况，支持过滤参数。
- `/ecobal impact [operation_id]`：查看某次操作的税收影响分析
- `/ecobal trends [days]`：查看经济趋势（基于快照历史）

### 记录管理命令
- `/ecobal checkrecords [page]`：显示所有操作记录
- `/ecobal checkrecord <operation_id> [sort] [page]`：显示特定操作的详细信息
- `/ecobal restore <operation_id>`：恢复特定操作

**别名**：可以使用 `/eb` 代替 `/ecobal`，例如 `/eb gini` 等同于 `/ecobal gini`

## 权限节点

核心权限：

- `ecobalancer.command.ecobal`：主命令入口
- `ecobalancer.command.*`：细粒度子命令权限（`checkall`、`checkplayer`、`stats`、`interval`、`perc`、`checkrecords`、`checkrecord`、`restore`、`gini`、`concentration`、`report`、`health`、`impact`、`trends`、`tax`、`migrate`、`reload`）
- `ecobalancer.gui.view`：打开 GUI 仪表盘
- `ecobalancer.gui.admin`：GUI 策略管理与立即执行
- `ecobalancer.admin`：管理员通知与迁移相关操作
- `ecobalancer.exempt`：免税权限（由配置控制）
- `ecobalancer.exempt.policy.<policy>`：对指定策略免税
- `ecobalancer.exempt.operation.<operation>`：对指定执行类型免税，例如 `checkall`、`checkplayer`、`policy`

### 过滤参数（适用于 gini / concentration / health / stats / interval / perc / checkall 等分析类命令）

写错的过滤条件（如 `d30`、`d:0`）会被拒绝，命令不执行；`config.yml` 里的 `tax-filters` 写错时跳过本次征税并在日志说明。

采用 WorldEdit 风格的 `key:value` 参数，可以与位置参数混用、顺序不限；同一维度多条件取交集（更严格者生效）。示例：

- `d:N`：仅统计最近 N 天内活跃的玩家（基于 `lastPlayed`）。
- `p:N`：仅统计累计在线时长 ≥ N 小时的玩家（从 vanilla `stats/*.json` 读取，插件启动后异步缓存）。
- `l:X`：仅统计余额 ≥ X 的玩家（下界）。
- `u:X`：仅统计余额 ≤ X 的玩家（上界）。
- `lr:P`：仅统计余额 ≥ P 分位阈值（相对下界，P∈[0,100]）。
- `ur:P`：仅统计余额 ≤ P 分位阈值（相对上界，P∈[0,100]）。

组合规则：
- 活跃度维度（`d` 与 `p`）与财富维度（`l/u/lr/ur`）做 AND 组合。
- 财富上下界相互取交集：`min = max(l, percentile(lr))`，`max = min(u, percentile(ur))`；若 `min > max`，结果为空。

示例：
- `/eb gini d:30 lr:80` 仅统计近 30 天活跃且属于 Top 20% 的玩家；
- `/eb concentration 1 10 p:50 l:100000 u:10000000` 在线 50 小时以上且余额在 10万-1000万；
- `/eb stats 20 ur:60` 仅统计不超过 60% 分位的玩家，绘制 20 段直方图。
- `/eb interval d:30 l:10000 alphabet 2` 近 30 天活跃且余额 ≥1万，按名称排序，第 2 页。
- `/eb perc 50000 p:20 lr:10 ur:90` 在线≥20 小时、位于 10%-90% 分位集合内时，余额 5 万处于的百分位。

注意：`p` 依赖 vanilla 统计文件，首次加载可能需要数秒；插件会在后台缓存并增量刷新，尽可能降低影响。

### 税收目标过滤（checkall）

- `config.yml` 新增：
  - `tax-filters: "d:30 p:10 lr:80 l:100000"` 作为 checkall 的默认征税过滤器（可留空表示不过滤）。
  - `record-zero-deduction: false` 当为 false 时，跳过扣款为 0 的记录写入。
- 命令：`/ecobal checkall [filters...]` 支持传入与分析命令相同的过滤参数；传参时将覆盖配置中的 `tax-filters`。

## 配置 (config.yml)

```yaml
language: 'en_US' # 语言 en_US/zh_CN
info-on-login: true # 登录时显示用户信息
record-retention-days: 30 # 记录保留天数
check-time: "20:00" # 时间格式为 HH:mm
check-schedule:
 type: 'weekly' # 选项：'daily'（每日）, 'weekly'（每周）, 'monthly'（每月）
 days-of-week: [2, 4, 6] # 周一、周三、周五（7 = 周六，1 = 周日）
 dates-of-month: [1] # 每月1号
deduct-based-on-time: true
# 以下两个选项仅在 deduct-based-on-time 为 true 时生效
inactive-days-to-deduct: 50 # 开始扣除前的不活跃天数
inactive-days-to-clear: 500 # 清除余额前的不活跃天数
# 扣除的税收等级
tax-brackets:
 - threshold: 100000
   rate: 0.001 # 税率
 - threshold: 1000000
   rate: 0.01 # 税率
 - threshold: null # 无限制
   rate: 0.02 # 税率
tax-account: true # 是否使用税收账户
tax-account-name: 'tax' # 税收账户名称
tax-exempt:
  enabled: true
  global-permission: 'ecobalancer.exempt'
  policy-permission-prefix: 'ecobalancer.exempt.policy'
  operation-permission-prefix: 'ecobalancer.exempt.operation'
debt-mode: 'skip' # skip=余额不足跳过, drain=最多扣到0, allow-negative=允许负数
debt-commands:
  - 'broadcast &e%player% &cdoes not have enough money to pay taxes.'
only-offline-players: true
stats-world: ''
tax-filters: ''
record-zero-deduction: false
file-logging: true # 是否写入插件日志文件 plugins/EcoBalancer/logs/latest.log
require-confirmation: true # 高风险操作是否需要确认
tax-exempt-permission: 'ecobalancer.exempt'
max-deduction-per-player: 0 # 单次最大扣款（0 = 不限制）
min-balance-protection: 0 # 最低余额保护（0 = 关闭）
```

## 税款账本与 PlaceholderAPI

> **税金去向**：`tax-account: false` = 收上来的税直接销毁；开启时转入 `tax-account-name` 指定的账户（两个键的含义未变）。
> 经济插件**拒绝扣款**时不再静默：这一笔记为 0、不进账本，控制台留一条 WARNING；
> 扣到了但没能转进税金账户时，该笔仍算玩家已缴（钱确实从他身上走了），同样留 WARNING 供核账。

EcoBalancer 会把实际扣除的税款写入独立账本，用于 `/eb tax fund`、`/eb tax stats [player]` 和税收报告。若安装 PlaceholderAPI，插件会注册 `ecobal` expansion：

- `%ecobal_tax_fund_balance%`
- `%ecobal_tax_total_collected%`
- `%ecobal_tax_latest_collected%`
- `%ecobal_tax_latest_operation%`
- `%ecobal_player_latest_tax%`
- `%ecobal_player_total_tax%`
- `%ecobal_tax_next_run%`
- `%ecobal_tax_active_policy%`
- `%ecobal_tax_status%`
- `%ecobal_gini%`
- `%ecobal_top1_concentration%`

## 事件税（`event-tax`）

除定时/手动征税外，还可以把税挂在**游戏事件**上。本版实现 `player_death`（玩家死亡），
条件可要求 **keepInventory 生效**，也就是"保背包死亡税"。所有条目都在 `config.yml` 的
`event-tax.entries` 下配置或删除，**不需要为每一种税写监听器**；默认总开关关闭、示例条目
关闭，升级不会突然向玩家收税。

```yaml
event-tax:
  enabled: true # 总开关；false 时不注册事件监听器
  dedupe-window-ticks: 40 # 同一(条目,玩家)重复事件去重窗口（40 tick ≈ 2 秒）
  notify-player: true # 默认是否私聊通知被征税玩家
  entries:
    death-keep-inventory:
      enabled: true
      source: player_death # 目前唯一支持的事件源
      conditions:
        keep-inventory: true # any | true | false
        pvp-only: false
        worlds: []
        ignored-worlds: []
        permission: ''
        exempt-permission: ''
        min-balance: 0.0
        max-balance: 0.0
      amount:
        type: flat # flat | percent | policy
        flat: 50.0
        percent: 0.0
        policy: '' # type: policy 时填 policies/<name>.yml 的名字
        min: 0.0
        max: 0.0
      destination: treasury # destroy | system | treasury
      system-account: '' # destination: system 时必填（Vault 账户名）
      debt-mode: inherit # inherit | skip | drain | allow-negative
      notify-player: true
```

已实现的行为：

- **条件**：`keep-inventory`（`any`/`true`/`false`）、`pvp-only`、世界黑白名单、必须拥有的
  权限、条目免税权限、余额上下限。未知或非法的条目配置会被**拒绝**（不监听、不收税）并在
  控制台写明原因；不会猜一个税率去收钱。
- **税额**：`flat` 定额、`percent` 按余额比例（`0.05` = 5%）、`policy` 复用 `policies/`
  的 bracket / max-deduction / min-balance-protection 系统；`min`/`max` 对最终税额做上下限。
- **去向**：`destroy` 扣款后销毁；`treasury` 进入现有 `tax-account-name` 账户；
  `system` 进入条目自己的 `system-account` 专用账户。账户名规则与 `tax-account-name` 相同。
- **线程**：事件分发线程只捕获事实；余额/Vault 访问在玩家所属线程执行（Paper 主线程原地执行，
  Folia 走实体 region 线程），账本写入异步。
- **账本**：每笔成功征收都会写进 `tax_ledger` 与 `records`（`operation_type=event`、
  `policy_name=条目 ID`），因此 `/eb tax fund`、`/eb tax stats` 与 PlaceholderAPI 占位符
  都会包含事件税。
- **互斥**：与 `/eb checkall` 等运行共用同一把运行锁；批量运行进行中的死亡税会跳过
  （日志有记录），避免同一玩家被并发扣两次。
- **重复/取消**：同一（条目, 玩家）在 `dedupe-window-ticks` 内只处理一次；不可取消的
  `player_death` 没有取消分支，框架已为未来可取消事件源保留该语义。
- **失败**：经济插件拒付或抛异常 = 不扣款、不写账本、控制台 WARNING；扣到了但没能入账 =
  玩家算已缴、账本照记并留 WARNING 供核账。
- `/eb reload` 会按新配置撤销/重装事件监听器；关闭总开关即完全停止监听。

配置版本 6 / 语言版本 8：启动时自动迁移并合并新增的 `event-tax` 键与
`messages.event_tax.*` 语言键，不覆盖服主已写的值（也可用 `/eb migrate run` 手动执行）。

## 迁移命令

- `/eb migrate check`：检查 config/lang 版本状态
- `/eb migrate run`：执行迁移并重载配置
- `/eb migrate backup`：手动创建配置备份

## 常见问题排查

- Vault 缺失导致插件禁用：确认已安装 Vault 与一个经济实现插件。
- 数据量大时命令卡顿：建议使用过滤参数，避开高峰时段执行。
- 语言键缺失或文案异常：执行 `/eb migrate run` 合并最新语言键。
- `trends` 无数据：等待快照定时任务生成至少一条历史记录。

## 依赖升级策略

- 在 `pom.xml` 中通过 properties 固定关键依赖版本。
- 定期检查依赖更新（尤其是 `sqlite-jdbc`），升级后执行完整命令回归。
- 建议分批升级（先构建插件版本，再运行时依赖），便于定位回归和回滚。

[![Forkers repo roster for @CubeX-MC/EcoBalancer](https://reporoster.com/forks/CubeX-MC/EcoBalancer)](https://github.com/CubeX-MC/EcoBalancer/network/members)
[![Stargazers repo roster for @CubeX-MC/EcoBalancer](https://reporoster.com/stars/CubeX-MC/EcoBalancer)](https://github.com/CubeX-MC/EcoBalancer/stargazers)

## 构建

```powershell
.\gradlew.bat :EcoBalancer:build      # 编译 + 测试 + 部署 jar
.\gradlew.bat :EcoBalancer:test       # 只跑测试
.\gradlew.bat :EcoBalancer:jarGate    # 部署 jar 门禁
```

Windows 必须用 PowerShell 跑 `.\gradlew.bat`（仓库路径含空格）。
产物在 `EcoBalancer/build/libs/`；`*-plain.jar` **不要**部署。

## 数据与安全

税收记录、经济快照、税款账本保存在插件数据目录的 SQLite 数据库 `records.db`。
执行中的税务操作有运行互斥，同一时刻不会有两个 checkall 并行。

启用 `file-logging` 时，文件日志只保留一个写入器。启动、重新启用文件日志及停服时归档
`logs/latest.log`；同一分钟内的归档使用不同文件名，压缩失败时保留未压缩文件以便恢复。
`/eb reload` 关闭文件日志会释放写入器，再开启时重新创建。

## 已知边界

- 依赖 Vault 与一个经济 provider；没有 provider 时税收功能不可用。
- 税收只作用于 Vault 可见的余额，不处理其他插件的私有货币。
- 事件税目前只有 `player_death` 一个事件源；事件税默认关闭，静默升级不会改变玩家余额。
- Folia 上事件处理会调度到玩家所属 region 线程，但 Vault 经济提供方自身的 region 安全性
  不在本插件控制范围内（实服验证项见 `docs/event-tax-evidence.md`）。

## 相关文档

- 待办与路线：仓库根 [`PLAN.md`](../PLAN.md)
