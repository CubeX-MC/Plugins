<div align="center">
  <h1>Contract</h1>
  <p>玩家对玩家合同平台：资金托管、流程可审计、争议可裁决</p>
  <p>
    <a href="https://github.com/CubeX-MC/Contract"><img src="https://img.shields.io/github/stars/CubeX-MC/Contract?style=flat-square&logo=github&label=Stars" alt="GitHub Stars"></a>
    <a href="https://github.com/CubeX-MC/Contract/network/members"><img src="https://img.shields.io/github/forks/CubeX-MC/Contract?style=flat-square&logo=github&label=Forks" alt="GitHub Forks"></a>
    <a href="https://github.com/CubeX-MC/Contract/issues"><img src="https://img.shields.io/github/issues/CubeX-MC/Contract?style=flat-square&label=Issues" alt="GitHub Issues"></a>
    <img src="https://img.shields.io/badge/Java-17%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+">
    <img src="https://img.shields.io/badge/Paper-1.18%2B-5D8AA8?style=flat-square" alt="Paper 1.18+">
  </p>
  <p>
    <a href="https://github.com/CubeX-MC/Contract">项目主页</a>
    ·
    <a href="https://github.com/CubeX-MC/Contract/issues">问题反馈</a>
  </p>
  <p>
    <img src="https://bstats.org/signatures/bukkit/Contract.svg" alt="bStats">
  </p>
</div>

玩家对玩家合同平台。当前版本提供 SERVICE 委托、WAGER 对赌、PARTNERSHIP 合作、SALE 交易和 ALLIANCE 联盟五类合同，重点保证 Vault/物品托管、接受邀请、确认、裁决、取消退款和管理员仲裁流程正确。

## 定位

Contract 把玩家之间的口头约定变成**有托管、可审计、可裁决**的合同。
钱在合同成立时进入托管，不到结算不落任何一方口袋；每一笔资金流动都先写审计日志再改状态，
宕机与 reload 之后 `余额 + 托管` 仍然守恒。

面向的是需要玩家间可信交易的服务器：接单做工、双方对赌、合作分成、具名玩家物品买卖。
玩家不需要记命令——`/ct` 直达合同大厅，创建与签署在高版本走 Paper 原生 Dialog，
低版本回退到库存 GUI 与聊天输入。

**不做什么**（避免误装）：

- 不是商店/拍卖行插件，不做上架与竞价。
- 不自己实现经济，只通过 Vault 操作余额。
- 不做跨服合同。

## 已实现的合同类型

| 类型 | 形态 | 结算方式 |
|---|---|---|
| **SERVICE 服务** | 发布方单边押注，任意承接方接单 | 发布方确认；配置目标后可由系统自动结算 |
| **WAGER 对赌** | 双方各自押注，对手具名 | 由仲裁者裁决 |
| **PARTNERSHIP 合作** | 双方各自押注 | 双方都确认才成功 |
| **SALE 交易** | 卖家托管完整主手物品组，买家接受时托管价款 | 双方确认后卖家收款，买家领取物品 |
| **ALLIANCE 联盟** | 3 名及以上成员各自托管自己的本金 | 全员签署后全员审批成功各自取回本金；未全签取消/超时只退已注资成员 |

其余类型（借贷）**尚未提供完整可用的玩家流程**，不作为可用功能承诺。
进度见仓库根 [`PLAN.md`](../PLAN.md) §5.1。

## 依赖

- Vault
- 任意 Vault 经济插件，例如 CMI Economy
- Reputations（可选，只镜像 Contract 信誉增量）

运行时目标为 Paper（已在 26.4.1（ALPHA 构建）上检查启动、部分控制台指令与重载），不依赖 QuickShop、Lands、RuleGems、Reputations 或数据库驱动。CMI、Essentials/EssentialsX 仅作为可选的 Vault 经济提供者和加载顺序提示，不是 Contract 的硬依赖。安装 Reputations 后，Contract 会通过可选 Bukkit service 注册七个 `Contract:*` 字段（四个原有履约计数和三个评价统计）并镜像新发生的增量；未安装或桥不可用时，本地 `reputation.yml`、`reviews.yml`、命令与展示照常工作。历史本地值不会自动导入，避免重复计数。Paper 1.21.6+ 使用原生 Dialog 创建/确认界面；较旧 Paper 版本自动回退到库存 GUI 与聊天输入。插件不再打包 AnvilGUI，Adventure 由 Paper 提供。

