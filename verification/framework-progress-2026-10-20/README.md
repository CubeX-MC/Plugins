# 2026-10-20 框架与项目推进证据

本轮范围：PLAN `CT-R01` 物品托管去重、`MR-C01` tick API 后续切片与全仓候选包复验。
工作树基于 `main` / `5b7893c`，保留开工时已有的多插件 WIP；无提交、推送或生产部署。

本轮完成 3 个切片，新增 20 项回归：

| 切片 | 结果 | 详细证据 |
|---|---|---|
| CT-R01 物品来源去重 | SERVICE 池成为 participant ITEM 视图；旧档已领取池不复活；领取/交付失败恢复完整 stake | [Contract](../../Contract/docs/item-escrow-dedup-2026-10-20.md) |
| MR-C01 原生 tick API 后续 | 原生与旧 API 共用时钟，初始化/取消/重启可恢复；Railway 复用插件级 scheduler | [Railway / 共享模块](../../Railway/docs/scheduler-tick-api-2026-10-20.md) |
| ECO-L01 日志生命周期 | 修复重复 FileHandler、同分钟归档覆盖与压缩失败删原文；最终实服错误归零 | [EcoBalancer](../../EcoBalancer/docs/file-logger-verification-2026-10-20.md) |

## 自动门禁与候选包

```powershell
# 受影响项目回归
.\gradlew.bat :modules:cubex-scheduler:test :Contract:test :Railway:test :Metro:test --console=plain
# 修复日志后的最终工作树，全量且无测试过滤
.\gradlew.bat build jarGateAll --console=plain
# 根 build 不包含此独立构建的测试
.\gradlew.bat -p buildSrc test --console=plain
# 复用成品检查器，输出到本轮目录
& verification/release-artifacts-2026-10-18/audit-jars.ps1 -OutDir verification/framework-progress-2026-10-20/artifacts
```

以上通过。`build-final.log` 为最终根门禁（195 个任务，19 执行 / 176 up-to-date）；
`buildSrc-test.log` 的 24 项已是最新。合计 **3,038 项**、failures/errors/skipped 均为 0，
包括未改输入的 up-to-date 测试；[逐项目计数](test-summary.csv)。关键项目：
Contract 258、调度模块 16、Metro 656、Railway 736、EcoBalancer 90。
已有 Gradle 9 弃用提示、Mockito/JVM CDS 提示及既有 Kotlin 静态条件警告，不影响本轮门禁。

12 个业务插件 + CubeXLib 的 **13 个非 plain 成品全部 OK**：
[包内容、版本、SHA-256 与四项审计](artifacts/report.md)、[机器可读结果](artifacts/audit.json)。
REPO-V01 的 bStats 后台项目名与完整 README 权限人工核对仍未执行，任务继续未勾选。

## 隔离运行验证

所有源测试服只读取，服务器开在全新的临时目录；游戏端口只绑定 127.0.0.1。
Metro 与 Railway 分轮安装。辅助探针仅加入隔离服，未写入业务插件成品或源测试服。
每轮通过 RCON 执行插件列表、help、reload、配置检查，再正常停服；所有隔离 Java 进程已退出。

| 轮次 | 环境与范围 | 结果 |
|---|---|---|
| `smoke/run-a`、`run-b` | Paper 26.1.2-53、JDK 25.0.2、Vault 1.7.3-CMI + CMI 9.8.7.5、其余已有测试依赖；两轮合计 12 业务插件 | 启用/reload/正常关闭通过；复现 EcoBalancer 旧日志错误（每轮 2 条），据此修复 ECO-L01 |
| `smoke/run-118a`、`run-118b` | Paper 1.18.2-388、JDK 17.0.16、Vault 1.7.3 + EssentialsX 2.20.1-dev+27；BookLite/MountLicense/Contract/Reputations/Metro/Railway 分轮 | 六个目标插件启用/reload/关闭通过；物品探针 17/18 项通过，Railway 原生 tick 等于服务端读数 |
| **`smoke-final/run-a`、`run-b`** | 修复日志后的最终包；Paper 26.1.2-53 / JDK 25.0.2，12 业务插件分轮 | 启用/reload/关闭通过；探针 **18/19 项**通过；两轮 ERROR/SEVERE/Exception 过滤各 **0** |

1.18 两轮唯一 ERROR 文本来自服务端 `CraftLegacy Initializing Legacy Material Support` 的 stderr，
没有业务插件异常；不能将该提示写成全服错误为零。EcoBalancer 不在 1.18 本轮目标集中。

真实物品探针覆盖 ItemStack 数量、display name、lore、PDC、耐久、unbreakable；
SERVICE 奖励/交付与终态领取权、SALE 成功/退款领取权、旧已领取 SERVICE 的残留实物载荷。
它通过新的 `ContractStorage` 实例重新读盘；早期日志里标作 `restart` 的断言实际也是 storage reload，
**没有模拟 JVM 崩溃或完整玩家背包移动**。最终探针已改用准确的 `storage reload` 标签。
SALE 已领形状由模型构造，库存保存失败/背包满/二次领取由服务层回归测试覆盖。

最终两轮均实测 EcoBalancer 仅有一个文件 handler；停服后解压日志含探针 marker，
`latest.log` 与锁文件消失：[归档检查](file-logger-archive-checks.csv)。
压缩磁盘故障未在真实服注入。资金和事件税本身未运行。

探针原文：[最终 Metro 轮](smoke-final/run-a-probe.txt)、[最终 Railway 轮](smoke-final/run-b-probe.txt)、
[Paper 1.18 Metro 轮](smoke/run-118a-probe.txt)、[Paper 1.18 Railway 轮](smoke/run-118b-probe.txt)。
原始运行日志在 `smoke/`、`smoke-final/` 的 `.log` 中，本机保留；可提交的探针摘录另存为 `.txt`。

## 复跑

```powershell
& verification/framework-progress-2026-10-20/probe/build-probe.ps1
$runRoot = Join-Path $env:TEMP ('cubex-framework-' + [guid]::NewGuid().ToString('N'))
& verification/server-smoke-2026-10-18/run-smoke.ps1 `
  -Scenario @('a','b','118a','118b') `
  -WorkRoot $runRoot `
  -EvidenceDir verification/framework-progress-2026-10-20/smoke-recheck `
  -ExtraPluginJar verification/framework-progress-2026-10-20/probe/build/CubeXFrameworkProbe.jar
& verification/framework-progress-2026-10-20/summarize-evidence.ps1
```

探针构建使用本机 javac/jar 与已缓存的 Spigot 1.18.2 API；可用 `-ApiJar` 明确指定。
冒烟脚本增加 EvidenceDir / ExtraPluginJar，隐藏后台窗口，拒绝复用并递归删除已有实例目录，
并验证 WorkRoot 位于仓库外。旧 2026-10-18 结果未覆盖或删除。
`summarize-evidence.ps1` 汇总本轮已登记目录；对任意复跑目录需据实际路径调整后再引用结果。

## 剩余验收与下一入口

真实 Vault 余额守恒/故障注入、真人库存/GUI/多人签署、当前候选包 Folia region 运行矩阵仍未执行。
原有 R1-V01、CT-V01/CT-V02、ECO-C01 与 Railway 完整运行验收保持未勾选；SALE 真人验收继续暂缓。
下一优先项仍为 PLAN R1-V01 的真实双插件资金故障验收；需要真人时按已有安排补证据。
本轮没有扩大支持版本声明，也没有把旧包 Folia 记录挪给新候选包。
