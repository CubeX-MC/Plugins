# CT-R01 物品托管去重（2026-10-20）

## 范围与不变量

R3 存储/物品重构；基于 `main` / `5b7893c` 的工作树，保留开工时的 ALLIANCE WIP。
本切片不改合同类型、资金执行、命令、权限、配置或语言版本；没有提交、推送或生产部署。

- `Participant` 的 ITEM 载荷成为内存中唯一的来源实物；`deliveryItems` / `rewardItems`
  分别读写 CONTRACTOR / OWNER 的同一份数据，不再独立维护可漂移的列表。
- 清空实物时保留原 ITEM 展示 reference 与非物品资产。领取同时清空对应 entitlement 与来源实物。
- 交付保存失败恢复参与者完整 stake、目标进度与背包；领取保存失败恢复完整 stake、entitlement 与背包。
  背包满时不清空任何来源，也不保存领取结果。
- 终态 `item-claims` 保持既有 recipient/source 快照格式与唯一领取路由；本轮没有重做资金恢复协议。

## 存档兼容

SERVICE 的落盘实物继续在旧 `delivery-items` / `reward-items` 中，参与者 ITEM 条款只写 reference，
不再重复写 `stake[].item`。读取池后填充参与者内存数据。旧档中的池为权威，包括“池不存在”表示
已经领完的情况；不会从旧 participant 残留的实物副本恢复一个已领取的池。
SALE 继续使用 participant 的物品载荷和原有终态领取权；领取后移除来源载荷。

没有新增必填字段，无需 config/lang 迁移。旧 SERVICE 读取器仍能读取池；旧 pre-entitlement 运行时
会忽略其不认识的 `item-claims`，因此存在无法由旧 SERVICE 池表达的未领物品时，维持禁止降级的约束。
升级前备份整个 Contract 目录；不通过回滚旧物品快照撤销已经完成的领取。

## 自动验证

- 新增 `ItemEscrowTest`、`ItemEscrowStorageTest`、`ItemClaimServiceTest` 共 13 项；
  开工时首批 12 项中的 10 项在原实现失败，确认能捕捉双份来源及领取后残留问题。
- `SaleTest` 的旧池 fixture 改为通过兼容入口导入旧载荷，不再假定存在第二份独立可变列表。
- `.\gradlew.bat :Contract:test :Contract:build :Contract:jarGate --console=plain` 通过。
- 最终 `.\gradlew.bat build jarGateAll --console=plain` 通过；Contract **43 类 / 258 项**，
  failures/errors/skipped 均为 0；jarGate 为 EMBEDDED、自有字节码 61、未 relocate Kotlin 为 0。

最终 `contract-0.1.0.jar` SHA-256：
`8B7D591E0B289EB54B635FDA766B8AB310425E7FBA98427C7FA169E473E77BE7`。

## 真实服务端覆盖与边界

隔离 Paper 26.1.2-53 / JDK 25.0.2（Metro、Railway 分轮）及 Paper 1.18.2-388 / JDK 17.0.16
均通过真实 Bukkit ItemStack、名称、lore、PDC、耐久、unbreakable 与数量的 YAML 往返：
SERVICE 奖励/交付、成功领取权、SALE 成功交换/退款领取权，以及旧已领取 SERVICE 残留副本。
每次往返创建新的 `ContractStorage` 并重新读取磁盘，**不是 JVM 崩溃/重启测试**。
探针中的 SALE 已领形状由模型显式构造；真实玩家库存移动不由该探针证明。

真实玩家的创建/审批/领取、背包满、Vault 余额、Folia 线程与故障停服仍按 CT-V01/CT-V02 验收。
本轮没有以服务器模型探针代替这些项目。完整日志、源码、命令与最终包审计见
[`verification/framework-progress-2026-10-20`](../../verification/framework-progress-2026-10-20/README.md)。
