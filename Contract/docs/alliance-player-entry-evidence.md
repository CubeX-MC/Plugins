# ALLIANCE 玩家入口 · CT-A02 · 2026-10-18

## 开工与设计

- 阶段：根 `PLAN.md` §5.1 `CT-A02` 玩家命令/GUI；R2/R3（命令、GUI、本地化与语言迁移；
  GUI 动作经 `ContractService` 触发资金/状态变化，按 project profile 的 R3 热点处理）。
- 起点：分支 `main`，HEAD `5b7893c`；开工前 `git status --short -- Contract` 输出为空
  （Contract 工作树干净），仓库其余 134 个他人 WIP 文件原样保留。本轮不提交、不推送、
  不 reset/stash/clean，不启动实服。
- A01 已提供逐成员注资、分阶段恢复、全员 UUID 审批、取消/超时退款、
  `AllianceSettlementService` 分阶段付款与人工核账锁。本轮只接玩家面，
  **不新增任何 service 资金规则、不改合同存储 schema、不新增权限节点**。
- 设计要点：
  - `/contract alliance <days> <my stake> --ally <name>:<stake> ... <title>|<description>`
    只做解析与名字解析，随后交给与向导相同的签署确认页；确认页列出全部成员（含创建者）
    的押金、本金合计、创建者本次扣款与“未全签取消只退已注资成员”的后果。
  - GUI 大厅创建器新增 ALLIANCE 名单编辑：标题/说明/我的押金/期限/添加盟友/移除盟友，
    预览始终回显完整名单；确认后由 `AllianceDraft.fingerprint()` 证明玩家确认的正是预览的名单，
    草稿在调用 service 前被消费，失败才恢复，因此旧确认页二次点击不能重复创建或重复注资。
  - 签署动作复用 `/contract accept <id>` 与详情页“签署并托管我的押金”，最终执行仍是
    `ContractService.accept -> AllianceFundingService.accept`：权限、旧对象、重复签署、
    未受邀、到期、限额、余额、journal 与保存失败回滚全部沿用 A01 门禁。
  - 全员签署后每名成员用 `/contract approve <id>` 或详情页审批；最后一次审批由
    `AllianceSettlementService` 按 UUID 本金计划逐人返还，GUI/命令显示返还总额。
  - 具名违约入口只对管理员开放：`/contract admin breach <id> <defaulter>`（`contract.admin.settle`，
    必须在线玩家，因为结算记录写管理员 UUID）或管理员工作台成员选择页；service 仍要求
    `DISPUTED` 且全员已签署。`admin pay`/`admin close` 对联盟返回明确失败原因，工作台显示为不可用。
  - 大厅 OPEN 页现在也显示与查看者相关的 `PENDING_ACCEPT_MULTI` 邀请；收件箱/卡片进度显示
    “已签署 x/y”“待审批 x/y”；详情 lore 与 `/contract info` 显示每名成员的押金和签署状态、
    审批计数、本金合计与截止时间（截止时间沿用已有 `detail-deadline`/`info`）。
  - 取消/超时/审批/违约的成功反馈包含金额；全签后取消会明确提示“转入争议，需管理员结算”。

## 实现与文件范围

新增：

- `gui/AllianceDraft.kt`：纯草稿模型（名单、押金、校验、快照、fingerprint、`name:stake` 解析），
  不依赖 Bukkit/Vault/语言。
- `config/LangV7ToV8Step.kt`：只补 jar 内置语言文件里服务器缺少的键，保留服主自改文本。
- 测试：`AllianceDraftTest`、`ContractCommandAllianceTest`、`ContractRendererAllianceTest`、
  `AlliancePlayerEntryGatesTest`。

修改：

- `command/ContractCommand.kt`：`/contract alliance`、`admin breach`、联盟签署/审批/取消/争议的
  金额反馈、`info` 的联盟签署进度、补全。
- `gui/ContractGui.kt`：联盟创建向导与确认页、签署/审批/取消按钮、管理员退款/具名违约选择页、
  收件箱/进度标签、OPEN 页显示待签署联盟、执行分支与失败/成功反馈。
- `gui/ContractRenderer.kt`：联盟详情 lore（逐成员金额/签署状态、审批计数、本金合计）与
  完整名单确认预览。
- `gui/PendingAction.kt`：新增 `CREATE_ALLIANCE`（带 fingerprint）与 `ALLIANCE_BREACH`。
- `service/ContractService.kt`：仅把 `adminPay` 的联盟路径改为返回
  `err-alliance-pay-blocked`（原本会落到通用结算再失败并给出含糊原因），并更新过期的
  “service-only” 注释；未改任何资金/恢复逻辑。
- `ContractPlugin.kt`：注册 lang v7→v8；`resources/lang/{zh_CN,en_US}.yml`：lang-version 8、
  新双语键、help 与 usage；`plugin.yml`：`contract.create`/`contract.admin.settle` 描述。
