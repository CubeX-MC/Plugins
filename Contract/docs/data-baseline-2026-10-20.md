# Contract 首发候选数据基线（CT-B01）

本记录锁定 2026-10-20 工作树候选的数据边界，未创建 release/tag。
成品名称、SHA-256、内置资源与测试结果见
[`../../verification/nonhuman-plan-2026-10-20/README.md`](../../verification/nonhuman-plan-2026-10-20/README.md)。
更改代码后必须重新生成候选证据，不能把此日旧包的通过结果转给新包。

| 文件/段 | 格式标记 | 当前含义与兼容边界 |
|---|---|---|
| config.yml | config-version 7 | 旧无版本按 v1；逐步迁移至 7，6→7 只补评价限制。MigrationRunner 留升级前备份，保留已有配置 |
| lang/zh_CN.yml、en_US.yml | lang-version 10（登记当日为 9，2026-12-23 补 9→10） | 1→2 旧颜色/占位符、2→3 全段 MiniMessage；3→10 各功能补键。两语言分别迁移，已有措辞优先 |
| contract.yml | 无全局版本键 | contracts.<id>；原四类型兼容，SERVICE 旧物品池权威。可选 batch、scheduled-at、item-claims、alliance 段按各自规则读取，不猜测全局版本 |
| contract.yml alliance | version 1 | UUID 签署/审批，MONEY stake 是唯一本金条款；无效联盟整库加载失败，不能跳过或回退到缺成员的旧备份 |
| contract.yml loan（开发底层） | version 1 | 本金/还款额/期限、放款与结束时间、生命周期；无效记录停止加载。尚无生产玩家入口 |
| loan-transfers.yml（开发底层） | version 1 | 永久借贷阶段回执；不确定扣/付禁止自动重放，严格原子写；尚未绑定插件生命周期 |
| contract.yml escrow metadata | 无独立版本键 | provider-owned Regions operation id、region/revision、lease/结算状态；同 ID 重放，不能删 metadata 解锁 |
| pending-transactions.yml | 无全局版本键 | WITHDRAW/DEPOSIT/SETTLEMENT；ALLIANCE funding-phase 及 settlement v1 分配计划。PREPARED/REFUNDING/PAYING 不确定结果需经济记录核对 |
| templates.yml | 无全局版本键 | templates.<id> 条款、owner/server 可见性；不保存资金、物品、进度或定时状态 |
| batch-acceptance.yml | 无全局版本键 | batches.<id>.<uuid> 最后领取时间与 child id，用于重复/冷却；启动时从合同补回缺失记录 |
| reputation.yml | 无全局版本键 | completed/cancelled/expired/disputed 原履约计数与名称；不从评价反填或自动导入 provider |
| reviews.yml | version 1 | 合同+评价者+被评者的定向永久记录，1–5 星/评语/时间；损坏拒绝读取，不回退可能漏票的旧快照 |
| events.log | 追加文本，无 schema 键 | 合同 id、事件类型与详情的审计流；只追加，不能当作 Vault 资金事实的替代 |

合同格式兼容依据：ContractStorage、ItemEscrowStorage、Sale、AllianceModel/Storage、
PendingTransactionStore、BatchAcceptanceStore、ContractTemplateStore 与 Reviews 测试；
config/lang 使用 ContractsMigrationTest，双语键及占位符使用 LanguageParityTest。
测试清单及计数记录于候选证据。当前没有 LOAN/sharedPool/RECURRING 玩家合同格式承诺。

## 备份与回退

停服后一起复制整个 plugins/Contract、Vault provider 的数据库与对应服务器/玩家数据；
保留 jar 的 SHA-256、Java/Paper/provider 版本和备份时间。只备 contract.yml 无法恢复
pending 日志、定时/批次限制、物品领取权或永久评价。

恢复先停服，成套恢复 jar 与同一时间点的数据，隔离启动核对合同状态、物品领取权、
pending、escrow lease 和余额后再开服。已经执行过 Vault 付款时，不能只回滚 Contract 数据
再次付款；先对账。未决资金日志不删除、不自动重放不确定 deposit。

含联盟签署/ALL_APPROVE、逐人结算计划、角色领取权、评价数据时不能直接降级到不认识这些格式
的 jar。需结清/迁出新能力，或恢复引入前的成套备份并处理备份之后的外部资金变化。
公开首发之后任何格式变化必须提供明确单向迁移、失败保全与回归测试。

此数据基线和自动化可以独立完成；真人合同/资金/背包与界面验收继续在 CT-V01/CT-V02/R1-V01。
