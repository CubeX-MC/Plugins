# Railway 架构

> 源码包沿用 `org.cubexmc.metro`、主类 `org.cubexmc.metro.Metro`——与 Metro 同名是**有意保留**的
> （见根 `AGENTS.md`「已定决策」），两者不能同时安装。

## 插件骨架

`Metro` 继承 `cubex-core` 的 `CubexPlugin`，所有启停都挂在它的 `TerminableRegistry` 上：

- 构建用 Gradle + `cubex-kotlin-plugin` 约定，内嵌模式：`cubex-core` / `-config` / `-i18n` /
  `-scheduler` / `-spatial` / `-gui` / `-economy` shade 并 relocate 进 `railway-<version>.jar`。
- 配置读取集中在 `ConfigFacade`；Railway 独有的调度 / 物理键由 `Metro` 上的属性读取
  （新旧键名双读，旧键名来自 1.0.x）。
- 配置与语言迁移走 `cubex-config` 的迁移框架（`update/MetroMigrations`、`DataFileUpdater`）。
- 语言：`LanguageManager` 是共享 `I18nService` 的薄封装。查找走 i18n 的语言链
  （配置语言 → `zh_CN` → `en_US` → 其余内置语言），磁盘文件缺的键由 jar 内同语言文件兜底；
  渲染仍交给 `MetroTextRenderer`（兼容语言文件里的 `&` 颜色码和 `{name}` 占位符）。

## 数据与持久化

| Store | 文件 | 说明 |
|---|---|---|
| `LineManager` | `lines.yml` | 线路、停靠顺序、票价规则、服务参数、路由点 |
| `StopManager` | `stops.yml` | 停靠区（`cubex-spatial` Octree 按世界索引）、换乘、标题 |
| `PortalManager` | `portals.yml` | 矿车传送门 |
| `TravelTimeEstimator` | `data/travel_times.yml` | schema 2，编码区间键、带权观测/先验、日保留与持续变化候选；同步访问、原子写盘 |
| `FareJournal` | `data/fare-journal.tsv` | 每次付款前强制持久化意图；不确定结果阻止该玩家重付；只追加，不自动重放 |

三个 store 都实现 `Reloadable` + `Terminable`，在 `enablePlugin()` 里直接 `bind(store)`：

- 修改只置 dirty；自动保存任务（`ScheduledTaskLifecycle`，每 1200 tick）把快照交给 `SaveCoordinator` 异步写（版本化快照 +
  临时文件原子替换，旧快照不会覆盖新快照）。
- `forceSaveSync()` 同步写；写盘最终失败时 `SaveCoordinator.saveNow` 抛出，store **保持 dirty**，
  `hasUnsavedChanges()` 据此报告。
- 关服时 `TerminableRegistry` 倒序关闭：先停运行时（列车、显示、地图、监听器），再依次 flush
  三个 store，然后 `SaveCoordinator.flushAll()` 等待剩余异步写，最后打印停用消息。

## 重载（`/rw reload`）

`Metro.reloadRailway()` 是一条命名的 `ReloadChain`（`ReloadFailurePolicy.ABORT`），返回
`ReloadReport`，命令层据此告诉服主失败在哪一段：

```
quiesce-services → flush-data → default-files → config-migrations → config
  → data-migrations* → lines* → stops* → portals*
  → rail-protection → language → travel-time → entity-models → map-integrations → line-services
```

带 `*` 的阶段用 `addIf` **以 flush 成功为门**：写盘失败时从磁盘重读会把只在内存里的修改覆盖掉，
所以写盘失败会中止重载并保持停运。任何一段抛错，后续阶段都不再执行。
旧旅程在配置/provider/拓扑重读前结束并结算，最后一段才重启服务；运行模式与 provider 均重新解析。

## 运行时

- **线路服务**：`LineServiceManager` 为每条启用服务的线路建一个 `LineService`，用一个全局心跳驱动。
  Bukkit/Paper 物理每 tick 更新，配置 heartbeat 只控制派车/维护频率；每次积分最多补 5 tick，
  连通轨道遍历消费分段几何，每辆车每次更新仅提交一次控制器运动命令。到站提交独立停车命令。
  Folia 的全局层/实体层区域所有权交接已由 RW-R01 完成并通过 32 轮实机矩阵，当前候选包支持 Folia 启动（`folia-supported: true`）；线程模型、历史阻塞项与
  分阶段验收见 [`folia-rw-r01-design.md`](folia-rw-r01-design.md)。工作树已落地第 1 阶段执行域
  （`runtime/ServiceRuntime` + `runtime/AsyncCartTransport`，Paper 仍走原同步路径）、第 2 阶段
  部分边界（`PlayerPositionCache` 需求快照、`TrainSpawner.requestSpawn*` 按目标站点 region 调度、
  `LineService` 回调回服务线程）与第 3 阶段部分边界（登车/下车/退出事件经
  `TrainInstance.runOnTrainThread` 投递列车线程，`ServiceBoarding.commitDeferred` 玩家线程捕获
  票价上下文后由列车线程扣款/登记）、第 4 阶段部分边界（模型按车辆/模型 region 调度，绳结在
  dummy entity 上更新；均使用列车线程观测）、第 5 阶段部分边界（Folia 关闭期 chunk ticket
  只清引用、portal 在目的地 region 规划并在各实体线程 `teleportAsync`）、第 6 阶段部分边界
  （Folia reload 走“异步 quiesce + global 线程执行同一 ReloadChain”，`/rw reload` 完成后回报；
  B4 的 `onDisable` 前 region 停机回收仍未解决）。首次隔离 Folia 26.1.2 生命周期 smoke 已通过
  （启用/命令/心跳/3 次异步 reload/正常停服、0 forbidden 线程日志），但 F1–F14 尚未验收，发布
  descriptor 仍为 `folia-supported: false`。
  `service.mode` 决定派车策略：
  - `local`（默认）：`LocalDispatchStrategy`，列车以 `VirtualTrainPool` 中的虚拟列车运行，
    只在有玩家需求的站点附近实体化（`SpawnMode` 决定实体化位置）；
  - `global`：`GlobalDispatchStrategy`，按发车间隔（headway）持续派出实体列车。
