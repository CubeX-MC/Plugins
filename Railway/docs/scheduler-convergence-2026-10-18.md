# 调度兼容层收敛记录（MR-C01，Railway 侧，2026-10-18）

> 2026-10-20 后续：共享原生 tick API 已补齐，Railway tick 入口改为插件级 scheduler 转发；
> 下文“无 tick 访问器”为本批当时的边界。当前状态与证据见
> [`scheduler-tick-api-2026-10-20.md`](scheduler-tick-api-2026-10-20.md)。

本文件记录 Railway 侧 `LegacySchedulerAdapter` 调用面的本批收敛：`src/main` 中剩余的全部
**调度**调用点迁到 `cubex-scheduler` 的 `CubexScheduler` 原生 API；不能等价迁移的辅助能力
（同步传送、tick 计数）保留并写明理由。Metro 侧同形记录见
[`Metro/docs/scheduler-convergence-2026-10-18.md`](../../Metro/docs/scheduler-convergence-2026-10-18.md)。

## 结论

- `Railway/src/main` 中已**没有** `SchedulerUtil.globalRun/entityRun/regionRun/asyncRun/cancelTask`
  的调度调用点，也没有 `SchedulerUtil.isFolia()` 调用点（统一改用同一静态检测
  `VersionUtil.isFolia()`）。剩余 `SchedulerUtil` 调用只有同步传送与 tick 计数两类辅助能力。
- 周期任务与一次性任务在本批一起迁移，逐项核对后 Bukkit 零延迟语义可以等价表达：
  `runTaskTimer(delay = 0, period = N)` 首次执行在下一 tick，`CubexScheduler.run*Timer` 的
  `max(1, delay)`/`max(1, period)` 夹紧仍落在下一 tick / 每 N tick；Folia 侧旧适配器本来就夹紧 delay。
  旧适配器的 `period <= 0 → 一次性` 分支在 `TrainScheduler` / `TrainDisplayController` 的
  `period <= 0L` 分支显式保留，行为不变。
- 任务句柄从 `Any?`/`BukkitTask` 收敛为 `CubexTask`：`TrainInstance.portalTask`、
  `LineServiceManager.heartbeat`、`TrainScheduler.tasks`、`PlayerInteractListener` 清理任务、
  actionbar/continuous 任务表都改类型；取消统一 `cancel()`，插件级 `cancelAll()` 由
  `CubexPlugin.bind` 在关闭链兜底。
- `ServiceRuntime` 的 Folia 归属判断没有改动：本批只换调度入口，不改变执行域。

## 迁移清单（Railway）

> 行号为迁移前基线定位；迁移后同文件行号有 ±几行偏移。

