# 2026-10-20：非真人计划续推进证据

工作树基于 main `5b7893c`，无提交、推送、生产部署或发布标签。保留原有其他插件 WIP。
本目录是新候选的独立证据，不覆盖 framework-progress-2026-10-20 的旧包结果。

## 交付范围

| 任务 | 本轮结果 | 保留的边界 |
|---|---|---|
| CT-C03 | 永久定向互评、独立 v1 文件、权限/双语确认、上限政策、可选镜像、config/lang 迁移 | 真实玩家 Dialog/库存界面与 provider 展示未验，总任务未勾选 |
| CT-C01 L1/L2 | 借贷生命周期/严格存储，无抵押转账恢复内核与永久阶段回执 | 未绑定生产生命周期，无玩家入口；抵押物交接仍待实现，不能称仅缺真人 |
| CT-B01 | 候选全部存档、版本/无版本边界、迁移、hash、检查单、备份/回退 | 未创建正式 release；未来代码变更需重新核对 |
| REG-B01 | 完整版本表、bundled 资源断言、迁移链、恢复边界及候选 hash | 比赛/装备/资金/Folia 验收仍归 Regions/PLAN §10.2 |
| REG-D04/05 | 取舍完成：当前版本保留 Lifecycle BasicCommand 和现有菜单协调层 | 不宣称已实现 Brigadier 树或整体 Menu 迁移 |
| SC-B01 | 版本 2/2/2、存储/迁移回归及数据保护修复、候选 hash | 余额/效果/异常停服/Folia 矩阵仍归 SC-V01 |

实现说明：
[互评](../../Contract/docs/reviews-evidence-2026-10-20.md)、
[借贷批次](../../Contract/docs/loan-evolution-2026-10-20.md)、
[Contract 基线](../../Contract/docs/data-baseline-2026-10-20.md)、
[Regions 基线](../../Regions/docs/data-baseline-2026-10-20.md)、
[Regions 取舍](../../Regions/docs/framework-decisions-2026-10-20.md)、
[StateCharge 修复](../../StateCharge/docs/storage-verification-2026-10-20.md)。

## 自动门禁

全部命令从仓库根 PowerShell 执行：

```powershell
.\gradlew.bat :Contract:test :Contract:build :Contract:jarGate
.\gradlew.bat :StateCharge:test :StateCharge:build :StateCharge:jarGate
.\gradlew.bat :Regions:test :Regions:build :Regions:jarGate
.\gradlew.bat build jarGateAll
.\gradlew.bat -p buildSrc test
```

均成功。最终 Contract 301、StateCharge 53、Regions 386；全仓汇总 **3,090 项**，
failures/errors/skipped 均为 0，含 buildSrc 24 项和未改输入的 up-to-date 测试。
全仓门禁之后又补两项测试并重跑完整 Contract；生产 jar hash 未变化。
精确项目计数见 [test-summary.csv](test-summary.csv)。

StateCharge 先增加回归时，旧存储实现 20 例中 5 例失败；修复未来版本检查、flush 错误传播及
备份保全后全部通过。互评覆盖并发、原子失败、重复/反向、未来文件拒绝写、先本地后镜像；
借贷覆盖逐扣/付一次、不确定结果保留、审计/合同提交失败后的新实例恢复及严格阶段存储。

13 个成品的独立审计全部 OK，见 [artifacts/report.md](artifacts/report.md) 和
[audit.json](artifacts/audit.json)。核对 plugin.yml、权限/命令声明、bStats id、SQLite、
Adventure、Kotlin 与打包内容；未访问 bStats 后台。基线直接从最终 jar 提取，见
[data-baselines.csv](data-baselines.csv)。

| 候选 | SHA-256 |
|---|---|
| Contract | `613B7DEAB2603546DBF2E91E0951BB841FB19DE49A91028FFA5E938D7B271BE8` |
| StateCharge | `D890536EBB4159FE0FDB8A354FB1B0364FC47498670A751FB9840E858396991A` |
| Regions | `76C0A1644D7FF958DD91145E8B23E511E3EFE09EBCB87F86A38DF392C258D701` |

## 隔离服务端

复用 server-smoke-2026-10-18/run-smoke.ps1，使用新 GUID 临时目录。只读取原测试服的
Paper/Java/provider/旧插件数据并复制；只启动临时副本，绑定 127.0.0.1，结束后无遗留 Java
进程。没有把新 jar 部署回用户原测试服/生产服。工作目录保存在 smoke/work-root.txt。

```powershell
.\verification\nonhuman-plan-2026-10-20\probe\build-probe.ps1
# WorkRoot 使用新的临时目录，不能复用已存在实例
.\verification\server-smoke-2026-10-18\run-smoke.ps1 `
  -Scenario @('a','b','118a','118b') -WorkRoot <new-temp-root> `
  -EvidenceDir <this-directory>/smoke `
  -ExtraPluginJar <this-directory>/probe/build/CubeXFrameworkProbe.jar
.\verification\nonhuman-plan-2026-10-20\summarize-evidence.ps1
```

| 场景 | 环境与范围 | 探针断言 | 错误过滤 |
|---|---|---:|---|
| run-a | Paper 26.1.2-53 / Java 25.0.2；Metro 轮，真实 CMI/CMILib/Vault 已加载 | 36 | 0 |
| run-b | 同上；Railway 轮 | 37 | 0 |
| run-118a | Paper 1.18.2 / Azul Java 17.0.16；BookLite/MountLicense/Contract/Reputations/Metro，Essentials/Vault | 28 | 仅已知 CraftLegacy 初始化提示 1 行 |
| run-118b | 同上；Railway 替代 Metro | 29 | 同上 |

Paper 26.1.2 A/B 合计覆盖 12 个插件，Metro 与 Railway 始终分开；1.18.2 A/B 合计覆盖其
支持线上的 6 个插件。命令、reload、关闭均成功。每轮探针全文和错误行保留为
[smoke-summary.csv](smoke-summary.csv)、smoke/*-probe.txt、smoke/*-errors.txt，
原始命令输出为 smoke/commands-*.txt。

探针实际执行：真实 ItemStack ItemMeta/PDC 的 SERVICE/SALE 读写与旧池不复活；互评以合成
Player 调用服务，写盘、新实例读取、防重复、独立积分和未来格式失败保全；借贷模型放款后
本金不在托管、期限读盘及禁止旧退款；StateCharge v1 忽略/备份、v2 秒数持久化、dirty reload
拒绝未来版本且主/备份/内存都保留。后者只在安装 StateCharge 的两轮运行。
沿用 Railway 原生 tick 与 EcoBalancer 单 handler 检查。

本探针没有操控真人背包/GUI，没有调用真实 Vault 放款或还款；LoanService 内核仅以测试经济
验证资金步骤。没有运行本轮 Folia、JVM 强杀恢复、跨区或多人比赛，不把文件读写称作这些验收。

## 后续

CT-C01 的抵押物和生产/玩家入口、CT-C02 sharedPool、CT-C04 周期租赁仍是未完成代码；
周期租赁最后处理。Regions D/E、CT-E01、LIB-S01/S02/S03 继续遵守根计划的实服前置。
人工审核、真实资金/物品/Folia、bStats 后台和历史 worktree 删除均未被本轮勾选替代。