Contract 同时作为可选提供方发布 `ContractEscrowService`。Regions 安装时可把一个双方已接受、处于 `IN_PROGRESS` 的 WAGER 锁给 `dual_pvp`/`union_war` 场地；Contract 仍独占 Vault 付款、退款、争议与审计。Contract 不依赖 Regions，未安装 Regions 时原有 WAGER 流程不变。

## 构建

```powershell
.\gradlew.bat :Contract:build
```

从 monorepo 根目录执行。部署产物：

```text
Contract/build/libs/contract-0.1.0.jar
```

同目录的 `Contract-0.1.0-plain.jar` 是未 shade 的原始 jar，不要部署到服务器。需要检查部署 jar 的 Kotlin relocation、字节码版本和 `plugin.yml` 时运行 `.\gradlew.bat :Contract:jarGate`。

## 玩家命令

```text
/contract help
/contract
/contract gui
/contract service <奖金|item> <天> <标题>|<描述>
/contract service <奖金|item> <天> --mediator <中间人> <标题>|<描述>
/contract service <奖金|item> <天> --objective <类型> <目标> <数量> <标题>|<描述>
/contract wager <对方> <押注> <天> <仲裁者> <标题>|<描述>
/contract partner <对方> <我押注> <对方押注> <天> <标题>|<描述>
/contract partner <对方> <我押注> <对方押注> <天> --mediator <中间人> <标题>|<描述>
/contract sale <买家> <价格> <天> <标题>|<描述>
/contract sale <买家> <价格> <天> --mediator <中间人> <标题>|<描述>
/contract alliance <天> <我的押金> --ally <名字>:<押金> --ally <名字>:<押金> [--ally ...] <标题>|<描述>
/contract list [页码]
/contract my
/contract info <id>
/contract accept <id>
/contract submit <id>
/contract claim <id>
/contract approve <id>
/contract resolve <id> <a|b>
/contract mediate <id> <accept|pay|refund|owner|contractor>
/contract cancel <id>
/contract dispute <id> <原因>
/contract review <id> <玩家名或UUID> <1-5> [评语]
/contract rep [玩家]
```

命令别名：

```text
/ct
```

## GUI 工作台

`/contract`（或 `/contract gui`）打开合同工作台，全程图形界面，普通玩家无需记命令：

- **合同工作台**：首页显示行动收件箱待办数量，入口包含创建合同、行动收件箱、合同大厅、我的合同、帮助和管理员工作台。
- **行动收件箱**：集中显示需要你接受邀请、提交完成、确认付款/交易、签署或审批联盟、领取结算物品、接受中间人职责或裁决争议的合同。
- **创建合同向导**：先选类型（委托/对赌/合作/交易/联盟），再填写标题、玩家名、金额、中间人/仲裁者和期限。SALE 会实时显示卖家当前主手整组物品；预览后若主手变化，签署会被拒绝。联盟向导可反复添加/移除盟友并分别填写押金，确认页列出全部成员（含创建者）的押金与本金合计。
- **签署确认**：创建、接受邀请、接单、联盟签署/审批、双方确认、中间人/仲裁裁决、取消合同、管理员强制付款/退款/命名违约等资金或物品动作，都会先展示明确后果。Paper 1.21.6+ 使用原生 Dialog，较旧版本使用库存确认页；取消不会移动资金或物品。
- **管理员工作台**：`contract.admin.view` 可见，按争议/中断结算、进行中、全部分栏检索合同，强制付款/退款/关闭同样需要签署确认。联盟不提供直接付款/关闭，只能按本金退款或选择一名成员作具名违约裁决。

### 批量任务、模板池与定时发布

- **批次堆叠**：只有带相同显式 `batch-id` 的 SERVICE 子合同才会合并显示；标题、奖励相同但批次不同的合同不会误合并。卡片标题显示 `×总数`，物品堆叠数量显示当前可领取数，并同时展示 `可领取/总数`、`已接取/总数`、`已提交/总数` 和 `已完成/总数`。
- **领取一份**：点击批次卡片后使用“领取一个任务”。服务层会在同步锁内重新选择一份仍为 `OPEN` 的子合同，因此并发点击不会把同一份任务发给两个人；领取后批次可用数量递减。每份子合同仍独立提交、结算、争议和留档。
- **合同模板池**：大厅左下角进入模板池。创建器中可把当前条款保存为私有模板，载入后仍可修改再签署；模板只保存条款，不保存合同 ID、参与进度、托管资金/物品或定时时间。管理员可将模板切换为全服可见。
- **一次性定时发布**：SERVICE 创建器可输入服务器时区的 `yyyy-MM-dd HH:mm`。签署时立即托管全部奖励和创建费，合同先进入 `SCHEDULED`，到点后使用原合同 ID 幂等切换为 `OPEN`；接单截止时间从实际发布时间开始计算。发布前由雇主取消会退回奖励与创建费，且不计入取消信誉。