- **列车**：`TrainInstance` + `TrainConsist`（多节编组）+ `TrainNavigator`（站间导航、到站判定）。
  `BlockSectionManager` 做区间占用，防止同一区间进入两列车。
- **物理**：`TrainPhysicsEngine` 按线路 `TrainControlMode` 选择——`KINEMATIC`（领头车运动学
  控制 + 轨迹跟随车）、`REACTIVE`、`LEASHED`；打包默认配置是 Reactive，非法/缺失全局模式的代码回退是 Kinematic。
  初始编组轨迹与运行轨迹均按连通轨道几何构建，车距按弧长计算。
  TrainCarts 仅作为算法参考，无运行桥接或安装依赖。
- **显示**：`ScoreboardManager`（scoreboard-library）、`TrainDisplayController`（标题 / ActionBar）、
  `EntityModelController`（可选的实体外观）。
- **行程时间**：`TravelTimeEstimator` 按完整站间运行样本估计区间用时，供 ETA 与派车使用。
  schema 2 保存带权经验均值/方差和新工况候选，后验按先验强度加权；连续三次一致离群可触发重学。
  UTC 日期衰减不重复施加；旧 posterior 反推经验均值后迁移，旧文件保留 `.bak-2`。
  每段记录一次；退出、异常移位和 portal 中断样本。真实区间样本及实体列车已运行时间使用单调墙钟秒，
  低 TPS 不再固定按 tick/20 记录；物理积分、班次与停站调度仍用服务器 tick。
- **旅程恢复**：`JourneyStore` 在每个完成的物理心跳保存活跃收费旅程；外部付款前先保存关联操作 ID，
  成功后再推进已付游标。schema 1 的 `data/journeys.yml` 原子写盘；写盘失败停运，坏/未来文件不覆盖。
  关闭未付旅程及重启时与 `FareJournal` 对账，已付增量不再生成欠费，未知付款不重放；其余未付费用转人工核账。
- **交互**：Cloud 注解命令（`command.newcmd`，根命令 `/rw`），不可用时回退到 Bukkit 命令注册；
  GUI 基于 `cubex-gui`；监听器在 `lifecycle/ListenerRegistration` 统一注册。
- **集成**：Vault（经 `cubex-economy`，无 owner 线路的票款走 `economy.account`）、BlueMap /
  Dynmap / Squaremap、PlaceholderAPI。缺席时各自降级，不影响启用。

## 调度约定

`cubex-scheduler` 的 `CubexScheduler` 经 FoliaLib 适配 Paper/Bukkit 与 Folia；自 2026-10-18 起
所有生产调度调用点都走原生 API（见 `scheduler-convergence-2026-10-18.md`），剩余 `SchedulerUtil`
调用只有同步传送（Paper 语义与 `teleportAsync` 不同，保留）与 tick 兼容入口两类辅助能力。
2026-10-20 起 tick 入口复用插件级 `taskScheduler.currentTick/ensureTickCounter()`，不再经过
`LegacySchedulerAdapter`；旧 public 入口保留以免连带更改列车时序调用点。原生计数优先使用服务端
tick，缺席时由生命周期绑定的 global heartbeat 推进，取消后可重新启动且不清零。
详见 [`scheduler-tick-api-2026-10-20.md`](scheduler-tick-api-2026-10-20.md)。执行域仍为：

- global：插件级工作（自动保存协调、延迟地图刷新、线路服务心跳）；
- entity：读写玩家、矿车等实体；
- region：按位置读写世界 / 方块（生成矿车、传送门目的地、铁轨检查）；
- async：只做文件 I/O 或对已生成快照的序列化，不碰任何 Bukkit 世界状态。

聊天输入回调复用插件级 `CubexScheduler`，在玩家的 entity scheduler 执行。

原生 entity 调度在 Folia **与 Paper** 上都会在实体退役时跳过任务（或触发 retired 回调）；
需要"实体退役后仍必须执行"的清理请用 `runAtEntityLater(entity, task, retired, delay)` 的 retired 分支，
不要退回旧适配器。Folia 归属判断仍由 `ServiceRuntime` 负责，本批没有改变执行域。

## 质量门

- `.\gradlew.bat :Railway:build`：编译 + 单测 + shadowJar；
- `.\gradlew.bat :Railway:jarGate`：部署 jar 门禁（Kotlin relocate、共享模块 relocate、字节码版本）。