| 文件:行 | 调用形态 | 语义域 | 迁移后 |
|---|---|---|---|
| `Metro.kt:216` | 自动保存回调 `asyncRun(...,0L)` | async | `taskScheduler.runAsync(command)` |
| `listener/PlayerInteractListener.kt`（字段初始化） | 1200 tick 周期清理 pending 矿车 | global periodic | `runGlobalTimer(task,1200,1200)`；句柄 `CubexTask?`，`shutdown()` 调 `cancel()` |
| `listener/PlayerInteractListener.kt:125` | 点击冷却后移除 `lastInteractTime` | entity delayed | `runAtEntityLater(player,task,cooldown/50)` |
| `listener/PlayerInteractListener.kt:468` | 延迟生成矿车 | region delayed | `runAtLocationLater(location,task,spawnDelay)` |
| `listener/PlayerMoveListener.kt`（3 处） | actionbar / title / countdown 周期 | entity periodic | `runAtEntityTimer(player,task,0,interval)`；任务表 `CubexTask`；任务内自取消与 quit/shutdown 均 `cancel()` |
| `listener/VehicleListener.kt:110` | 下车后延迟移除矿车 | region delayed | `runAtLocationLater(location,task,despawnDelay)` |
| `manager/PortalManager.kt:275` | 传送门延迟移除源矿车 | entity delayed | `runAtEntityLater(sourceCart,task,teleportDelay)` |
| `manager/PortalManager.kt:287` | 目的地区块延迟传送 | region delayed | `runAtLocationLater(destination,task,teleportDelay)` |
| `manager/PortalManager.kt:307` | 客挂载完成后 2 tick 回写 | region delayed | `runAtLocationLater(destination,task,2L)` |
| `service/LineServiceManager.kt:52` | 服务心跳（每 tick 全局周期） | global periodic | `runGlobalTimer(task,1,1)`；`heartbeat: CubexTask?` + `cancel()` |
| `service/ServicePortalTransfer.kt:35` | 传送门前暂停后的延迟恢复 | global delayed | `runGlobalLater(task,delay)`；句柄进 `TrainInstance.portalTask: CubexTask?` |
| `service/ServicePortalTransfer.kt:124` | Folia 延迟恢复 | global delayed | `runGlobalLater(task,delay)` |
| `model/EntityModelController.kt:203` | 视觉模型传送失败后延迟退役 | entity delayed | `runAtEntityLater(cart,task,1L)` |
| `physics/LeashCoupler.kt:120` | 绳结移动失败清理 | entity delayed | `runAtEntityLater(dummy,task,1L)` |
| `physics/LeashCoupler.kt:167` | Folia 绳结按 dummy 归属线程更新 | entity immediate | `runAtEntity(dummy,task)` |
| `physics/LeashCoupler.kt:176` | 绳结失败二次清理 | entity delayed | `runAtEntityLater(dummy,task,1L)` |
| `physics/LeashCoupler.kt:215` | 关闭时按 dummy 归属线程移除 | entity immediate | `runAtEntity(entity,task)` |
| `train/TrainInstance.kt:622` | Folia 下按实体应用初始速度 | entity immediate | `runAtEntity(cart,task)` |
| `train/TrainMovementTask.kt:99` | 实体线程移除矿车并取消会话 | entity immediate | `runAtEntity(minecart,task)` |
| `train/TrainDisplayController.kt:437` | 显示任务 helper（一次性/周期共用） | entity one-shot/timer | `period <= 0 → runAtEntityLater`；否则 `runAtEntityTimer` |
| `train/TrainScheduler.kt:15-18` | 会话任务统一入口 | entity one-shot/timer | `runAtEntityLater` / `runAtEntityTimer`；`tasks` 取消改 `CubexTask.cancel()` |
| `service/BoardingFallback.kt:25/82` | 玩家线程重试上车/失败提示 | entity delayed | `runAtEntityLater(player,task,retired,1L)`；实体退役时走 retired 提示失败 |
| `service/PluginChunkTickets.kt:62` | 区块 ticket 同步到所属 region | region immediate | `runAtLocation(center,action)` |
| `service/ServiceBoarding.kt:70` | 挂载确认延迟复核 | entity delayed | `runAtEntityLater(player,task,retired,1L)` |
| `util/MountAwareTeleportUtil.kt:30/56/84` | 下车/回挂的延迟传送 | entity/region delayed | 参数由 `Plugin` 收窄为 `Metro`；`runAtEntityLater` / `runAtLocationLater` |
| `listener/RailwayEntityLifecycleListener.kt:23/54` | 区块加载后延迟回收 tagged 残留 | entity delayed | `runAtEntityLater(entity,task,1L/40L)` |
| `util/SoundUtil.kt:61` | 音符序列延迟播放 | region delayed | 参数收窄为 `Metro`；`runAtLocationLater(player.location,task,totalDelay)` |

## 明确保留（不是遗漏，是语义不能等价迁移）

1. **同步传送 `SchedulerUtil.teleportEntity`**
   - 调用点：`model/EntityModelController.kt`、`physics/LeashCoupler.kt`、
     `util/MountAwareTeleportUtil.kt`。
   - 理由：Paper 旧路径为**同步** `entity.teleport(...)`，且调用点位于该实体/区域归属线程；
     `CubexScheduler.teleportAsync` 在 Paper 使用异步传送语义，会改变模型/绳结/乘客树在同一 tick
     的可见性。无 Folia + Paper 双端同 tick 回归证据前保留。
   - 后续：若迁移，需要补"传送后同 tick 挂载/绳结可见"的实服回归。
2. **tick 计数 `SchedulerUtil.getCurrentTick()` / `ensureTickCounter()`**
   - 调用点：`LineService`、`TrainInstance`、`VehicleListener`、`TrainDisplayController`、
     `LineServiceManager`、`RailwayPlaceholders`、`VirtualTrain`、`LocalDispatchStrategy`、
     `ServicePortalTransfer`、`Metro.onEnable`。
   - 理由：`cubex-scheduler` 无 tick 访问器；旧适配器在 Paper 反射 `Bukkit.getCurrentTick`，
     在 Folia 用插件级每 tick 计数。并入共享模块需要新的 API 与 Folia 测试，超出本批。