- `README.md`、`CHANGELOG.md`、`docs/agent-project-profile.md`、
  `docs/agent-verification-matrix.md`、`docs/release-checklist.md`：同步命令、权限、GUI、资金规则、
  lang v8、实服待验收项与回退警告。

未改：合同/ journal / config schema、Vault 边界、`AllianceFundingService`、
`AllianceSettlementService`、`AllianceAgreement`/`AlliancePayoutPlan`/`AllianceSettlement`、
`PendingTransactionStore`、根 `PLAN.md`/`AGENTS.md`/共享模块/其他插件。

## 门禁与不变量

- 普通玩家完整流程：GUI 或命令创建（一次确认）→ 受邀盟友各自签署并只扣一次 →
  全员审批（最后一人结算）→ 金额反馈与大厅/收件箱/详情状态可见。
- 权限不绕过：创建 `contract.create`、签署 `contract.accept`、审批 `contract.approve`、
  取消 `contract.cancel`、争议 `contract.dispute`、管理员退款/具名裁决 `contract.admin.settle`；
  命令、GUI 与 service 检查同一节点，GUI 只是提前隐藏不可用按钮。
- 重复确认/重复签署：确认页草稿在 service 调用前消费；`AllianceDraft.fingerprint()` 不符即失败；
  service 对同一 UUID 的重复签署返回 `err-alliance-already-signed` 且不再次扣款。
- 换手/输入变化：联盟无物品输入；名单/押金/期限在确认后被改动会使 fingerprint 不一致而失败关闭。
- 未全员签署：审批返回 `err-approve-status`；取消/超时只退已注资成员；未签约盟友不扣款。
- 具名裁决：仅 `contract.admin.settle` + 在线管理员 + `DISPUTED` 且全员已签署；UUID 必须是已注资成员。
- 无 schema 变化：`alliance.version: 1`、签署/审批块与 settlement journal 形状不变；
  lang v7→v8 只补缺失键。
- 资金展示跟随 service 返回值：签署显示本次托管额与剩余签署人数；审批显示待审批人数或成功返还总额；
  取消/退款/违约显示实际退款或支付总额（来自 `ServiceResult.amount()`）。

## 自动化证据

仓库根、PowerShell、Windows：

```powershell
# 定向（新测试 + 迁移 + 语言键）
.\gradlew.bat :Contract:test --tests "org.cubexmc.contract.gui.AllianceDraftTest" --tests "org.cubexmc.contract.gui.ContractRendererAllianceTest" --tests "org.cubexmc.contract.command.ContractCommandAllianceTest" --tests "org.cubexmc.contract.service.AlliancePlayerEntryGatesTest" --tests "org.cubexmc.contract.config.ContractsMigrationTest" --tests "org.cubexmc.contract.config.LanguageParityTest" --console=plain

# 必需完整门禁
.\gradlew.bat :Contract:test :Contract:build :Contract:jarGate --console=plain

# 空白检查
git diff --check -- Contract
```

- 定向：43 项测试通过，失败/错误/跳过均为 0（首轮 7 失败均为测试自身问题：
  Mockito 嵌套 stub、语言占位符命名、断言次数；修正后全绿，没有跳过或删除测试）。
- 完整门禁：`BUILD SUCCESSFUL`；40 个测试类、245 项，失败/错误/跳过均为 0
  （A01 基线 36 类/213 项，本轮 +4 类/+32 项）。最终一次门禁在本文件、三份历史 alliance
  evidence 的链接/help 文案与最后一处代码整理（`cancelDraft` 清理联盟草稿）定稿后重跑，
  结果与上文一致。
- `jarGate`：`mode=EMBEDDED`、`unrelocatedKotlin=0`、`relocatedKotlin=1029`、`reflectImpl=0`、
  `relocatedModuleEntries=125`、`ownClasses=290`、`pluginBytecodeMajors=[61]`、`sharedBytecodeMajor=61`。
- 产物：`Contract/build/libs/contract-0.1.0.jar`（2,732,275 bytes），SHA256
  `061BBE29EB3DCEDDF7FCC7AEFD14A99838299289F2F977698AE3DE64D75AC869`。
- `git diff --check -- Contract` 无空白错误（Git 仅提示 LF/CRLF）。
- 新增/修改测试覆盖：
  - `AllianceDraftTest`：完整名单校验、至少两名盟友、押金/期限/说明范围、重复与空名拒绝、
    `name:stake`/`name stake` 解析、快照与 fingerprint 的换手/输入变化语义。
  - `ContractCommandAllianceTest`：创建权限、玩家专属、usage、非法/未知/自己/重复盟友、
    确认页拿到规范化名单与原始标题/描述、`admin breach` 的 settle 权限/控制台/非成员/正确 UUID、
    `info` 输出签署进度与成员金额。
  - `ContractRendererAllianceTest`：联盟详情投影逐成员金额与签署状态、确认预览含创建者在内的
    完整名单与本金合计、非联盟合同/草稿不触发任何联盟文案（旧 GUI 预览不回归）。
  - `AlliancePlayerEntryGatesTest`：重复签署只扣一次、未全签不能审批、审批需要
    `contract.approve`、具名裁决需要管理员且仅限全签争议、未全签管理员退款只退已注资成员、
    `admin pay` 对联盟明确失败且不移动资金、每次创建确认各自独立且只注资一次。
  - `ContractsMigrationTest`：v7→v8 中英文迁移补齐新键、保留服主改文、重复执行跳过。
  - `LanguageParityTest`：双语键集合、占位符集合、代码引用的每个 `ui.*` 键存在。

