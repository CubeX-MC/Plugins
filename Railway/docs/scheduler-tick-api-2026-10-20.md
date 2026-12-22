# MR-C01 后续：共享原生 tick API（2026-10-20）

风险 R3；仅收敛 tick 访问与计数生命周期，保留列车物理/票价/portal 时序及既有 public shim。
工作树基于 `main` / `5b7893c`，保留原有 Railway/Folia WIP，无提交/推送。

## 实现

- `CubexScheduler.currentTick` / `ensureTickCounter()`：优先反射服务端 `Bukkit.getCurrentTick`，
  接受 `Number`（Paper 返回 `Integer` 也可用）；方法缺席或调用失败时使用 global heartbeat。
  仅读取不创建周期任务，未启动且无服务端时钟时为 0。
- `ServerTickClock` 将并发初始化串行化，最多保留一个未取消的 fallback 任务。
  任务成功创建后才登记，因此启动失败可重试；`cancelAll()` 撤销，重新初始化不清零。
- `LegacySchedulerAdapter` 保留公开签名与 tick opt-in 门禁，委托同一个原生时钟。
- Railway 的 `SchedulerUtil` tick 入口改为复用 `Metro.taskScheduler`；不再通过旧 adapter。
  其他调用点保持原签名；初始化前的反射读取也修正为 `Number.toLong()`。
- fallback 是插件级全局 tick 计数，不是墙钟或 Folia 每个 region 的独立时钟，不能持久化为截止时间。
  旧 Bukkit 零延迟周期与原生初始 delay 1 均于下一 tick 开始；period 仍为 1。

## 验证

新增 5 项测试覆盖服务端读数、并发启动、启动失败重试、取消/重启、原生与旧接口共享时钟。
调度模块共 **5 类 / 16 项**；取消后的旧回调不再推进计数。完整回归：

```powershell
.\gradlew.bat :modules:cubex-scheduler:test :Contract:test :Railway:test :Metro:test --console=plain
.\gradlew.bat build jarGateAll --console=plain
.\gradlew.bat -p buildSrc test --console=plain
```

均通过。Metro **656** 项、Railway **736** 项，failures/errors/skipped 为 0。
最终 jarGate、13 个成品审计均通过；Java 17/21 目标、外置/内嵌模式及依赖版本未变。

真实隔离 Paper 26.1.2-53 与 1.18.2-388 均验证 Railway 原生读数等于服务端 tick，
两侧加载/命令/reload/正常关闭通过。Folia fallback 的本轮实机列车矩阵未执行，不能借用旧候选包
矩阵声称新包已验；同步传送与 shim 删除仍是独立切片。

| 成品 | SHA-256 |
|---|---|
| railway-0.4.0.jar | `F287C0F9E098E7BFABB9ECA19971C8718F36D619A92950B5B7C65CC9305D091A` |
| metro-1.1.9.jar | `80A3B191D2C545CF9D834944811EE1F514F072976D83A3ED0841D7887C366F02` |
| CubeXLib-0.1.0.jar | `17B8EAD497B5F963FC7E86A7C0D8E7D7889377EEFCFABAA55A12E7FF0C9816E7` |

完整证据与复跑入口：[`本轮记录`](../../verification/framework-progress-2026-10-20/README.md)。
