# Railway 票务核账 / Fare reconciliation

适用于当前 0.4.0 修复候选包。票务在确认登车后付款；每次外部付款前先将操作意图持久化到
`data/fare-journal.tsv`。同一操作的最后一条记录决定状态，待处理操作不会在重启后自动重付或退款。

## 记录格式与状态

每行五列，以真实 tab 分隔：`operation UUID`、`player UUID`、`owner UUID 或 -`、`amount`、`stage`。
金额必须是有限正数；同一操作的各行应使用相同 UUID、参与人和金额。

| 最后阶段 | 含义 | 处理 |
|---|---|---|
| `PAID` | 已确认入账 | 完成 |
| `DESTROYED` | 无 owner 且系统账户留空，票款按既有规则销毁 | 完成 |
| `DECLINED` | 已确认没有扣款 | 完成 |
| `REFUNDED` | 已确认退款 | 完成 |
| `WITHDRAW_PENDING` / `WITHDRAWN` / `DEPOSIT_PENDING` / `REFUND_PENDING` | 在中间阶段中断 | 核查 provider 账本，不能仅凭阶段判断钱是否已经转出 |
| `REVIEW_REQUIRED` | provider 异常或退款失败，结果不确定 | 人工核账 |
| `SYSTEM_ROUTING_FAILED` | 已扣款但系统账户入账失败 | 核对玩家与系统账户 |
| `DEBT_DUE` | 已发生的行程费用未收取 | 核对该费用并决定补收/免除，不自动重试 |

所有未完成阶段会阻止该玩家下一次付款；其他玩家正常使用。
运行中只追加记录并强制刷新到磁盘；日志损坏时拒绝忘掉待处理付款，启动会失败。

## 活跃旅程检查点

`data/journeys.yml`（schema 1）保存旅程 UUID、乘客/线路/owner、实际路程/区间、累计应付/已付额，
以及付款中的 operation UUID/金额。每个完成的物理心跳原子保存；关键付款前后立即保存。
进程崩溃最多丢失尚未完成写盘的当前心跳进度，不能将这部分未知路程补算为确定欠费。

关闭未付旅程或重启时，先核对 journal：确认已付的增量不再收费，未知付款只保留原操作待核账，
其余确定未付额以稳定旅程 UUID 记录 `DEBT_DUE`。途中 provider 禁用也保全已发生的未付费用。
恢复不会自动扣款；已恢复标记避免下次重启重复生成债务。正常结清旅程移除检查点，未结清保留审计快照。
请将两份文件一起备份；不要仅删除检查点或 journal 来解除付款阻塞。

## 操作流程

1. 停服或禁用 Railway，备份完整插件数据目录及经济 provider 的账本。记下 operation UUID、金额、玩家、owner/系统账户和最后阶段。
2. 使用 provider 的交易记录核对实际转账。单看当前余额不足以证明某次付款成功；余额可能被其他交易改变。
3. 只有确认结果后才补收或补偿。未确认外部结果时保留 pending/review 状态，避免再次扣款或双重退款。
4. 完成核账后，在 journal **追加**同一操作的五列终态行：已入账用 `PAID`；已退款用 `REFUNDED`；确认未扣款用 `DECLINED`；原系统销毁语义确认成立才用 `DESTROYED`。
   对 `DEBT_DUE`，补收且收款方入账确认后写 `PAID`；服主明确免除时写 `DECLINED` 并在独立核账记录中注明免除理由。
5. 重启 Railway，让 journal 重新读取终态。核对该玩家可以再次付款，保留备份和核账记录。

不要删除整份 journal 来解除阻塞，不要在插件运行时编辑，不要把未核实的未知操作改成终态。
没有内置自动核账命令；本候选包不会替服主重新执行含糊的经济操作。

## English operator notes

The five TSV columns are operation UUID, player UUID, owner UUID (or `-`), amount, and stage.
The latest record for an operation wins. Pending/unknown operations block further charges for that payer and are never replayed automatically.
Active fare checkpoints in `data/journeys.yml` are reconciled against the journal on closure/restart. Confirmed payments are protected from duplicate debt;
remaining known unpaid fares become `DEBT_DUE`. Recovery never auto-charges. Back up both files together.
Disable Railway, back up its data and the economy ledger, and verify the actual transfer using the provider's transaction history.
Perform any necessary compensation only after verification. Append the same operation/participants/amount with a confirmed terminal stage,
then restart Railway. Keep a separate audit note for any expressly waived `DEBT_DUE` marked `DECLINED`.
Do not delete the journal, edit it while running, or mark an ambiguous transfer complete from balances alone.