3. **`SchedulerUtil` 调度方法本体与 `LegacySchedulerAdapter`**
   - 生产调度调用点已清零；保留为兼容 shim（`SchedulerUtilTest` 仍覆盖旧 fallback 语义）。
     删除是独立清理任务，不能以"import 消失"作为 MR-C01 关闭依据。
4. **`SchedulerUtil.isFolia()`**：本批直接把全部调用点改为 `VersionUtil.isFolia()`
   （旧方法本来就委托同一静态检测），属于去依赖，不是行为变更。

## 行为等价性核对

- **延迟/周期语义**：同 Metro 侧推导；`period <= 0` 一次性分支显式保留。
- **取消**：句柄统一 `CubexTask`；`ManagedCubexTask.cancel()` 幂等并取消底层 handle；
  `TrainInstance.portalTask`/`heartbeat`/显示任务表在 shutdown、reload（quiesce/startHeartbeat）、
  任务内自取消路径上都会取消自身。
- **禁用**：`CubexScheduler` 绑定 `CubexPlugin` 关闭链 `cancelAll()`；`LineServiceManager.shutdown()`
  先 `stopHeartbeat()`；Folia "先停 region 后 onDisable"的既有约束未被本批改变
  （`onDisable` 仍不做 region 调度，见 `docs/architecture.md` / `folia-rw-r01-design.md`）。
- **Paper 实体退役语义**：原生 entity 任务在 Paper 也会因实体退役跳过；旧适配器在 Paper 无条件执行。
  这是有意的收敛，调用点原有 `isValid`/`isOnline` 防御保留；`ServiceBoarding`/`BoardingFallback`
  显式使用 retired 回调保证失败反馈与预留释放。
- **Railway 归属边界**：`ServiceRuntime`、`AsyncCartTransport`、`LineService.requestUpdate`
  等 Folia 线程边界未改动，只替换了提交任务的 API。

## 测试与验证（2026-10-18）

调整的测试：
- `TrainSchedulerTest`：一次性/周期分别断言 `runAtEntityLater`/`runAtEntityTimer` 与 `CubexTask.cancel()`。
- `ServicePortalTransferTest`：延迟恢复改 mock 插件级 `CubexScheduler.runGlobalLater`，断言 generation 取消后不传送。
- `MountAwareTeleportUtilTest`：传送仍走保留的 `SchedulerUtil.teleportEntity`（静态 mock），
  调度改为插件级 native mock。
- `PluginChunkTicketsTest`：region ticket 同步改 mock native `runAtLocation` 并内联执行。
- `PortalManagerTest`：传送门延迟任务的 inline 执行助手改插件级 native mock。
- 既有 `ServiceRuntimeTest`、`EntityMotionDriverTest`、`AsyncCartTransportTest`、
  `RegionalRailCaptureTest`、`LineServiceManagerQuiesceTest` 等原生调度 mock 未改动。

验证命令与结果见本文件末尾"验证记录"；两侧 `:test :build :jarGate` 均通过。

## 未覆盖 / 后续

- 本批没有 Folia 实机回归：周期显示、Bedrock 归零、传送门延迟、心跳取消/停服的 Folia 线程语义
  只有单测与 Paper/Bukkit 等价推导。建议在既有 Folia 26.1.2 矩阵补一轮并留证。
- 旧 shim（`SchedulerUtil` scheduling 方法 + `LegacySchedulerAdapter` + `SchedulerUtilTest`）删除、
  同步传送/tick 计数替代 API 属于后续批次；不影响本批"调用点全部迁移或明确保留"的关闭条件。

## 验证记录

- `.\gradlew.bat :Metro:test :Metro:build :Metro:jarGate --console=plain`：
  Metro 测试通过（651 项，0 失败/错误/跳过），build 与 jarGate 通过。
- `.\gradlew.bat :Railway:test :Railway:build :Railway:jarGate --console=plain`：
  Railway 测试通过（730 项，0 失败/错误/跳过），build 与 jarGate 通过。
- 暂未执行：Folia 实机、多人真实客户端；不以此文件声称已完成实服验收。