命令保留为高级/脚本入口，资金逻辑与 GUI 完全共用同一 `ContractService` 路径。

### 完成后的互评

合同完成后，在详情点击“评价参与者”，选择对方、1–5 星及可选的 200 字以内单行评语，
预览后确认提交。命令 `review` 同样打开确认页；取消不会保存。评价永久保存，不能修改或撤回。
只有该合同的实际参与者可以评价其他参与者，中间人不参与互评；联盟必须全员签署。
取消、过期、争议及仍有未决资金日志的合同不允许评价。同一合同中 A 对 B 只能评价一次，
B 对 A 独立计算，重载和重启不解除限制。

`/contract rep [玩家]` 和参与者详情分别展示原有履约计数、评价次数/均分/积分及发布上限。
每次评价积分为 `星数 - 3`，所以 1/2/3/4/5 星分别为 -2/-1/0/+1/+2。
默认每累计 10 分增加一个发布名额、每累计 -10 分减少一个，最多增加 5、减少 2；
不足 10 分的部分向零取整。有数量限制时至少保留一个名额；基础上限为 0 时继续不限量。
此规则统一应用于所有现有类型的创建上限，接单上限保持原配置；`contract.bypass.limit` 仍可绕过。

## 权限

默认 `true`（普通玩家开箱即用）：

| 权限 | 作用 |
| :-- | :-- |
| `contract.use` | 打开并浏览合同大厅 |
| `contract.create` | 创建委托/对赌/合作/交易/联盟合同 |
| `contract.template.use` | 保存、载入、删除自己的私有模板 |
| `contract.accept` | 接单或接受邀请（盟友签署并托管自己的联盟押金） |
| `contract.submit` | 提交完成、交付系统目标物品或货币 |
| `contract.claim` | 领取合同暂存的交付物品、奖励或交易结算物品 |
| `contract.approve` | 确认委托付款、合作完成或交易交换（联盟成员审批联盟结果） |
| `contract.cancel` | 取消可取消的合同（联盟未全签时退已注资成员，全签后转争议） |
| `contract.dispute` | 发起或撤销争议 |
| `contract.mediate` | 接受中间人职责并裁决自己负责的合同 |
| `contract.review.submit` | 为已完成合同的其他参与者提交一次永久评价 |

默认 `op`（需要显式授予）：

| 权限 | 解锁什么 |
| :-- | :-- |
| `contract.create.batch` | 创建器里的「发布份数」「重复接取」「重复冷却」，以及命令的 `--count/--repeat/--cooldown` |
| `contract.schedule.create` | SERVICE 创建器的一次性定时发布 |
| `contract.template.manage` | 把模板发布为全服模板、管理他人模板 |
| `contract.template.admin` | 模板库完整管理（含上面两个模板权限） |
| `contract.bypass.limit` | 绕过雇主 `max-open-contracts`、接单方 `max-active-accepted-contracts` 和 `max-scheduled-contracts` 上限 |
| `contract.bypass.fee` | 创建合同不收取 `economy.creation-fee` |
| `contract.bypass.batch-repeat-limit` | 绕过批次的每人一次/冷却规则 |
| `contract.admin.reload` | `/contract admin reload` |
| `contract.admin.settle` | 强制付款/退款/关闭；联盟的本金退款与具名违约裁决 |
| `contract.admin.view` | 查看全部合同并进入管理工作台 |
| `contract.admin` | 上述管理与绕过权限的父节点 |

### 面向「任务发布者」的授权

要让一个非 OP 玩家全面管理批量任务，最小集合是
`contract.create.batch` + `contract.schedule.create` +（需要共享模板时）`contract.template.manage`。

注意批次的每一份子合同都单独计入雇主的 `limits.max-open-contracts`（默认 3），
所以发布 32 份会直接被上限挡下。两种解法：

