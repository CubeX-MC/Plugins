# Contract 发布检查单

## 自动门禁

- [ ] `:Contract:test` 全部通过且无意外 skipped。
- [ ] `:Contract:clean :Contract:build :Contract:jarGate` 通过。
- [ ] `:Contract:shadowJar --rerun-tasks` 通过。
- [ ] 部署的是 `Contract/build/libs/contract-<version>.jar`，不是
      `Contract-<version>-plain.jar`。
- [ ] `jarGate` 报告自有类为 Java 17（major 61）、无未 relocate 的 Kotlin、无
      kotlin-reflect 实现，并包含所需 CubeX 模块。

## JAR 人工确认

- [ ] 最终 `plugin.yml` 的版本、主类、命令、权限、`depend: [Vault]` 与 softdepend 列表正确。
- [ ] bStats service id 仍为 `31491`，后台项目名与发布名称一致。
- [ ] Contract 不使用 SQLite；JAR 内没有 `org/sqlite/native/**`。
- [ ] Paper 提供 Adventure；JAR 内没有 `net/kyori/**`，FoliaLib 位于 Contract 私有 relocation。
- [ ] `config.yml`、`templates.yml`、`lang/zh_CN.yml`、`lang/en_US.yml` 与 `plugin.yml`
      均能从最终 shadow JAR 读取。

## 部署前

- [x] CT-B01 候选数据版本、迁移链、备份/回退边界已登记在
      [数据基线](data-baseline-2026-10-20.md)，候选 hash 和自动回归随其链接留存。
- [ ] 备份并保全 `reviews.yml` v1；不得回退旧快照重置永久评价。config 6→7、lang 8→9
      只补缺键；真人互评确认/双语/发布上限仍须按 [互评证据](reviews-evidence-2026-10-20.md) 验收。

- [ ] 备份测试服、经济数据与 `plugins/Contract`，尤其保留 `contract.yml`、
      `pending-transactions.yml`、`events.log` 及其备份。
- [ ] 升级后抽查 `contract.yml` 的可选 `item-claims.<recipient>.<source>`；降级前先清完所有
      非旧式 SERVICE 池可表达的物品领取权，否则旧版本会忽略这些终态领取记录。
- [ ] CT-R01 升级抽查旧 SERVICE 未领取/已领取档与 SALE 成功/退款领取权，确认物品元数据完整、
      已清空池不从旧 stake 复活；自动化及隔离物品读写证据见
      [`item-escrow-dedup-2026-10-20.md`](item-escrow-dedup-2026-10-20.md)，真人领取仍按下方执行。
- [ ] 记录 Paper、Java、Vault、经济 provider、PlaceholderAPI 和 Reputations 的实际版本。
- [ ] 不把 ALLIANCE 自动化玩家入口误报为已完成多人实服验收；开发数据含 `alliance` 签署记录时，
      不降级到不认识 `PENDING_ACCEPT_MULTI` / `ALL_APPROVE` 的版本，也不绕过异常签署加载保护。
- [ ] 开发测试中的 ALLIANCE 注资日志若有 `funding-phase`，核对成员 UUID、金额和签署操作 ID；
      PREPARED/REFUNDING 不确定窗口需结合经济插件记录人工核对，不直接删日志或降级。
- [ ] 开发测试中的 ALLIANCE 终态记录核对 UUID 分配、发起人、`alliance-settlement-op` 与
      READY/PAYING/PAID；PAYING 不重付，未决注资/付款不能经退款、直接关闭或清理绕过。
      含新计划时不降级旧恢复实现。自动化证据见 `alliance-settlement-evidence.md`。
- [ ] 清除旧 Contract JAR，只部署最终 shadow JAR，避免重复加载。
- [ ] 启动日志确认 Vault economy 已连接，且没有 migration、pending transaction、escrow、
      scheduler 或语言资源错误。
- [ ] 分别在无 Reputations/PlaceholderAPI 和安装两者的环境启动，确认可选连接只降级、不阻止 Contract。
- [ ] 执行 `/contract admin reload`，确认配置与双语言 reload 成功且旧 GUI 会话已关闭。

## 真人验收

- [ ] 完成仓库根 [`REAL_SERVER_TEST.md`](../../REAL_SERVER_TEST.md) 中 Contract 的命令、聊天输入、
      GUI 与首发流程。
- [ ] 在 Paper 1.21.6+ 验证 Dialog 创建/确认；在较旧目标 Paper 验证库存 GUI + 聊天回退。
- [ ] 用真实 Vault 完成 SERVICE、WAGER、PARTNERSHIP 的创建、托管、付款、退款、争议和管理员处理。
- [ ] ITEM 结算覆盖成功交付、取消/超时返还、争议裁决、背包满和 claim 存档失败；重启后领取人、
      来源角色和物品数量不变。SALE 另验证命令/GUI 创建确认、确认后换手失败关闭、买家接受、
      双方审批、卖家收款与买家领取。
- [ ] 从 `lang-version: 3` 的服主自定义语言文件升级，确认 SALE 新键补齐且旧措辞不被覆盖；
      中英文各完成一次创建、接受、审批和领取反馈。
- [ ] 从 `lang-version: 4` 升至 5，确认多方待签署标签补齐，原有中英文定制状态文案保留。
- [ ] 从 `lang-version: 5` 升至 6，确认注资/恢复提示补齐并保留自定义文本。
- [ ] 从 `lang-version: 6` 升至 7，确认联盟终态与付款核对提示补齐并保留自定义文本。
- [ ] 从 `lang-version: 7` 升至 8，确认联盟玩家入口（创建向导、签署/审批、具名裁决、退款与进度）
      键补齐并保留自定义文本；中英文各完成一次创建、签署、审批与退款/违约反馈。
- [ ] 从 `lang-version: 9` 升至 10，确认争议/裁决/未付款的拒绝提示补齐并保留自定义文本。
- [ ] 对赌：进行中一方取消只进入争议、仲裁者仍可裁决、管理员退款退回双方押注，全程余额加托管守恒。
- [ ] 在备份副本上改坏一份合同，确认其余合同可用、该合同原样留在文件里、日志写明 ID。
- [ ] 在隔离环境通过 service 测试入口验证 ALLIANCE 部分/全员注资、全员审批、取消/超时、具名违约、
      逐付款中断与重启恢复；记录真实余额、剩余托管和 journal，不能把模拟 YAML 测试当作已验收。
- [ ] 多人实服链路：A 创建含 B/C 的联盟（确认页成员与押金完整），B/C 分别签署并确认各自只扣一次；
      A 刷新/重开确认页后旧页面不能重复扣款；全员签署后 A/B/C 各审批一次，最后一次审批三人本金各自返还；
      截止前取消/超时只退已注资成员；全员签署后取消进入争议，管理员退款与具名违约各验一次；
      检查大厅/收件箱/详情/`/contract info` 的签署与审批进度、金额和截止时间正确。
- [ ] 正常停服与一次可控异常终止后，核对 `余额 + 托管` 守恒、pending journal 可解释且没有双付。
- [ ] 在真实 Folia 完成创建、聊天输入、结算、reload 与停服流程，无线程违规。
- [ ] 记录数据格式、回滚版本与恢复步骤；存在未人工核对的 payout/settlement 时不得发布。

所有阻断项修复并记录证据后，才创建 Contract 首发标签。