## 未覆盖 / 真人验收

- 未启动真实 Paper/Folia/Vault 服；多名真人同时在线的签署、审批、争议与管理员裁决，
  真实经济 provider 的扣款/入账语义、线程/区域调度、重启与断线重连仍待 CT-V02/A02 实服验收。
- Vault 无事务幂等保证；A01 的 PREPARED/PAYING 人工核账窗口仍是唯一解释路径，
  本轮未新增自动核账或人工解锁命令。
- 联盟成功结算不会向离线成员推送聊天通知：返还由 Vault 入账，插件侧只能在大厅/收件箱/详情/
  `/contract info` 与操作反馈中体现。若服主需要离线通知，必须另接邮件/站内信类能力。
- `admin breach` 必须由在线管理员执行（结算 actor 记录其 UUID）；控制台只得到本地化的
  `player-only`，这是有意的权限/审计选择，不是遗漏。
- 未验证 Paper 1.21.6+ Dialog 与旧版库存 GUI 两种确认路径下的联盟流程差异；联盟确认复用
  现有 `openConfirm`，Dialog 可用时走原生确认。

## 迁移与回滚

- 合同、pending、event log、reputation 均无 schema 变化；不需要数据迁移。
- 语言：`lang-version: 7 -> 8`。`LangV7ToV8Step` 仅把 jar 内置语言文件中服务器缺少的键合并进去，
  已存在键（含服主自定义措辞）不覆盖；迁移框架按现有机制备份文件。
  回退到 v7 版本时新增键会变成“未知键”但旧逻辑不读取它们；建议保留备份。
- 代码回退：删除本轮 `Contract/**` 改动即可回到 A01 的 service-only 状态；
  玩家入口关闭，但已存的 ALLIANCE 记录与 pending journal 仍由 A01 逻辑完整处理。
- 数据回退：仍禁止把含 `PENDING_ACCEPT_MULTI` / `ALL_APPROVE` / 新 settlement payload 的存档
  降级到更旧版本；本轮没有改变这条约束。

## 风险与下一步

- 剩余风险主要在真实经济 provider 的响应/线程语义、以及多人同时点击确认时的 UX（服务层已有
  synchronized 与幂等门禁，但实服网络延迟/断线表现未验）。
- 下一可执行切片建议（不写根 PLAN）：`CT-V02/A02` 多人实服验收记录；随后 `CT-C01` LOAN
  模型（initial-transfer、还款、逾期）或 `CT-C02` PARTNERSHIP 共享池。
- 本文件是 CT-A02 的证据；进度与顺序仍以根 `PLAN.md` 为唯一清单。

## 文件清单（本轮）

新增：
`Contract/src/main/kotlin/org/cubexmc/contract/config/LangV7ToV8Step.kt`、
`Contract/src/main/kotlin/org/cubexmc/contract/gui/AllianceDraft.kt`、
`Contract/src/test/java/org/cubexmc/contract/command/ContractCommandAllianceTest.java`、
`Contract/src/test/java/org/cubexmc/contract/gui/AllianceDraftTest.java`、
`Contract/src/test/java/org/cubexmc/contract/gui/ContractRendererAllianceTest.java`、
`Contract/src/test/java/org/cubexmc/contract/service/AlliancePlayerEntryGatesTest.java`、
`Contract/docs/alliance-player-entry-evidence.md`。

修改：
`Contract/CHANGELOG.md`、`Contract/README.md`、`Contract/docs/agent-project-profile.md`、
`Contract/docs/agent-verification-matrix.md`、`Contract/docs/release-checklist.md`、
`Contract/docs/alliance-model-evidence.md`、`Contract/docs/alliance-funding-evidence.md`、
`Contract/docs/alliance-settlement-evidence.md`、
`Contract/src/main/kotlin/org/cubexmc/contract/ContractPlugin.kt`、
`Contract/src/main/kotlin/org/cubexmc/contract/command/ContractCommand.kt`、
`Contract/src/main/kotlin/org/cubexmc/contract/gui/ContractGui.kt`、
`Contract/src/main/kotlin/org/cubexmc/contract/gui/ContractRenderer.kt`、
`Contract/src/main/kotlin/org/cubexmc/contract/gui/PendingAction.kt`、
`Contract/src/main/kotlin/org/cubexmc/contract/service/ContractService.kt`、
`Contract/src/main/resources/lang/en_US.yml`、`Contract/src/main/resources/lang/zh_CN.yml`、
`Contract/src/main/resources/plugin.yml`、
`Contract/src/test/java/org/cubexmc/contract/config/ContractsMigrationTest.java`。