- 把 `limits.max-open-contracts` 调高到能容纳单批份数（推荐，影响范围可控）；
- 或授予 `contract.bypass.limit` —— 但同一节点也会解除该玩家的**接单**数量上限。

`contract.bypass.batch-repeat-limit` 默认 `op`，也就是说 OP 自己测试时会绕过每日冷却，
验证重复接取规则请用普通玩家账号。

## 管理命令

```text
/contract all [页码]
/contract admin reload
/contract admin pay <id>
/contract admin refund <id>
/contract admin close <id>
/contract admin breach <id> <违约者>
```

`admin pay` 只在双方都已付款后可用；对方还没接受时会被拒绝，请改用 `admin refund`。

`admin close` 只关闭合同并写入事件日志，不移动任何资金。需要资金处理时先使用 `admin pay` 或 `admin refund`，或由管理员在线下核对后再 close。

`admin pay` / `admin close` 不适用于联盟：联盟只能用 `admin refund` 退还全部已注资本金，或在“全员签署且已进入争议”的联盟上用 `admin breach` 指定一名已注资成员为违约者（其本金按整数分均分给其余成员，尾差按 UUID 排序）。具名违约需要 `contract.admin.settle`，并且必须由在线玩家执行（结算记录会写管理员 UUID）。

## 合同类型与状态

- `SERVICE`：传统委托。创建者托管奖金，其他玩家接单，接单者提交完成，创建者 approve 后付款。
- `WAGER`：对赌。甲方创建时托管押注，乙方 accept 时托管同额押注，指定仲裁者用 `/contract resolve <id> <a|b>` 裁决胜方。进行中任何一方取消都会转入争议、押注继续托管，仲裁者仍可裁决。
- `PARTNERSHIP`：合作。甲方创建时托管自己的押注，乙方 accept 时托管自己的押注，双方都 `/contract approve <id>` 后按规则结算。
- `SALE`：交易。卖家签署时托管确认页显示的完整主手物品组；指定买家 accept 时托管价款，双方都 `/contract approve <id>` 后卖家收款，买家用 `/contract claim <id>` 领取物品。
- `ALLIANCE`：联盟。`/contract alliance` 或创建向导邀请 2 名以上盟友并分别填写押金；创建者签署时立刻托管自己的本金，受邀盟友 `/contract accept <id>` 签署并托管自己的押金。全员签署后合同进入 IN_PROGRESS，每名成员 `/contract approve <id>`，最后一人审批时按本金退还每个人（成功）；未全签时取消/超时只退已注资成员；全员签署后取消会进入争议，由管理员退款或作具名违约裁决。联盟不收创建费或结算佣金。

SERVICE、PARTNERSHIP 和 SALE 可选 `--mediator <中间人>`。中间人不是收款方，也不会经手资金或物品；他必须先 `/contract mediate <id> accept` 接受职责，之后可在合同已生效且未结束时裁决：

SERVICE 支持两种奖励托管：数字金额表示托管 Vault 货币，`item` 表示托管创建者主手整组物品。系统验收目标除事件进度和 `deliver_item` 外，也支持 `deliver_money`，接单者 `/contract submit <id>` 后会提交对应货币并按成功规则结算给雇主。完成后的奖励物品、交付物品，或取消/过期后需要领回的奖励物品，都通过 `/contract claim <id>` 领取。

- `pay` / `contractor`：认定完成或接单方胜，按成功规则付款。
- `refund` / `owner`：认定失效或创建方胜，按失败/退款规则处理。
- PARTNERSHIP 与 SALE 还可用 `a` / `b` 裁定甲方或乙方胜。

WAGER 使用创建时必填的仲裁者和 `/contract resolve <id> <a|b>`，保持原流程。

主要状态：

- `SCHEDULED`：奖励已托管，等待一次性定时公开；不会出现在公开可接取列表。
- `OPEN`：公开 SERVICE，等待接单。
- `PENDING_ACCEPT`：WAGER/PARTNERSHIP/SALE 邀请已发出，等待指定对方接受。
- `PENDING_ACCEPT_MULTI`：ALLIANCE 邀请已发出，等待每名盟友分别签署并托管自己的押金。
- `IN_PROGRESS`：已接单、邀请已接受，或联盟已全员签署。
- `SUBMITTED`：SERVICE 已提交完成，等待创建者确认。
- `COMPLETED`、`CANCELLED`、`EXPIRED`、`DISPUTED`：终态或管理员待处理状态。

