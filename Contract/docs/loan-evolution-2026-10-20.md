# CT-C01 借贷独立演进批次

2026-10-20 工作树，R3。此批次独立于已完成的批量/模板/一次性定时发布 P1–P3，
不改变该 artifact 的范围，也不把周期租赁混入其中。

## 本批交付与边界

L1 模型/存储已实现：LoanAgreement v1 区分 OFFERED、ACTIVE、REPAID、DEFAULTED、CANCELLED；
放款前可退的托管本金和放款后已属于借款人的本金分别计算，固定整分还款金额，期限从确认放款起算。
还款必须在到期前授权，延迟确认的入账保留原操作身份；到期默认判负不凭空从托管退款。
模型支持可选抵押物终态归属（还款归债务人、逾期归债权人），但本批未开放物品托管入口。

L2 的无抵押转账恢复内核已实现并以真实 YAML + 模拟经济测试：准备本金、确认放款、扣还款/入账、
未接受退款、逾期判负。LoanTransferStore v1 保存永久操作回执，操作身份按合同+动作固定，
只持久化确认过的阶段，不从旧备份猜测付款。

**生产接入仍未完成**：LoanService 只供该批服务回归，不绑定 ContractPlugin、不注册借贷命令、
不加入创建向导。现有 ContractService 对 LOAN 的旧付款/退款/取消/调解/自动清理入口关闭，
旧 pending 恢复保留 LOAN 记录；开发记录不会被旧托管结算路径误付。
因此当前 README 仍不承诺可用借贷玩家流程，CT-C01 总任务保持未完成。

## 转账恢复规则

| 动作 | 确认步骤 | 故障恢复 |
|---|---|---|
| RESERVE | READY→WITHDRAWING→WITHDRAWN→DONE | WITHDRAWN 只补合同锚点，不再次扣款 |
| DISBURSE / CANCEL | READY→PAYING→PAID→DONE | PAID 只补状态与时间，不再次入账 |
| REPAY | READY→WITHDRAWING→WITHDRAWN→PAYING→PAID→DONE | WITHDRAWN 可继续未开始的入账，PAID 只补终态 |
| WITHDRAWING / PAYING | Vault 调用前先落日志 | 结果不确定，保留 hold，不自动扣/付/退款/判负；需 provider 记录核对 |

每个调用前写必需审计和阶段，调用成功后落确认阶段，合同再写对应 metadata 操作锚点/状态。
缺合同、角色/金额不匹配、冲突操作、损坏 journal、旧 pending 未解决时拒绝继续。
提取 phase 的存储失败不发布内存，合同保存失败恢复旧内存，已确认回执供重启后补状态。

## 验证与后续顺序

LoanAgreement/LoanStorage：本金离开托管、完整生命周期、整分/期限溢出、抵押归属、
不同步状态拒绝保存、旧 SERVICE 共存、缺失借贷段拒绝旧备份并保留内存。
LoanTransferStore/LoanService：同 ID 幂等、跳阶段拒绝、原子替换失败、未来版本写保护、
扣/付各一次、不确定 debit/credit 不重放、权限/参与者/余额拒绝、confirmed receipt 在审计或
合同保存失败后通过新实例恢复、损坏日志阻止自动到期。隔离 Paper 探针只验模型/文件读写，
没有调用真实 Vault 放款/还款，也没有真人背包操作。

下一批按以下顺序实现，均属 CT-C01 未完成代码：

1. 可选抵押物接受确认与库存交接日志、异常保留/领取权、主手变更/背包满/保存失败保护。
2. 把 LoanTransferStore 生命周期与 LoanService 接入 ContractService 同一锁、启动恢复与过期任务；
   增加在线后继续 READY 扣款的明确入口，不重试不确定阶段。
3. 创建/接受/还款/取消的命令和 GUI 共用预览与二次验证，权限声明、双语与限制、状态/欠款/期限展示。
4. 自动化之后单独完成真实 Vault、重启和物品/真人验收；不要以本批内核测试代替它。

首发基线需随最终代码再核对。含 loan/loan-transfers 开发数据不得交给旧恢复代码；
这次数据支持也不代表 sharedPool 或 RECURRING 已实现。