GUI 合同大厅和“我的合同”会显示 SALE 与 ALLIANCE 的待接受/待签署邀请、进行中、争议、结算与待领取状态；行动收件箱会进一步筛出需要当前玩家处理的合同。所有资金与物品动作都需要经过一次确认（Paper 1.21.6+ 为原生 Dialog，更旧版本为确认页）。`/contract admin reload` 会补齐缺失的默认配置和内置语言文件，并关闭旧 GUI 会话、清理创建草稿，避免玩家在重载后继续操作旧数据。

## 资金规则

创建合同时立刻扣除：

- 合同奖金
- 创建费

SERVICE 奖金进入插件托管记录。创建费直接作为经济回收。

WAGER 创建时扣除甲方押注；乙方接受时扣除乙方押注。裁决后胜方获得双方押注扣除完成佣金后的金额，佣金作为经济回收。待接受超时或甲方取消时只退还甲方已托管押注，不会给未接受的乙方付款。

乙方接受后，任何一方都不能单方面作废对赌：取消或争议只会让合同进入争议，押注继续托管，由仲裁者裁决或管理员退回双方押注。

WAGER 被 Regions 资金 lease 锁定后，普通仲裁、自动结算和无资金 `admin close` 会被阻止，避免与比赛结果竞争。Regions 正常提交胜者时按甲/乙方胜规则结算；强制结束、reload 或重启恢复走双方退款。已落盘的锁以同一 operation id 和场地重放时，即使合同后来进入已结算或争议状态也返回 `REPLAYED`；这只确认旧锁存在，新的 `check` 仍会拒绝终态合同。`admin refund` 是紧急完整退款通道，但会让 Regions 的残留 lease 进入人工复核。

如果 Vault 的结算入账返回失败，Contract 无法据此确认资金未移动：会保留该笔 `pending-transactions.yml` 付款记录，将合同标记为争议并向 Regions 返回 `REVIEW_REQUIRED`。同一结算不会自动再付款；管理员须核对经济插件余额、Contract 事件与待办记录后处理，期间玩家和仲裁者都不能再裁决、取消或撤回争议。

PARTNERSHIP 创建时扣除甲方押注；乙方接受时扣除乙方押注。双方确认成功时各自取回自己的押注扣除完成佣金后的金额；取消、超时或管理员退款按当前状态退回已托管押注。

SALE 创建时移除卖家确认页显示的完整主手物品组；买家接受时扣除并托管价款。双方确认后价款全额给卖家，物品成为买家的待领取结算物品；取消、超时或失败裁决把已托管资产退回来源方，胜方裁决则按合同规则分配物品与价款。

ALLIANCE 创建者签署时扣除并托管自己的本金，每名受邀盟友签署时各自扣除并托管自己的押金；未签署的邀请不扣款。全员签署后合同进入执行状态，每名成员都审批后按本金原路退还每个人（成功时无手续费/佣金）。截止前未全员签署而取消/超时：只退已注资成员的本金，未签署者不扣款；全员签署后取消进入争议，由管理员退款或作具名违约裁决（违约者本金分给其余成员）。重复签署不会再次扣款；未决注资/结算记录会阻止新签署、二次结算与直接关闭。

雇主确认后：

- 接单者获得 `奖金 - 完成佣金`
- 完成佣金作为经济回收

公开合同取消，或接单截止前无人接取而过期：

- 奖金退回雇主
- 创建费不退

接单后合同进入执行状态，不再按创建时的接单截止时间自动过期；执行中的取消、提交、确认和争议按状态规则处理。

进行中合同由接单者取消（对赌除外，见上）：

- 奖金退回雇主

进行中或待确认合同由雇主取消：

- 进入争议状态，等待管理员处理

结算付款会先写入 pending settlement/payout 记录，再执行 Vault deposit。重启恢复不会自动重放 deposit；如果发现未完成的 payout 或 settlement，合同会进入争议状态并写入事件日志，等待管理员核对，避免重复付款。

争议只能在合同进行中或待确认时发起；还没生效的合同，创建者直接取消、受邀方不接受即可。

### 数据文件读不懂时

- `contract.yml` 里某一份合同读不懂（手工改错、来自更新的版本等）：这份合同原样留在文件里、游戏内不可用，
  其余合同照常；日志以 ERROR 写明合同 ID 和原因，相关的待付款记录也不会自动退款。
  修复前请先停服，运行中的服务器会用内存里的内容覆盖你的修改。ALLIANCE 与 LOAN 记录损坏时仍然拒绝启动。
- `reputation.yml`、`batch-acceptance.yml`、`templates.yml` 整个文件损坏：改名为 `<文件名>.unreadable-<时间>` 保留，
  插件用新文件继续运行。

## 配置

主要配置在 `config.yml`：

```yaml
language: zh_CN

economy:
  min-reward: 100.0
  max-reward: 100000.0
  creation-fee: 20.0
  completion-commission-percent: 5.0

limits:
  max-open-contracts: 3
  max-batch-contracts: 64
  max-repeat-cooldown-hours: 8760
  max-templates-per-player: 32
  max-scheduled-contracts: 64
  max-active-accepted-contracts: 3
  max-title-length: 80
  max-description-length: 500
  min-deadline-days: 1
  max-deadline-days: 7

expiry:
  cleanup-interval-minutes: 10
  submitted-auto-approve-hours: 72

retention:
  # 已完成合同保留天数;设为 0 可关闭自动删除
  completed-contract-days: 90
  # 已取消/接单超时关闭合同保留天数;申诉中合同不会自动删除
  closed-contract-days: 30

storage:
  flush-interval-seconds: 30

scheduling:
  max-days-ahead: 30
  scan-interval-seconds: 30

reviews:
  points-per-slot: 10
  max-bonus-slots: 5
  max-penalty-slots: 2

display:
  page-size: 8
  currency-prefix: "$"
```

## 本地化

语言文件位于 `lang/zh_CN.yml` 和 `lang/en_US.yml`，通过 `config.yml` 的 `language` 选择；
缺失的键回退到 `zh_CN`。**所有面向玩家的文本都在语言文件里**，包括 GUI 标题、按钮名与 lore、
签署确认页的资金后果、创建向导的字段名与聊天提示、收件箱/进度标签，以及服务层的全部失败原因。
代码里不保留任何硬编码的界面文案，因此新增一门语言只需要复制一份 yml 并翻译。

所有段都由共享的 `cubex-i18n` 服务解析，因此：某个键在当前语言缺失时会沿
`当前语言 → zh_CN` 回退，而不是显示原始键名；颜色统一用 MiniMessage `<#RRGGBB>`，
占位符统一用 `<name>`。

语言文件结构：

| 段 | 内容 |
| :-- | :-- |
| `status` / `types` / `roles` / `conditions` | 枚举显示名 |
| `objectives` / `objective-targets` / `objective-prompts` | 系统验收目标的名称、字段名、输入提示 |
| `ui` | GUI、向导、确认页、命令输出与服务层失败原因 |
| `terms` | 结算预览里的短语 |
| `messages` | 命令与聊天消息（走 MiniMessage，支持 `<prefix>`） |

`lang-version: 3` 会把旧的 `&#RRGGBB` 转成 MiniMessage；v5 补齐多方待签署状态显示，
v6 补齐注资与故障核对提示，v7 补齐联盟终态操作与付款核对提示，v8 补齐联盟玩家入口的
创建向导、签署/审批、具名裁决与退款反馈，v9 补齐互评确认、资格与统计反馈，当前 v10 补齐争议、裁决与未付款时的拒绝提示。此前 `lang-version: 4` 增加 SALE
命令、向导、确认与领取文案。`/contract admin reload` 与启动迁移会把 jar 内新增的键补进服务器
已有语言文件，管理员自己改过的措辞与已存在条目都不会被覆盖。

`LanguageParityTest` 在构建时校验三件事：两个语言文件的键集合完全一致、
同一个键在各语言里的占位符集合一致、代码里引用的每个 `ui.*` 键都真实存在。
新增文案时请同时改两个 yml，否则构建会失败。

## 存储

合同数据保存到：

```text
plugins/Contract/contract.yml
plugins/Contract/templates.yml
plugins/Contract/batch-acceptance.yml
plugins/Contract/pending-transactions.yml
plugins/Contract/reputation.yml
plugins/Contract/reviews.yml
plugins/Contract/events.log
```

关闭或完成的合同不会立刻删除。插件会按 `retention` 配置在后台清理已有 `completed-at` 的终态合同；旧数据如果没有结束时间会被保留，避免升级后误删历史记录。

当前版本使用 Bukkit YAML 存储，避免引入 SQLite/MySQL 驱动。后续如果合同数量明显变多，再考虑数据库层。

`reviews.yml` 使用独立 v1 格式，不把星级混入原有履约计数。每次确认后同步原子保存；
读取失败会保留内存数据并报告错误，不回退到可能缺少已提交评价的旧备份。
备份、升级与回退时须和其他 Contract 文件一起保全，不能通过删除评价文件重置重复评价限制。
当前候选的数据版本与回退说明见 [数据基线](docs/data-baseline-2026-10-20.md)。

SERVICE 的奖励/交付池与参与者押注共用一份实物数据；领取后保留原条款的展示说明，
移除已领取的实物载荷，重载不会从旧押注复制物品。存档继续使用兼容的 `reward-items` /
`delivery-items` 保存 SERVICE 实物，参与者只写展示说明；SALE 实物与终态领取权仍使用既有格式。
升级会读取旧档中实际剩余的物品池，不把已清空的池重新补满。升级前请备份完整数据目录。

若开发/测试存档中已有 ALLIANCE 记录，不要降级到不识别多方签署数据的版本。签署数据损坏时，
加载会报错并保留当前内存数据，不会静默丢掉该合同或选用可能漏掉已签署成员的旧备份；请先保留原文件再核对恢复。

资金日志采用原子替换写入；日志损坏时不会把它当作空文件覆盖。若开发测试的联盟注资记录中出现
`funding-phase: PREPARED` 或 `REFUNDING`，代表外部扣款/退款结果尚不确定，自动恢复不会猜测或重复支付。
请保留原日志、合同文件和经济插件交易记录，按操作 ID 核对；不要直接清空日志解锁，也不要带着未决记录降级。

ALLIANCE 已开放玩家入口：`/contract alliance` 或创建向导邀请成员，受邀盟友用 `/contract accept <id>`
签署并托管自己的押金，全员签署后用 `/contract approve <id>` 审批；未全签取消/超时只退已注资成员，
全签后取消进入争议，管理员可用 `admin refund` 退还全部本金或 `admin breach` 作具名 UUID 违约裁决。
成功与退款返还本金；违约者本金按整数分均分给其余成员，尾差按 UUID 排序分配。当前不收联盟创建费或结算佣金。

联盟结算先在 `pending-transactions.yml` 保存 `alliance-settlement` v1 UUID 付款计划与发起人，
合同同时保存 `metadata.alliance-settlement-op`。逐收款人 `READY` 代表尚未执行，可在恢复时继续；
`PAID` 代表已确认付款，不再重付；`PAYING` 代表外部付款结果不确定，停止自动执行并等待人工核账。
即使 Vault 返回失败，也不会自动重试该笔付款。未决注资/结算阻止新签署、二次结算、直接关闭与存档清理。
请同时备份合同、pending、事件日志与经济插件记录；含新结算计划时不得降级到旧恢复实现，也不得删日志解锁。
当前没有自动核账或人工解锁命令；真实 Paper/Folia/Vault 余额验收仍待完成。

## 已知边界

- 尚未发布首个正式版本；源码镜像状态不等于 release 状态。
- **不再支持纯 Spigot 服**：为使用 Paper 原生 Dialog 与服务端提供的 Adventure，
  编译目标改为 paper-api（仍输出 Java 17 字节码，可在 Paper 1.18+ 加载）。
- Dialog 界面仅在 Paper 1.21.6+ 启用；更旧的 Paper 自动回退到库存 GUI + 聊天输入。
- ALLIANCE 的玩家入口已接自动化验证，但真实 Paper/Folia/Vault 的多人签署、余额与重启链路仍需实服验收；
  模拟 YAML/Vault 测试不代表真实经济 provider 语义。
- 安装 Reputations 时只镜像**新发生的**信誉增量；历史本地值不会自动导入，以免重复计数。

## 相关文档

- 待办与路线：仓库根 [`PLAN.md`](../PLAN.md)
- 设计依据：[`DESIGN.md`](DESIGN.md)
- 版本记录：[`CHANGELOG.md`](CHANGELOG.md)
- 发布检查：[`docs/release-checklist.md`](docs/release-checklist.md)
- 可选连接契约：仓库根 [`CUBEX_INTEGRATIONS_DESIGN.md`](../CUBEX_INTEGRATIONS_DESIGN.md)
