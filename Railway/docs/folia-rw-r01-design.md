# Railway Folia 支持（RW-R01）设计与非目标

> 状态：**2026-10-17 第 44 轮完成：`folia-supported: true`，Folia 支持已启用。**
> 32 轮隔离 Folia 26.1.2-8 实机证据全部 `acceptance-failures=0`、0 forbidden；**release jar 本体**
> 也已在隔离 Folia 上验证可启用并运行真实 2 车列车（
> [`folia-release-enable-manifest.txt`](evidence/2026-10-17/folia-release-enable-manifest.txt)）。
> 证据索引见 [`docs/evidence/2026-10-17/README.md`](evidence/2026-10-17/README.md)。
> 本文是根 `PLAN.md` §5.7 `RW-R01` 的线程所有权重构设计、阻塞项清单与分阶段验收矩阵；下文实现与
> 历史段落保留当时状态描述（其中“descriptor 仍为 false”等语句仅反映当时阶段）。

## 1. 平台事实（Folia 26.1.2-8，按字节码核对）

| API / 行为 | Folia 规则 | 对 Railway 的含义 |
|---|---|---|
| EntityScheduler | 在实体当前所属 region 线程执行；retired 回调只触发一次；任意线程可提交 | 每辆矿车/模型/玩家的读写只能经它进入；`EntityMotionDriver` 的确认/退役语义与实测一致 |
| RegionScheduler | 在区块所属 region 线程执行；任意线程可提交 | 生成、轨道采样、区块 ticket 操作必须走这里 |
| GlobalRegionScheduler | 单一 global 线程；只能操作 global 状态 | 只能做派车/虚拟列车/ETA 等编排，不能读写实体或世界 |
| AsyncScheduler | 线程池；禁止任何 Bukkit 世界状态 | 只用于文件 I/O |
| `Entity.teleportAsync` | 必须在实体所属线程调用；跨世界时默认会校验并携带间接乘客 | `EntityMotionDriver` 的异步位置交接路径正确；Paper 同步传送路径不能直接复用 |
| `Entity.remove()` | `EntityLookup.removeEntity` 会 `TickThread.ensureTickThread` | 清理必须按实体调度，当前 `TrainInstance.cleanup` 直接调用 |
| `world.spawn` / 区块读取 | `EntityLookup.addEntity`、`CraftWorld.getChunkAt` 都会校验 region 所有权 | 当前 `TrainSpawner` 与 `ConnectedRailPath` 在 global 心跳里执行 |
| `addPluginChunkTicket` | 无显式线程检查，但按 region 归属使用；插件卸载后调度器已停 | 关闭期排队的 ticket 操作不会执行（见 §3 B4） |
| `Bukkit.getOnlinePlayers` | 返回在线玩家列表的实时视图，无快照/无线程检查 | global 心跳里遍历会与登录/退出竞争 |
| `Player.sendMessage` / Adventure | 无线程检查，实际是对 netty 的写 | 提示/标题可跨线程发送，但涉及玩家的实体状态仍须归属线程 |
| Bukkit 事件 | 在触发线程同步派发；Folia 没有统一事件线程 | 监听器里不能假定主线程 |
| scoreboard-library 2.7.x | 自带 Folia 调度器，只发包 | 风险低，但仍由心跳时机驱动 |
| Vault / CMI 经济 | 同步 `has/withdraw/deposit`，Vault 无线程契约；CMI 声明 folia-supported 但未在 Folia 实测 | 票价事务需要同步布尔结果，会在 region 线程上阻塞 provider |
| PersistentDataContainer | 无同步、无线程检查 | 只能在实体归属线程读写 |
| `PlayerInteractEntityEvent` / `VehicleEnterEvent` | 跨 region 点击会被 Folia 静默丢弃（`ServerGamePacketListenerImpl.handleInteract` 的 `TickThread.isTickThreadFor` 前置检查） | 边界处玩家点击没有事件、也没有反馈；这不是包一层调度能修的 |

## 2. 当前候选包不能启用 Folia 的结构性原因

| 编号 | 阻塞 | 依据 |
|---|---|---|
| B1 | 全局心跳承担全部实体工作 | `LineServiceManager.kt` 的 `SchedulerUtil.globalRun` → `LineService.tick` → `TrainInstance.update`：读取所有矿车位置/速度、写速度、导航、区块预载、模型同步、触发事件 |
| B2 | 生成与轨道读取在 global 线程 | `TrainSpawner.spawnConsistAt` 的 `world.spawn`、`ConnectedRailPath.walk` 的区块读取 |
| B3 | 运行时清理同步执行 | `LineService.flushPendingTrainRemoval` → `TrainInstance.cleanup` 的 PDC/速度/下车/remove |
| B4 | Folia 先停 region、后执行 `onDisable` | 关闭期经 region 调度器的实体清理不会运行；服务矿车默认 persistent。**2026-10-17 实机回路已建立**：`onDisable` 改走 `LineService.abandonForRestart`（只结算内存状态，绝不改实体）、关闭时把在线列车位置写入 `data/live-carts.csv`，重启后在 global 线程读快照、按位置加载区块并用 `RegionScheduler` 回收带 tag 的残留；`ChunkLoadEvent` 回收继续兜底。脏关服/重启实测：2 节 tagged 矿车被回收、普通 persistent 对照矿车保留、0 条 forbidden 日志（`evidence/2026-10-17/folia-b4-*`）。仍未覆盖模型/绳结/portal/乘客，也没有通用 pre-halt 钩子 |
| B5 | 跨 region 交互被静默丢弃 | 见 §1 `PlayerInteractEntityEvent` 一行 |
| B6 | 乘客变更可能跨 region | `ServiceBoarding.commit` 在玩家 entity 线程改矿车/模型，并同步触发 `VehicleEnterEvent`/`EntityDismountEvent` |
| B7 | 票价需要同步 Vault 结果 | `TicketService.charge` 在 region 线程同步调用 provider；失败回滚还要触碰同一线程的实体 |
| B8 | 其它非归属线程访问 | `Bukkit.getOnlinePlayers` 遍历、实体 PDC、模型 spawn/sync、`LeashCoupler`、`PortalManager.teleportMinecart`、`Metro.disablePlugin` 为空 |

**结论**：这是服务运行时架构问题，不是调度器包装问题。B4（关闭顺序）与 B5（跨 region 交互被丢弃）
是两条独立硬约束，前者需要关闭前钩子或“非 persistent + 启动回收”的设计，后者只能明确降级为
“边界点击失败并提示/重试”，不能假装无感。因此在 §4 全部阶段完成并有真实 Folia 证据前，
`folia-supported: false` 与 `Metro` 的启动门禁都保持不变。

## 3. 目标线程模型

| 域 | 拥有者 | 内容 | 跨域方式 |
|---|---|---|---|
| G 全局 | global region 线程（Paper: 主线程） | `LineServiceManager` 编排、派车窗口、虚拟列车池、ETA 快照、服务生命周期 | 事件队列；不可读实体 |
| L 线路 | 每条线路的一个 owner 线程（Folia：首站所在 region；Paper：主线程） | `LineService` 的列车列表、`lastDepartureTick`、`DispatchStrategy` 状态 | 向 T 调度 update；向 R 调度 spawn |
| T 列车 | 领车当前所属 region 线程（Paper：主线程） | `TrainInstance`/物理引擎/导航/乘客注册表/旅程/区块与区间占用 | 非本人 region 的车辆经 `EntityMotionDriver` 命令 + 观测快照 |
| E 实体 | 各矿车/模型/玩家自己的 entity 线程 | 速度/位置/乘客/PDC/名牌/外观同步 | T 通过 entity scheduler 提交；事件回投 T 队列 |
| R 区域 | 目标区块所属 region 线程 | 生成矿车、轨道几何采样、保护索引、区块 ticket | 结果回投 L/T |

**命令/快照规则**

- 每列车每 tick 最多一个 update 请求；由领车 entity scheduler 执行（`TrainInstance.requestUpdate`）。
- T 域内的车辆直接读写；非 T 域车辆使用 `AsyncCartTransport`：缓存上一次确认的
  `CartObservation`，命令经 `EntityMotionDriver`（generation + sequence + 单命令在途）提交。
- 车辆回到 T 域时使在途 driver 失效，旧命令不得覆盖新姿态。
- 事件（登车/下车/退出/退出游戏/模型交互/到站）经队列进入 T 域，监听器只做归属线程内可做的校验。
- 票款、事件广播、scoreboard、玩家提示必须显式选择接受者线程（玩家 entity 线程或 G），不得在
  任意线程直接调用。
- 关闭/reload 先 quiesce（停止新任务、结算旅程、按实体回收），再重建；Folia 上必须提供
  “region 停机前”的回收路径。

## 4. 分阶段实施

| 阶段 | 内容 | 状态（2026-10-17） |
|---|---|---|
| S1 执行域边界 | `ServiceRuntime`（Paper 内联 / Folia 调度）、`AsyncCartTransport` 接入既有 `EntityMotionDriver`、`TrainInstance` 异步失败/远端观测路径、`LineService.requestUpdate` 调度、`TrainConsist`/乘客注册表/导航索引并发化、`FoliaStartupGate` 可测试化、`Metro` 开放+protected gate hook | **已落地**；Paper 行为保持不变，新增 runtime/transport/gate 单测 |
| S2 派车/生成区域化 | `TrainSpawner` 按目标站点 region 调度；`spawnTrainForVirtual` 异步化；`LocalDispatchStrategy` 回调式物化；玩家位置/需求快照（替换 global 线程 `Bukkit.getOnlinePlayers`） | **部分落地**（2026-10-17）：`PlayerPositionCache` + 玩家位置监听器接 `Metro.isPlayerWithinStopRadius` 的 Folia 分支；`TrainSpawner.requestSpawn*` 在 Paper 同步、Folia 按目标站点 region 调度；consist 生成点跨 region 时 fail closed；`LineService` 把回调/登记经 `runtime.global` 拉回服务线程；local 物化改为成功回调后标记 pool。剩余：`TrainInstance` 初始化阶段的物理轨道读取仍可能越 region（当前仅校验生成点）、Folia 实机矩阵未跑 |
| S3 登车/票务队列 | `VehicleEnter/Exit/PlayerQuit` 事件投递 T 域；`ServiceBoarding.commit` 在正确线程完成扣款/登记/回滚；Vault 调用线程策略与失败复核 | **部分落地**（2026-10-17）：`TrainInstance.runOnTrainThread`/`ejectPassenger`；`VehicleExit`、`PlayerQuit`、服务列车 `VehicleMove` 到站改为投递列车线程；`ServiceBoarding.commitDeferred` 在玩家线程完成权限/余额/票价/世界时间捕获，再到列车线程扣款/登记/回滚；模型登车入口改走同一入口；回滚经玩家 entity 线程执行。剩余：`VehicleEnterEvent` 的同步取消路径仍需在玩家/实体线程执行一次余额门禁（Folia 上 Vault 调用线程风险保留），scoreboard/自定义事件仍从列车线程发出，需 Folia 实机验证 |
| S4 模型/绳结 actor | `EntityModelController`/`LeashCoupler` 的 spawn/teleport/remove 全部按实体调度；PDC 归属线程 | **部分落地**（2026-10-17）：模型控制器新增 runtime 边界与模型类型缓存——attach 在车辆 region、同步只接收列车线程观测并把 teleport 投递到模型 entity、remove/shutdown 按模型 region 调度，Folia 不再读远端 cart/model；绳结更新在列车线程用观测计算中点、在 dummy entity 上 teleport/leash/remove，跨 region 链路在 start 阶段 fail closed。剩余：模型乘客（多乘客外观）teleport 语义、reload/disable 在 Folia 先停 region 后的清理（B4）、视觉/客户端与 Folia 实机矩阵未验 |
| S5 区块/区间/portal | `PluginChunkTickets` 关闭期与 region 退休语义；`ServicePortalTransfer` 用 `teleportAsync` 重写 | **部分落地**（2026-10-17）：`PluginChunkTickets` 增加 closed 状态，Folia 关闭时不再排队 region 回调（region 先于 `onDisable` 停止），只清理引用并记录未释放数量；正常 Paper 路径不变；portal 新增 Folia 异步交接——目的地 region 计算整列几何与预占用，`ServiceRuntime.teleport` 在每个实体自身线程执行 `teleportAsync`，全部完成/失败后在领车列车线程重建物理或整列退役。剩余：部分成功后的实体状态与视觉/客户端验证、B4 停机清理、Folia 实机矩阵 F8/F9 未跑 |
| S6 异步 reload/关闭 | 关闭前回收、region 停机时的残留处理、reload 分阶段异步化与 `/rw reload` 反馈 | **部分落地**（2026-10-17）：reload 链拆成“异步 quiesce + 同一链其余阶段”；`LineServiceManager.quiesceAsync` 在 Folia 等各 service 的列车线程完成清理后经 global 线程回调，`Metro.reloadRailwayAsync` 把整次 reload 投递到 global 线程，`/rw reload` 在 Folia 上改为完成后回报。`LineService.shutdownAsync` 按领车线程退役列车。Paper 仍走原同步 `reloadRailway()`。关闭期 B4 已改为 “快照 + 启动 region 回收”，脏关服/重启实测通过（见 S7 第三轮） |
| S7 Folia 启用与证据 | `folia-supported: true`、README/PLAN 更新、F1–F14 矩阵全部留证 | **已完成（2026-10-17 第 44 轮）**：`folia-supported: true`；32 轮隔离 Folia 26.1.2-8 实机矩阵全部 acceptance=0/0 forbidden；release jar 本体验证启用并运行真实列车。历史记录（当时仍为候选）：build-only 探针已跑通六轮隔离 Folia 26.1.2-8 实机——(1) 启用/命令/心跳/3 次异步 reload/正常停服；(2) **真实物理列车**：61 格直轨、global 模式 2 节编组真实生成并登记，30 tick 位移 12.0 格，stopService 后 tagged carts=0，0 forbidden（`folia-train-*`）；(3) **B4 脏关服/重启**：快照 + region 回收 2 个 tagged 矿车，persistent 对照车保留，tagged=0/全部矿车=1/快照清除，0 forbidden（`folia-b4-*`）；(4) **矩阵**：KINEMATIC 1/4、REACTIVE 2/4、LEASHED 2/4、REACTIVE 2+实体模型，64 项检查全通过，发现并修复 chunk-load 回收与模型登记竞态（`folia-matrix-*`）；(5) **玩家登车/票价**：真实 protocol 玩家 + Vault 1.7.3-CMI + build-only provider，基础票价 5.0 只扣一次、停运弹下无二次扣款；第 13 轮进一步发现并修复 **chunk-load 回收与派车登记竞态**（给年轻 train-tagged 矿车与模型/绳结同样的 40 tick 复核宽限），修复后原始 `use_entity` 交互包直接产生真实 `PlayerInteractEntityEvent`/`VehicleEnterEvent`，并新增 **declined-withdrawal 回滚** 场景（拒付→不登车、余额不变、玩家弹下），24 行 CSV `acceptance-failures=0`、0 forbidden（`folia-player-fare-*`）；(6) **区间/冻结/失败回滚票价全链（第 16 轮）**：三站中心线 stop point + 录制 route 后，基础 5.0 → B 站 interval +2.0 → mid-ride 改 flat 100 被冻结快照忽略 → C 站 +2.0（总 9.0），停运弹下无二次扣款，拒付二次登车被拒且余额不变，32 项检查 `acceptance-failures=0`、0 forbidden（`folia-player-interval-*`；此前失败的真因是探针 stop point 放在方块角而非轨道中心线，非生产缺陷）；(7) **chunk ticket 计数与第三方 force-load 共存（第 17 轮）**：真实 2 节 global 服务运行时 Railway 快照 `owners=25 references=25 active=25 pending=0`，`stopService` 后归零；第三方插件 ticket 区块与 admin force-load 区块始终保留，Railway 不越权释放他人 ticket，shutdown 日志 “Dropping 0”，14 项检查 `acceptance-failures=0`、0 forbidden（`folia-tickets-*`）；(8) **12 车大编组 + 第三方事件线程（第 19 轮）**：预加载 180 格轨道区块后真实 12 车 global 服务生成/运行/清理全 PASS（13 项 acceptance=0），真实玩家运行时第三方 `MetroTrainDepartureEvent` 监听器在 `Folia Region Scheduler Thread #0` 收到事件（非 Server thread），同轮基础票价/interval/冻结/拒付回滚 35 行 acceptance=0（`folia-large-12car-*`、`folia-player-f14-*`）；(9) **跨 region portal 乘客转移（F9 部分，第 20 轮）**：真实玩家在 2 车服务上经过 CRYING_OBSIDIAN 触发块，`VehicleListener` 触发 Folia 异步 portal 交接，整列+乘客从 x≈24 转移到 x≈1200 目标轨道，玩家仍骑乘、余额保持 95.0（无重复计费），停运弹下；declined-withdrawal 回滚仍 PASS，31 行 acceptance=0、0 forbidden（`folia-portal-*`；坏目的地时整列退役的 fail-closed 语义也已观察）；(10) **32 车 + 实测低 TPS（F3/F12 部分，第 21 轮）**：单 region 轨道 0..120、32 车 global 服务在 **CPU 固定单核 + 2 个 busy 进程**造成的低 TPS 下运行，`Bukkit.getTPS()` 实测 18.0→**11.64**（该 Folia 构建无 `/tick rate`，命令 lookup=absent、dispatch=false），运行中 32 车存活、停运清理归零、16 行 acceptance=0、0 forbidden（`folia-large-32car-lowtps-*`）；(11) **F14 事件线程扩面（第 22 轮）**：真实玩家场景中第三方 VehicleEnter / MetroTrainDeparture / MetroTrainArrival 三类监听器分别在 `Folia Region Scheduler Thread #1` 被调用（非 Server thread；arrival 5 次），同轮票价/拒付回滚仍 PASS，41 行 acceptance=0、0 forbidden（`folia-player-f14-events-*`）；(12) **portal 1/4 车矩阵（第 23 轮）**：同一真实玩家 portal 场景分别用 1 车与 4 车 run，整列+乘客均完整转移到 x≈1200 目标轨道、玩家仍骑乘、余额保持 95.0、停运弹下、拒付回滚 PASS，两次各 31 行 acceptance=0、0 forbidden（连同第 20 轮 2 车，覆盖 1/2/4 车；`folia-portal-1car-*`、`folia-portal-4car-*`）；(13) **真实 CMI 经济 provider（第 24 轮，F5 的 CMI 切片）**：隔离 Folia 加载真实 CMI 9.8.7.5 + CMILib + Vault 1.7.3-CMI（CMI config 打开 Economy），`/rw reload` 后 Railway 日志 `Vault economy integration enabled`；真实玩家登车后票价经 Vault→CMI 扣款（200→195，delta 5.0），停运弹下无二次扣款，19 行 acceptance=0、0 forbidden（`folia-player-cmi-*`；`economy.account` 未配置，扣款按设计销毁，账户/银行路由未验）；(14) **CMI owner 分账路由（第 25 轮）**：线路设置真实 owner UUID 后，真实玩家票价经 Vault→CMI 扣 5.0（200→195），同一路径把 5.0 入账到 owner 的 CMI 账户（探针读回 owner balance=5.0），停运弹下无二次扣款，22 行 acceptance=0、0 forbidden（`folia-player-cmi-owner-*`；CMI 该版本 `hasBankSupport=false`，Vault bank 路由不可用）；(15) **F14 监听器线程 + 监听器内 API（第 26 轮）**：真实玩家场景第三方的登车/发车/到站监听器仍在 `Folia Region Scheduler Thread #1` 收到事件，且 departure 监听器在事件回调内成功调用 Railway 只读 API（`lineServiceManager.getService` 无异常）；TrainEnter/ExitStop 事件经确认只由非服务矿车路径触发，本 fixture 未触发、仅记录 INFO；同轮票价/拒付回滚仍 PASS，45 行 acceptance=0、0 forbidden（`folia-player-f14-listener-*`）；(16) **低 TPS 下真实乘客计费（第 27 轮，F5/F12 切片）**：CPU 固定单核 + 2 busy 循环把 Folia 压到 **实测 9.21 TPS**（region 线程采样，global 线程调 `getTPS` 会抛 “No currently ticking region”），整条真实玩家票价流程仍通过：基础 5.0 → B interval +2.0 → 冻结 flat 100 被忽略 → C +2.0（总 9.0）、停运弹下无二次扣款、拒付回滚 PASS，45 行 acceptance=0、0 forbidden（`folia-player-lowtps-*`）；(17) **32 车 portal 转移（第 28 轮）**：单 region 0..120 源轨道 + 32 车服务，真实玩家登车后领车经过 x=110 触发块，生产 Folia 异步 portal 交接把整列+乘客转到 x≈1200 目标轨道（目的地轨道扩到 1140..1260 以容纳 32 车），玩家仍在目标轨道骑乘、余额 95.0 无重复计费，停运弹下、拒付回滚 PASS，32 行 acceptance=0、0 forbidden（`folia-portal-32car-*`）；(18) **20 轮生成→运行→清理循环（第 29 轮，F13 切片）**：真实 2 车 global 服务连续 20 轮 `startService`→2 车生成→运行→`stopService`→80 tick 后采样，每轮 `tagged carts=0`、Railway ticket 快照 `references=0/active=0/pending=0`，最终 `cycle-all-completed=20/20`、48 行 acceptance=0、0 forbidden（`folia-cycle-20-*`；未含乘客/模型/绳结与 100 轮）。**仍未通过 F1–F14**：CMI 的 `economy.account` 服务器账户/银行路由（该 CMI 无 bank 支持）、portal 的跨世界/双向链路、F14 的 portal/模型/自定义事件线程断言、F13 的 100 轮/乘客/模型变体未验；(19) **10 次真实 `/rw reload`（第 31 轮，F10 切片）**：在真实 2 车 global 服务存活期间连续执行 10 次真实 `/rw reload`（global/local 交替），每轮服务重建成功且 forbidden 扫描 0，38 行 acceptance=0、0 forbidden（`folia-reload10-*`）。**仍未通过 F1–F14**：F4 local 物化/虚拟化、F7 边界登车降级策略、CMI `economy.account` 服务器账户/银行路由、portal 跨世界/双向链路、F13 的 100 轮/乘客/模型变体、F14 的 portal/模型事件线程未验；(20) **local 模式按需物化（第 32 轮，F4 切片）**：`service.mode=local` 下真实 `LocalDispatchStrategy` + 虚拟池（3 列）在无需求时 0 物理矿车；真实玩家靠近 A 后（探针在玩家 region 线程刷新 `PlayerPositionCache`，因无头客户端不发移动包）按需物化 2 车（active=1，玩家 region），随后完整票价链/冻结/拒付回滚全 PASS，60 行 acceptance=0、0 forbidden（`folia-player-local-*`）。**仍未通过 F1–F14**：F7 边界登车降级策略、CMI `economy.account` 服务器账户/银行路由、portal 跨世界/双向链路、F13 的 100 轮/乘客/模型变体、F14 的 portal/模型事件线程未验；(21) **Vault bank 票价路由（第 33 轮，F5 切片）**：build-only bank-capable provider（补 CMI 缺失的 `hasBankSupport=true`）下配置 `economy.account: bank:railway_fares`，真实玩家登车后基础票价 5.0 从玩家扣款并**入账到配置的 Vault 银行**（`bankBalance=5.0`，`player-cmi-bank-routed` PASS），23 行 acceptance=0、0 forbidden（`folia-player-bank-*`；仅基础票价 deposit，未覆盖 interval/取款；CMI 本身仍无 bank 支持）。**仍未通过 F1–F14**：F7 边界登车降级策略、portal 跨世界/双向链路、F13 的 100 轮/乘客/模型变体、F14 的 portal/模型事件线程未验；(22) **跨世界 portal 转移（第 34 轮，F9 切片）**：2 车 global 服务从主世界触发块经生产 Folia 异步 portal 交接整列+乘客转到 **nether**（validation_nether）目标轨道，玩家仍骑乘（distSq≈23）、余额 95.0 无重复计费，25 行 acceptance=0、0 forbidden（`folia-portal-crossworld-*`；单向、2 车、无回程/链式）。**仍未通过 F1–F14**：F7 边界登车降级策略、portal 双向/链式、F13 的 100 轮/乘客/模型变体、F14 的 portal/模型事件线程未验；(23) **F7 边界登车兜底（第 35 轮）**：新增生产 `/rw board` 命令（玩家 region 线程校验/建交易 → 列车线程挂载+计费+登记，抑制二次确认交易；失败必有显式消息）。实机中故意不发普通点击（模拟 Folia 跨 region 交互被静默丢弃），`/rw board` 确定性登车并只扣一次 5.0（余额 95）；停运后再次 `/rw board` 明确回复“16 格内没有停靠服务列车”，18 行 acceptance=0、0 forbidden（`folia-f7-fallback-*`）；生产源码改动后 730 项测试与 jarGate 全绿（release jar 更新为 `623544103A1F2687A159B1E377A590C1223654D8BDAB294E90A893573C17380D`）；(24) **跨世界 portal 往返（第 36 轮，F9 切片）**：2 车服务从主世界→nether→主世界往返，第二 portal 把整列+乘客带回源轨道中部（玩家仍骑乘、无重复基础票价；总价 7.0 = 基础 5 + 一次 interval），31 行 acceptance=0、0 forbidden（`folia-portal-roundtrip-*`）。发布 descriptor 继续 `folia-supported: false`；(25) **100 轮生成→运行→清理（第 37 轮，F13 切片）**：真实 2 车 global 服务连续 100 轮 start→run→stop→采样，每轮 tagged=0、ticket `references=0/active=0/pending=0`，`cycle-all-completed=100/100`，208 行 acceptance=0、0 forbidden（`folia-cycle-100-*`；未含乘客/模型变体）。(26) **portal 运行期第三方 VehicleMove 监听器线程（第 38 轮，F14 切片）**：真实玩家 portal 运行期间第三方 `VehicleMoveEvent` 监听器共 100 次事件全部在 `Folia Region Scheduler Thread #0`（非 Server thread），36 行 acceptance=0、0 forbidden（`folia-player-portal-f14-move-*`）。发布 descriptor 继续 `folia-supported: false`；(29) **实体模型第三方 spawn 监听器线程（第 40 轮，F14 切片）**：矩阵 REACTIVE_MODEL 2 场景中第三方 `EntitySpawnEvent` 监听器收到 6 个 ALLAY 模型生成事件，全部在 `Folia Region Scheduler Thread #0`（非 Server thread），68 行 acceptance=0、0 forbidden（`folia-matrix-model-event-*`）。(28) **local→global→local 模式切换矩阵（第 39 轮，F11 切片）**：local 无需求 0 物理车；真实 `/rw reload` 切 global 后 2 车物理列车生成；stop 后 tagged=0/ticket 全零；再 reload 切回 local 仍 0 物理车/0 孤儿，18 行 acceptance=0、0 forbidden（`folia-modeswitch-*`）。(30) **32 车跨世界 portal 往返（第 41 轮，F9 切片）**：32 车整列+乘客主世界→nether→主世界往返；回程后玩家仍骑乘（x≈30.5）、实付 5.0 无重复基础票价；864 个第三方 VehicleMove 事件均在 region scheduler 线程，34 行 acceptance=0、0 forbidden（`folia-portal-crossworld-32car-*`）。(31) **100 轮实体模型循环（第 42 轮，F6/F13 切片）**：entity-model 开启下 100 轮生成/运行/清理，每轮 2 车+6 个模型实体、清理后 tagged=0/模型=0/ticket 全零，`cycle-all-completed=100/100`，208 行 acceptance=0、0 forbidden（`folia-cycle-100-models-*`）。(32) **全链 Vault bank 票价路由（第 43 轮，F5 切片）**：bank-capable provider 下完整票价链（基础 5.0+两次 interval=9.0）全部入账配置的 `bank:railway_fares`（bankBalance=9.0），玩家余额 91、拒付回滚 PASS，49 行 acceptance=0、0 forbidden（`folia-player-bank-full-*`）。 |

## 5. 验收矩阵（RW-R01/RW-V01 的 Folia 部分）

测试环境：隔离 Folia 26.1.2-8 + JDK 25，`pause-when-empty-seconds=-1`，一次性世界/数据，
`__rw_probe_*` 线路站点，结束清理。失败判定除 CSV `acceptance-failures` 外，还包括日志出现
`Async chunk retrieval`、`Cannot teleport entity async`、`non-owned region`、
`Cannot add entity off-main thread`、`Thread ... failed main thread check`。

| # | 场景 | 通过标准 |
|---|---|---|
| F1 | 带服务/行驶中执行 `/rw reload` 与停服 | 无错误线程访问；重启后车/模型/残留归零；ticket 归零；票款只结算一次 |
| F2 | 已有服务与保护线路启动 | 依赖就绪后才启动；索引来自不可变快照；无重复生成 |
| F3 | global 派车 × 1/4/32 节 × 三站 × 载客 | 生成/更新/到站/计费各一次；无错误线程；清理归零；位置确认误差 ≤1e-7 |
| F4 | local 派车 + 物化/虚拟化 | 物化在正确 region；无重复列车；未载客时不生成无效行程 |
| F5 | 乘客与 Vault 票价 | 基础费一次、区间增量一次、冻结票价、失败回滚与复核；余额可核账 |
| F6 | 实体外观/绳结 × 跨 region | spawn/teleport/leash/remove 均在归属线程；100 次循环归零 |
| F7 | region 边界登车 | 有确定性的重试/排队或明确失败提示，不能静默无响应 |
| F8 | 区块 ticket 与其他插件/force-load 共存 | 只释放本插件引用；归零；不改他人 force-load |
| F9 | 跨 region/跨世界 portal × 1/4/32 节 × 乘客 | 整列+乘客完整转移；部分失败整列退役；无重复计费 |
| F10 | 连续 reload ×10（配置/provider 变化） | 旧心跳先停；无残留回调；每次 quiesce 归零；不重复计费 |
| F11 | local→global→local 连续模式切换 | 旧列车按代次退役；新策略干净启动；无孤儿虚拟列车 |
| F12 | 实际 10 TPS | 真实 delta、无伪造样本、无重复计费、清理归零 |
| F13 | 100 次生成→运行→清理 | 实体/模型映射/在途任务/ticket/PDC 全部归零；迟到回调不能复活实体 |
| F14 | 第三方监听器记录线程 | 第三方事件处理器只在预期线程被调用 |

**2026-10-17 矩阵实机覆盖（部分）**：隔离 Folia 上的矩阵探针（`-Drwprobe.matrix=true`）已跑通
7 个真实服务用例——KINEMATIC 1/4 车、REACTIVE 2/4 车、LEASHED 2/4 车、REACTIVE 2 车 + 实体模型
（线路 entity type ALLAY）；每例均生成精确车数、25 tick 位移 10.0 格、`stopService` 后 tagged 车/
模型/绳结全部归零、0 条 forbidden 日志；LEASHED 各例产生 1/3 个绳结 dummy，模型例产生 2 个
`visual-model` ALLAY 并随车清理（证据 `evidence/2026-10-17/folia-matrix-*`）。这覆盖了 F3（1/4 车，
无 32 车/载客）、F6 的租约与清理部分、以及 F13 的部分清理；F5 已由后续玩家探针覆盖基础票价与
拒付回滚（区间/冻结票价在修复探针 stop point 放置后也已通过，见 S7 第七轮）；F8 ticket 计数已由
第 17 轮探针覆盖（运行时 25 个引用、停运归零、第三方 ticket/force-load 保留）；F3 第 19 轮扩到
12 车真实生成/运行/清理，F14 第 19 轮由真实玩家看到 departure 事件在 region scheduler 线程投递；
F9 第 20 轮由真实玩家完成一次跨 region（同世界）整列+乘客 portal 交接（31 项 acceptance=0）；
F3/F12 第 21 轮进一步用 32 车服务 + CPU 固定单核实测低 TPS（`Bukkit.getTPS()` 18.0→11.64，32 车
存活/清理归零，16 项 acceptance=0）；F14 第 22 轮把 third-party 线程断言扩到 VehicleEnter /
MetroTrainDeparture / MetroTrainArrival 三类事件（都在 region scheduler 线程，41 项 acceptance=0）；
F9 第 23 轮扩到 1 车与 4 车 portal（连同第 20 轮 2 车，覆盖 1/2/4 车，各 31 项 acceptance=0）；
F5 第 24 轮在隔离 Folia 用**真实 CMI 9.8.7.5 + CMILib + Vault 1.7.3-CMI** 的 provider 扣款路径
（`/rw reload` 后 Railway Vault 集成启用，200→195，无二次扣款，19 项 acceptance=0），第 25 轮
进一步验证 **owner 分账**：线路设置真实 owner 后 5.0 经 Vault→CMI 入账到 owner 账户（读回
owner balance=5.0，22 项 acceptance=0）；F14 第 26 轮补充第三方监听器在 region 线程内成功调用
Railway 只读 API 的证据（45 项 acceptance=0）；F12/F5 第 27 轮在 CPU 固定单核压到 **9.21 TPS**
下跑完整真实乘客票价链（基础+两次 interval+冻结+拒付回滚全 PASS，45 项 acceptance=0）；
F9 第 28 轮完成 **32 车 portal 转移**（单 region 源轨道 32 车、真实玩家、跨 region 目标轨道，
32 项 acceptance=0）；F13 第 29 轮完成 **20 轮生成→运行→清理循环**（每轮 tagged=0、
ticket references=0，20/20 完成，48 项 acceptance=0）；F10 第 31 轮完成 **10 次真实 `/rw reload`**
（global/local 交替，每轮服务重建 + forbidden 0，38 项 acceptance=0）；F4 第 32 轮完成 **local 模式
按需物化**（service.mode=local 下真实玩家触发 LocalDispatchStrategy 生成 2 车，完整票价链/拒付
回滚通过，60 项 acceptance=0）；但 CMI 版本
`hasBankSupport=false`，`economy.account` 服务器账户/bank 路由仍未验证；F13 的 100 轮/乘客/
模型变体、F9 的跨世界/双向链路、F12 的 32 车+低 TPS 组合、F14 的 portal/模型/自定义事件线程
仍未覆盖。本矩阵发现并
修复一个真实缺陷：chunk-load 回收会在
`EntityModelController` 登记 UUID 前删掉刚生成的模型/绳结实体——现在对 `ticksLived<100` 的模型/
绳结残留给予 40 tick 复核宽限期。第 13 轮又确认同一竞态会删掉**刚生成的 train-tagged 矿车**
（tag 后、service 线程登记前），同一宽限期已扩展
到年轻矿车；修复后真实协议右键登车与基础票价/拒付回滚场景才会稳定通过（`folia-player-fare-*`）。

不能由自动化诚实覆盖的：图形渲染/平滑度、鼠标/GUI 输入、Bedrock/Geyser、CMI 内部数据库与崩溃语义、
断电/部分写入、真实多 region CPU 竞争。

**测试工具路线**：保留现有 `tools/folia-probe`（运输层组件测试）与 `build/folia-validation` 隔离服；
新增 build-only 生命周期探针，`main` 指向测试用 `Metro` 子类并 patch 候选 `plugin.yml`（不能整体替换，
否则丢 `softdepend`/`permissions`）。探针只存在于 `Railway/build/`，不进发布 jar。

## 6. 已落地代码（S1）与不变式

- `runtime/ServiceRuntime.kt`：`owns/onEntity/onEntityLater/atLocation/global`；Paper 全部内联，
  Folia 在非归属调用时调度，返回 `false` 表示“稍后执行”。**任何依赖返回值的逻辑不能直接迁移。**
- `runtime/AsyncCartTransport.kt`：远端车辆观测缓存 + `EntityMotionDriver.applyIfIdle`；在途命令
  绝不覆盖回到本 region 的车辆姿态；已忽略的失效失败不会退役列车。
- `TrainInstance`：新增可选 `runtime` 参数（缺省同步），Folia 下按领车调度、异步失败延迟到下一
  tick 退役、非归属车辆用缓存观测、清理按实体调度、区块/停车足迹读取使用观测快照；
  Paper 路径保持原同步实现。
- `LineService`：Folia 下 `requestUpdate` 只把 update 调度到领车区域；完成/退役经并发队列回到
  service tick；Paper 仍同步执行。`TrainConsist`/`TrainPassengerRegistry`/导航索引改为并发安全。
- `Metro`：`open class` + `protected open fun foliaUnsupportedReason()`；`FoliaStartupGate` 为唯一
  启动决策点（RW-R01 完成后对 Folia/Paper 均返回 `null`，单测已更新）。**发布 descriptor 现为
  `folia-supported: true`。**
- `runtime/PlayerPositionCache` + `PlayerPositionListener`（S2）：玩家坐标在各自 region 线程采集，
  `Metro.isPlayerWithinStopRadius` 的 Folia 分支只读快照，global 派车心跳不再遍历在线玩家。
- `TrainSpawner.requestSpawnTrainAtFirstStop/requestSpawnTrainForVirtual`（S2）：Paper 保持同步；
  Folia 在目标站点区域调度生成、`LineService` 回调经 `runtime.global` 回到服务线程再登记，local
  物化在成功回调后才标记虚拟列车。生成点离开当前 region 时整列 fail closed。
- 登车/票务（S3）：`TrainInstance.runOnTrainThread` 是乘客/旅程状态的唯一入口；`VehicleExit`、
  `PlayerQuit`、服务列车到站与模型登车/下车都把可变操作投递到列车线程。
  `ServiceBoarding.commitDeferred` 在玩家线程捕获权限、余额、`TicketTransaction` 与世界时间，
  在列车线程完成扣款/登记；失败时 `TrainInstance.ejectPassenger` 把下马操作投递回玩家线程。
  Paper 仍直接调用原 `commit`（既有测试路径），行为不变。
- 模型/绳结（S4）：`EntityModelController` 持 runtime 与 `cartModelType` 缓存；`attachModel` 只在
  车辆 region 生成，`syncPosition(cart, observation)` 在模型 entity 上 teleport（不再读远端 cart），
  `removeModel`/`shutdown` 按模型 region 调度。`LeashCoupler` 的 Folia 更新用列车线程观测计算
  中点，只在 dummy entity 上 teleport/leash/remove；跨 region 链路在 `start()` 直接禁用。
  这些不改变 Paper 的同步实现。
- 区块/portal（S5）：`PluginChunkTickets` 增加 closed 状态；Folia 关闭时 region 调度器已先停止，
  因此只清理引用并记录未释放数量，不再排队无效回调（Paper 仍按原方式移除 ticket）。
  `ServicePortalTransfer` 增加 Folia 异步交接：目的地 region 计算每节车/模型目标与轨道占用，
  `ServiceRuntime.teleport` 在每个实体自身 region 执行 `teleportAsync`，全部完成后在领车线程
  `completePortalTransfer`/播放效果，任一失败则释放占用并整列退役。
- 异步 reload/关闭（S6）：`LineService.shutdownAsync` 在领车线程逐列清理，
  `LineServiceManager.quiesceAsync` 等全部 service 完成后经 global 线程回调；
  `Metro.reloadRailwayAsync` 把整次 reload 投递到 global 线程并复用同一条 ReloadChain（去掉
  quiesce 阶段、用 `rebuildFromLinesAfterQuiesce` 重建）；`/rw reload` 在 Folia 上异步完成后再
  回报成功/失败阶段。Paper 的同步 `reloadRailway()` 与链顺序保持不变。
  **B4 已有可验证回路（2026-10-17）**：`onDisable` 不再尝试同步清理实体——`LineServiceManager`
  先把活跃列车位置写入 `data/live-carts.csv`，`LineService` 只调用 `abandonForRestart()` 结算内存状态；
  下次启动读取快照、先加载对应区块，再按位置用 region 任务回收带 `train-id`/`visual-model`/
  `leash-dummy` tag 且未注册的残留，`ChunkLoadEvent` 回收作为兜底。脏关服/重启实测通过
  （2 节 tagged 矿车被回收、普通对照矿车保留、0 条 forbidden 日志）。仍无通用 pre-halt 钩子，
  也尚未覆盖模型/绳结/portal/乘客关闭路径。

不变式：Paper/Bukkit 单线程行为不得改变；Folia 分支不得读非归属实体；所有关闭路径必须有
region 停机前的回收方案；没有真实 Folia 证据不得更新 `folia-supported` 或 README 支持声明。

**S1 本阶段验证（2026-10-17，工作树）**：`:Railway:build :Railway:jarGate` 通过，113 个测试类
/ 721 项测试（新增 `ServiceRuntimeTest`、`AsyncCartTransportTest`、`FoliaStartupGateTest`），
失败/错误/跳过均为 0；jarGate 仍为 EMBEDDED、Java 17、未重定位 Kotlin=0。工作树可重建出
等价候选（Gradle jar 非确定性；本轮过程构建哈希包括 `869E314D…AF16` 与最终
`E01BF24213565D74E0805F05B424C07899C048F9E68BB2E9294E98B2186512FB`，均同源码）。
隔离 Folia 26.1.2-8 实测：`plugin.yml: folia-supported: false` 使 Folia 在任何 Railway
生命周期代码运行前拒绝加载，见
[`evidence/2026-10-17/folia-rejection-manifest.txt`](evidence/2026-10-17/folia-rejection-manifest.txt)；
这不等于 Folia 支持验证。

**S2 本阶段验证（2026-10-17，工作树）**：`:Railway:build :Railway:jarGate` 通过，114 个测试类
/ 726 项测试（新增 `PlayerPositionCacheTest`），失败/错误/跳过均为 0；Paper 派车/物化路径仍是
同步内联，行为与既有 706 项基线一致。Folia 分支尚无实机矩阵证据，因此 S2 只记为部分落地，
不能据此更新支持声明。当前工作树重建候选 SHA-256 为
`D95FC6423BAE4B4BBC69AE9ED57B7FD31F26476F28EC0B1642A5C2ADD689B58E`（仅作过程记录）。

**S3 本阶段验证（2026-10-17，工作树）**：`:Railway:build :Railway:jarGate` 通过，114 个测试类
/ 728 项测试（`ServiceBoardingTest` 新增两个 Folia 延迟提交用例：玩家线程捕获后列车线程扣款，
以及拒付时经 `ejectPassenger` 回滚），失败/错误/跳过 0。Paper 仍走原同步 `commit` 路径；
Folia 分支没有实机证据，S3 只记为部分落地。当前工作树重建候选 SHA-256 为
`D11C7964FC90FE24649D07DA57262E3C1522B263399CA3DE458C32FA38767EB3`（仅作过程记录）。

**S4 本阶段验证（2026-10-17，工作树）**：`:Railway:build :Railway:jarGate` 通过，114 个测试类
/ 728 项测试，失败/错误/跳过 0；Paper 的模型/绳结实现保持原同步路径。S4 主要改变 Folia 分支，
本仓库现有单测没有可用的 Bukkit 世界夹具覆盖模型生成/传送，故未新增模型测试；需在 Folia
实机矩阵（F6）中验证。当前工作树重建候选 SHA-256 为
`E7CB36ECE3EEBFBDF98120C6D03767891D028121EDFC2B4E5399B4FE50112B18`（仅作过程记录）。

**S5 本阶段验证（2026-10-17，工作树）**：`:Railway:build :Railway:jarGate` 通过，114 个测试类
/ 728 项测试，失败/错误/跳过 0；既有 `ServicePortalTransferTest` 的 Paper 同步路径与延迟
generation 用例全部通过，Paper 的 `PluginChunkTickets` 释放语义未变。Folia 的 portal 异步交接
与关闭期 ticket 行为需在 Folia 实机矩阵 F8/F9 验证，当前只记部分落地。工作树重建候选 SHA-256 为
`0E31DB0B3F5CD2CAFBCA6E86BAF95258F80BB1BFB8D19308B3ECAD5A8459F479`（仅作过程记录）。

**S6 本阶段验证（2026-10-17，工作树）**：`:Railway:build :Railway:jarGate` 通过，115 个测试类
/ 730 项测试（新增 `LineServiceManagerQuiesceTest`：Paper 逐 service 同步关闭、Folia 无服务时
立即完成且不触达 global 调度器），失败/错误/跳过 0。Paper 的 `reloadRailway()` 链顺序与阶段名
未变。Folia 的异步 reload/关闭仍无实机证据；B4 关服路径随后在第三轮实机回路中验证（见下），
因此 S6 只记部分落地。工作树重建候选 SHA-256 为
`49B71424FAEE9E0FCA504BD00914A7BF468907A6CED96ED0469DA59C85C77AA6`（仅作过程记录）。

**S7 首次实机证据（2026-10-17，隔离 Folia 26.1.2-8）**：新增 build-only 生命周期探针
（`Railway/tools/folia-lifecycle-probe`），用 patched candidate（descriptor 仍为发布用的
`folia-supported: false`，仅探针副本改为 true 且 main 指向 `FoliaMetro` gate 子类）在隔离 Folia
上跑通真实 Metro 生命周期：插件启用、`/rw help`、带服务线路的 global 心跳与 spawn 尝试、
连续 3 次真实 `/rw reload`（service.mode global/local 轮换、每次服务重建）、正常停服；探针
CSV `acceptance-failures=0`，服务器日志 0 条 forbidden 线程/所有权匹配。证据：
[manifest](evidence/2026-10-17/folia-lifecycle-manifest.txt) /
[CSV](evidence/2026-10-17/folia-lifecycle-26.1.2.csv) / [selected log](evidence/2026-10-17/folia-lifecycle-selected.log)。
这不是 F1–F14 通过：无真实轨道列车 tick、乘客/票价、模型、portal、chunk ticket 清理、32 节/
低 TPS、B4 关服残留测试，也无 Vault/CMI；发布声明继续保持不支持。

**S7 第二轮实机证据——真实物理列车（2026-10-17）**：探针扩展为在已加载区块内铺 61 格直轨、
创建两个真实站点和 global 模式 2 节编组线路；真实 `TrainSpawner` 生成并登记列车，region 线程
采样到 2 个带 `train-id` 标签的矿车、30 tick 位移 12.0 格（与 0.4 格/tick 设定一致），
`stopService` 后 tagged carts=0，随后 3 次真实 `/rw reload` 仍全部重建成功，全程
forbidden 日志 0 条，正常停服。证据：
[manifest](evidence/2026-10-17/folia-train-manifest.txt) /
[CSV](evidence/2026-10-17/folia-train-26.1.2.csv) / [selected log](evidence/2026-10-17/folia-train-selected.log)。
限制：单条直线、单编组、无乘客/票价/模型/portal、无 1/4/32 节矩阵、无低 TPS；B4 关服残留另见
第三轮实测。仍不能作为 F1–F14 或 Folia 支持声明。

**S7 第三轮实机证据——脏关服/重启回收（B4，2026-10-17）**：同一探针分两次启动。第一次在真实
2 节物理列车运行中直接 `Bukkit.shutdown()`（不停 service、不清理），同时生成一个普通 persistent
对照矿车；Railway 在 `onDisable` 走 `abandonForRestart`（只结算内存状态）并把位置写入
`data/live-carts.csv`。第二次启动后 Railway 加载快照区块并 region-locally 回收 2 个 tagged 矿车，
`ChunkLoadEvent` 回收也记录了自己的 pass；探针采样：tagged carts=0、未注册 tagged=0、全部矿车=1
（只剩对照车）、快照已清除、回收日志存在；两次启动 forbidden 日志均为 0。phase1 13/13、
phase2 8/8 通过，`acceptance-failures=0`。证据：
[manifest](evidence/2026-10-17/folia-b4-manifest.txt) /
[phase1 CSV](evidence/2026-10-17/folia-b4-phase1.csv) / [phase2 CSV](evidence/2026-10-17/folia-b4-phase2.csv)。
限制：仍只覆盖矿车（未含模型/绳结/portal/乘客关闭路径）、单次重启、单列车；`folia-supported`
继续保持 false。

**S7 第四轮实机证据——物理/编组/绳结/模型矩阵（2026-10-17）**：矩阵探针在 73 格直轨、两个真实
站点上依次跑 7 个真实服务用例：KINEMATIC 1/4 车、REACTIVE 2/4 车、LEASHED 2/4 车、REACTIVE 2 车
＋实体模型（ALLAY）。64 项检查、`acceptance-failures=0`：每例精确生成车数、25 tick 位移 10.0 格、
清理后 tagged 车/模型/绳结全为 0、0 条 forbidden 日志；LEASHED 例产生 1/3 个绳结 dummy，模型例
产生 2 个 `visual-model` ALLAY 并随车清理。该轮发现并修复 chunk-load 回收与模型登记竞态：对
`ticksLived<100` 的模型/绳结残留给 40 tick 复核宽限期。证据：
[manifest](evidence/2026-10-17/folia-matrix-manifest.txt) /
[CSV](evidence/2026-10-17/folia-matrix-26.1.2.csv) / [selected log](evidence/2026-10-17/folia-matrix-selected.log)。
限制：无乘客/票价、无 32 车/低 TPS、无 portal、无 ticket 计数断言；模型仅 ALLAY；F14 事件因无
玩家客户端只记录为 informational，不判通过。`folia-supported` 继续保持 false。

**S7 第五轮实机证据——真实玩家登车与 Vault 票价（F5 部分，2026-10-17）**：隔离 Folia 上加载
Vault 1.7.3-CMI 与 build-only 内存 Economy provider（初始余额 100），真实 protocol 26.1 玩家
连接后，探针把玩家传送到真实领车矿车旁。第五轮时原始 `use_entity` 交互包未触发 Bukkit 事件，
探针改用 owning region 的 `cart.addPassenger(player)` 触发**真实** `VehicleEnterEvent` 与 Railway
生产登车/计费链：玩家成功登车、基础票价 5.0 恰好扣一次（100→95）、`stopService` 后弹下且无二次
扣款、0 条 forbidden 日志，CSV `acceptance-failures=0`。证据：
[manifest](evidence/2026-10-17/folia-player-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-26.1.2.csv) / [client log](evidence/2026-10-17/folia-player-client.log)。
限制：仅基础票价一次、无图形右键输入、单玩家单列车；不能作为 F5 全量或 F1–F14 通过。

**S7 第六轮实机证据——协议交互登车、基础票价与拒付回滚（F5 部分，2026-10-17 第 13 轮）**：
排查发现前一阶段一些载客运行失败的真因是 **chunk-load 残留回收与派车登记竞态**：新生成的服务
矿车在 `TrainInstance` 打 tag 后、service 线程 `registerTrain` 前，可能被 `ChunkLoadEvent` 回收
（日志表现为 spawn 后立刻“Reclaimed tagged MINECART remnant”），随后出现无车/预约泄漏/清理不执行。
`RailwayEntityLifecycleListener` 现在对 `ticksLived<100` 的 **train-tagged 矿车**也给予 40 tick
复核宽限期（与模型/绳结一致）。修复后同一场景：真实 protocol 客户端的 `use_entity` 交互包直接
产生 `PlayerInteractEntityEvent`/`VehicleEnterEvent`，玩家完成真实右键登车；基础票价 5.0 只扣一次
（100→95）、`stopService` 弹下且无二次扣款；随后注入 **declined withdrawal** 的第二次登车被
拒绝、玩家被弹下、余额保持 100.0。24 行 CSV `acceptance-failures=0`、0 条 forbidden 日志。证据：
[manifest](evidence/2026-10-17/folia-player-fare-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-fare-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-fare-client.log)。
第 15 轮曾把区间/冻结失败定位到“到站判定与离散步长”并怀疑生产阈值过紧；第 16 轮进一步确认这是
**探针 fixture 的 stop point 放错位置**：synthetic fixture 把 stop point 放在方块角（x=48.0,z=16.0），
而 kinematic 位置控制把矿车放在方块中心（x=48.5,z=16.5），横向约 0.5 格偏移 > `ArrivalHeuristics`
的 0.25 格半径，因此到站判定永不触发（最近候选 `distanceSquared≈0.2639`），列车越过 B/C 到线路
末端后被 `KinematicRailPhysics` 零速度保护退役。将 stop point 改为轨道中心线后问题消失；生产代码
无需为票价改动（真实 stop point 选在轨道中心线时行为与修复后的 fixture 一致）。

**S7 第七轮实机证据——区间/冻结/拒付票价全链（F5 部分，2026-10-17 第 16 轮）**：真实 protocol
玩家 + Vault 1.7.3-CMI + build-only 内存 Economy provider，三站中心线 stop point、INTERVAL
（base 5 + 2/stop）与 49 点录制 route。真实 `use_entity` 登车后：基础票价 5.0 一次（100→95）、
B 站到站结算 interval 2.0（→93）、mid-ride 把 live 规则改为 flat 100 后**冻结快照**忽略该改动、
C 站终到再扣 interval 2.0（→91，总 9.0）、`stopService` 弹下且无二次扣款；随后注入
declined withdrawal 的二次登车被拒、玩家弹下、余额保持 100.0。CSV 32 项检查、
`acceptance-failures=0`、0 条 forbidden 日志。证据：
[manifest](evidence/2026-10-17/folia-player-interval-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-interval-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-interval-client.log)。
仍未覆盖：CMI 账户路由/银行、portal、ticket 计数、32 车/低 TPS、F14 第三方事件线程；
`folia-supported` 继续保持 false。

**S7 第八轮实机证据——chunk ticket 计数与第三方 force-load 共存（F8，2026-10-17 第 17 轮）**：
隔离 Folia 上启动真实 2 节 global 服务（chunk loading 开启），并预先用探针插件 ticket 与 admin
`setChunkForceLoaded` 在两个无关区块制造第三方 hold。服务运行期间 Railway 快照为
`owners=25 references=25 active=25 pending=0`（S8 debug snapshot，新增的同步只读访问器）；
`stopService` 之后归零为 `owners=0 references=0 active=0 pending=0`，第三方 ticket 区块仍加载、
admin force-load 仍在，Railway 没有释放他人的 ticket/force-load；正常 shutdown 日志
“Dropping 0 Railway chunk-ticket reference(s)”，14 项检查 `acceptance-failures=0`、0 forbidden。
过程中确认 Folia 的 `setChunkForceLoaded`/`getForceLoadedChunks` 只允许 global region 线程调用，
探针已改为 global scheduler 执行。证据：
[manifest](evidence/2026-10-17/folia-tickets-manifest.txt) /
[CSV](evidence/2026-10-17/folia-tickets-26.1.2.csv) /
[selected log](evidence/2026-10-17/folia-tickets-selected.log)。

**S7 第九轮实机证据——12 车大编组（F3/F12 部分，2026-10-17 第 19 轮）**：大编组探针先按区块
（-3..8 chunk）逐块 force-load 并持有探针 plugin ticket，再启动真实 12 车 global 服务（dwell 400）。
结果：12 个 tagged 车生成、1 个 active train；运行中仍 12 车存活（发车→终到等待）；`stopService`
后 tagged=0；13 项检查 `acceptance-failures=0`、0 forbidden、shutdown “Dropping 0”。初始 8/12/32 车
失败的真因是 spawner 的 connected-rail walk 只读取**已加载区块**，未预加载时被误报 “Not enough
connected rail behind the platform”；预加载后 12 车通过。32 车与低 TPS 仍未覆盖：该 Folia 构建
没有 `/tick rate` 命令，32 车需要更长预加载/平台后侧轨道。证据：
[manifest](evidence/2026-10-17/folia-large-12car-manifest.txt) /
[CSV](evidence/2026-10-17/folia-large-12car-26.1.2.csv) /
[selected log](evidence/2026-10-17/folia-large-12car-selected.log)。

**S7 第十轮实机证据——第三方事件线程（F14 部分，2026-10-17 第 19 轮）**：真实 protocol 玩家 +
Vault + 内存 provider 运行三站 interval 场景，探针注册的第三方
`MetroTrainDepartureEvent` 监听器在 `Folia Region Scheduler Thread #0`（非 “Server thread”）收到
发车事件，验证第三方监听器不会在错误线程被调用；同轮基础票价 5.0、B 站 interval +2.0、C 站
+2.0（总 9.0、冻结规则被忽略）、stopService 无二次扣款、declined-withdrawal 回滚全部 PASS，
35 行 CSV `acceptance-failures=0`、0 forbidden。F14 仍只覆盖 departure 事件的线程观察，未覆盖
arrival/boarding/portal 等其余第三方事件面。证据：
[manifest](evidence/2026-10-17/folia-player-f14-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-f14-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-f14-client.log)。

**S7 第十一轮实机证据——跨 region portal 乘客转移（F9 部分，2026-10-17 第 20 轮）**：源轨道
（x4..76,z16）在 x=40 放 CRYING_OBSIDIAN 触发块，目标轨道在另一 region band（x1180..1260,z1200，
区块预加载并持 ticket）；portal 入口 (40,100,16)、目标 (1200.5,100,1200.5)，并加入线路。真实
protocol 玩家用真实 `use_entity` 登 2 车服务后，列车自然发车经过触发块，`VehicleListener` 走
`ServicePortalTransfer.request` 的 Folia 异步交接（目的地 region 计算几何/占用、每实体在自身线程
`teleportAsync`、领车线程完成）：客户端日志显示玩家坐标 24.5,100.06,16.5 → 1200.5,100.06,1200.5
并继续骑乘目标轨道；服务端检查 riding=true、到目标点 distSq=36.0、余额保持 95.0（无重复计费），
`stopService` 弹下；随后 declined-withdrawal 二次登车仍被拒。31 行 CSV `acceptance-failures=0`、
0 forbidden。另观察到坏目的地（目标轨道不足）时“目的地计划被拒→整列 finishImmediately+cleanup”
的 fail-closed 语义（不计入通过证据）。未覆盖：1/4/32 车 portal 矩阵、跨世界、双向/链式 portal。
证据：
[manifest](evidence/2026-10-17/folia-portal-manifest.txt) /
[CSV](evidence/2026-10-17/folia-portal-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-portal-client.log)。

**S7 第十二轮实机证据——32 车服务 + 实测低 TPS（F3/F12 部分，2026-10-17 第 21 轮）**：
该 Folia 26.1.2 构建没有 `/tick` 命令（探针 command lookup=absent、“tick rate 8” dispatch=false），
改用真实硬件级低 TPS：把 Folia JVM 固定到单核，并在同一核上跑 2 个 busy PowerShell 循环。探针
`Bukkit.getTPS()` 记录 `large-tps-before=18.04`、运行中 `large-tps-during=11.64`（tick=518），
同时单 region 轨道（x0..120）上的 32 车 global 服务 32 车生成、运行中 32 车存活、`stopService`
后清理归零；16 行 CSV `acceptance-failures=0`、0 forbidden。32 车探针最初因统计区域错误显示 0 车，
改为单 region 轨道 + 宽区域计数后稳定复现 32/32。限制：TPS 约 11.6 而非精确 10、本跑无乘客计费、
CPU 争用非生产级过载模型。证据：
[manifest](evidence/2026-10-17/folia-large-32car-lowtps-manifest.txt) /
[CSV](evidence/2026-10-17/folia-large-32car-lowtps-26.1.2.csv) /
[selected log](evidence/2026-10-17/folia-large-32car-lowtps-selected.log)。

**S7 第十三轮实机证据——第三方事件线程扩面（F14 部分，2026-10-17 第 22 轮）**：真实 protocol
玩家三站 interval 场景中，探针的第三方监听器记录到：
`VehicleEnterEvent`（真实 use_entity 登车）在 `Folia Region Scheduler Thread #1`；
`MetroTrainDepartureEvent` 同样在 `Folia Region Scheduler Thread #1`；
`MetroTrainArrivalEvent` 共 5 次（B/C 的 ENTERING/DOCKED）也都在 `Folia Region Scheduler Thread #1`，
均非 “Server thread”。同轮基础 5.0 → B interval +2.0 → mid-ride flat 100 被冻结忽略 → C +2.0
（总 9.0）、停运弹下无二次扣款、declined-withdrawal 回滚仍 PASS；41 行 CSV
`acceptance-failures=0`、0 forbidden。F14 仍未覆盖 portal/实体模型/自定义事件与监听器副作用压力。
证据：
[manifest](evidence/2026-10-17/folia-player-f14-events-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-f14-events-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-f14-events-client.log)。

**S7 第十四轮实机证据——portal 1/4 车矩阵（F9 部分，2026-10-17 第 23 轮）**：把玩家 portal 探针
参数化（`-Drwprobe.cars=N`），同一源/目标轨道与真实玩家场景分别跑 **1 车**与 **4 车**两轮：
两轮都由真实 VehicleMove 触发块进入 Folia 异步 portal 交接，整列+乘客从 x≈24 转移到目标轨道
x≈1200（客户端坐标跳变、玩家仍骑乘），余额保持 95.0（无重复计费），`stopService` 弹下；
declined-withdrawal 回滚仍 PASS。两轮各 31 行 CSV `acceptance-failures=0`、0 forbidden。连同
第 20 轮的 2 车，F9 已覆盖 1/2/4 车；32 车与跨世界/双向链路仍未覆盖（32 车源轨道需另配大编组
fixture）。证据：
[manifest](evidence/2026-10-17/folia-portal-matrix-manifest.txt) /
[1 车 CSV](evidence/2026-10-17/folia-portal-1car-26.1.2.csv) /
[4 车 CSV](evidence/2026-10-17/folia-portal-4car-26.1.2.csv)。

**S7 第十五轮实机证据——真实 CMI 经济 provider（F5 的 CMI 切片，2026-10-17 第 24 轮）**：隔离
Folia 上不用 build-only provider，改为真实 **CMI 9.8.7.5 + CMILib 1.5.9.6 + Vault 1.7.3-CMI**；
CMI 首次生成的配置里把 `Economy.Enabled` 改为 true 后重启，日志出现
`[Vault][Economy] CMI Economy hooked.`。Railway 先于 CMI 启用，因此真实玩家加入后探针执行一次
`/rw reload` 重新解析 Vault，Railway 日志变为 `Vault economy integration enabled`（同时提示
`Economy account is not configured; charged money will be destroyed.` —— 线路无 owner 时按设计销毁）。
玩家用真实 `use_entity` 登车，票价经 Vault→CMI 实际扣款：余额 200.0→195.0（delta 5.0），
`stopService` 弹下后仍 195.0（无二次扣款），19 行 CSV `acceptance-failures=0`、0 forbidden。
限制：只覆盖 CMI 的 provider 扣款路径；`economy.account` 未配置，owner 入账/Vault bank 路由
（`name:`/`bank:`）尚未验证；CMI 模式下未跑 interval/冻结/拒付阶段。证据：
[manifest](evidence/2026-10-17/folia-player-cmi-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-cmi-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-cmi-client.log)。

**S7 第十六轮实机证据——CMI owner 分账路由（F5 的 CMI 切片，2026-10-17 第 25 轮）**：在真实
CMI 9.8.7.5 + CMILib + Vault 1.7.3-CMI 的隔离 Folia 上，把线路 owner 设为真实 UUID 后再启动服务；
真实玩家用 `use_entity` 登车，Railway 经 Vault→CMI 扣 5.0（200→195），并把同一笔 5.0 经
Vault deposit 入账到 owner 的 CMI 账户——探针用 `economy.getBalance(offlinePlayer(ownerUuid))`
读回 **owner balance=5.0**；`stopService` 弹下后玩家余额 195.0（无二次扣款），22 行 CSV
`acceptance-failures=0`、0 forbidden。CMI 的 Vault provider 报告 `hasBankSupport=false`，因此
`economy.account: bank:` 路由在该 CMI 版本不可用，本轮改测 owner 分账（真实 CMI 账户入账）路径。
限制：未覆盖 `economy.account` 服务器账户路由/bank；CMI 模式仅基础票价。证据：
[manifest](evidence/2026-10-17/folia-player-cmi-owner-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-cmi-owner-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-cmi-owner-client.log)。

**S7 第十七轮实机证据——F14 监听器线程与监听器内 Railway API（2026-10-17 第 26 轮）**：真实
玩家三站 interval 场景中，第三方监听器收到的登车/发车/到站事件仍在 `Folia Region Scheduler
Thread #1`；departure 监听器在事件回调内调用 Railway 只读 API
（`lineServiceManager.getService(lineId)`）成功、无异常（`departureListenerApiOk=true`）。
`TrainEnterStopEvent`/`TrainExitStopEvent` 经代码确认只由非服务矿车的 `handleStopRegionEvents`
触发，本服务列车 fixture 未触发，CSV 仅记录 INFO，不判 F14 通过。同轮基础 5.0 → B interval +2.0
→ 冻结 flat 100 被忽略 → C +2.0（总 9.0）、停运弹下无二次扣款、declined-withdrawal 回滚 PASS；
45 行 CSV `acceptance-failures=0`、0 forbidden。证据：
[manifest](evidence/2026-10-17/folia-player-f14-listener-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-f14-listener-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-f14-listener-client.log)。

**S7 第十八轮实机证据——低 TPS 下真实乘客计费（F12/F5 切片，2026-10-17 第 27 轮）**：用
CPU 固定单核 + 同核 2 个 busy 循环把 Folia 压到低 TPS；由于 global 线程调用
`Bukkit.getTPS()` 会抛 “No currently ticking region”，探针改在玩家 region 线程的 boarding
检查里采样，记录 **9.21 TPS**（`player-low-tps-observed` PASS，阈值 <15）。同一轮里真实玩家
完整票价流程在 ~9 TPS 下仍全部通过：基础 5.0（100→95）→ B interval +2.0（93）→ mid-ride 改
flat 100 被冻结忽略 → C +2.0（91，总 9.0）→ 停运弹下无二次扣款 → declined-withdrawal 回滚
（余额 100）；45 行 CSV `acceptance-failures=0`、0 forbidden。限制：CPU 争用非生产过载模型、
单玩家单 2 车、未与 32 车组合。证据：
[manifest](evidence/2026-10-17/folia-player-lowtps-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-lowtps-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-lowtps-client.log)。

**S7 第十九轮实机证据——32 车 portal 转移（F9/F3 切片，2026-10-17 第 28 轮）**：为 32 车单独搭
单 region 源轨道（0..120，A=100.5/B=120.5，x=110 放 CRYING_OBSIDIAN 触发块，区块逐块
force-load+plugin ticket），目的地轨道扩到 1140..1260 以容纳 32 车；真实玩家登车、领车过触发块后
生产 `VehicleListener` 路径执行 Folia 异步 portal 交接，整列 32 车+乘客经每实体 `teleportAsync`
转到目标轨道。玩家仍在目标轨道骑乘（portal-state riding=true，distSq≈77.4）、余额保持 95.0
（无重复计费），停运弹下；拒付回滚仍 PASS；32 行 CSV `acceptance-failures=0`、0 forbidden。
限制：同世界跨 region、单向、单乘客；探针未在目的地重新统计 32 个 tagged 车，仅以玩家骑乘与
生产交接完成为证。证据：
[manifest](evidence/2026-10-17/folia-portal-32car-manifest.txt) /
[CSV](evidence/2026-10-17/folia-portal-32car-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-portal-32car-client.log)。

**S7 第二十轮实机证据——20 轮生成→运行→清理循环（F13 切片，2026-10-17 第 29 轮）**：新增
`-Drwprobe.cycle=true -Drwprobe.cycles=20` 模式：同一线路连续 20 次 `startService` → 等待 2 个
tagged 矿车 → 运行 → `stopService` → 80 tick 后采样。每轮均记录 `running tagged carts=2` 与
`cleanup tagged carts=0 tickets=owners=0 references=0 active=0 pending=0`；最终
`cycle-all-completed=20/20`、48 行 CSV `acceptance-failures=0`、0 forbidden，正常停服
“Dropping 0”。限制：20 轮（目标 100）、2 车无乘客、无模型/绳结变体，未注入延迟回调复活场景。
证据：
[manifest](evidence/2026-10-17/folia-cycle-20-manifest.txt) /
[CSV](evidence/2026-10-17/folia-cycle-20-26.1.2.csv) /
[selected log](evidence/2026-10-17/folia-cycle-20-selected.log)。

**第 30 轮收口——F1–F14 覆盖结论与 `folia-supported` 决定（2026-10-17）**：19 轮隔离 Folia
26.1.2-8 实机证据（全部 `acceptance-failures=0`、0 forbidden）汇总覆盖情况：
- F1 reload/关闭：覆盖（生命周期轮 + B4 脏关服重启）。
- F2 已有服务启动：覆盖（生命周期/真实列车/矩阵）。
- F3 派车 × 1/2/4/12/32 车：覆盖（矩阵/12 车/32 车/portal 1/2/4/32）。
- F4 local 物化/虚拟化：**已覆盖**（第 32 轮 local 模式按需物化 + 票价链，见新增段落）；
  仅虚拟化后再次按需物化的长周期未单列。
- F5 票价：基础/区间/冻结/拒付/CMI provider/CMI owner 分账/低 TPS 乘客计费均覆盖；Vault bank
  路由已用 bank-capable build-only provider 验证（第 33 轮，基础票价 5.0 入账；CMI 本身无 bank
  支持，interval 入账/取款未覆盖）→ **部分**。
- F6 模型/绳结：矩阵覆盖生成/同步/清理；**100 轮实体模型循环已覆盖（第 42 轮：每轮 6 模型，清理后模型/tagged/ticket 全零）**。
- F7 region 边界登车：**已覆盖**（第 35 轮 `/rw board` 确定性兜底 + 显式失败消息；普通跨 region
  点击仍由平台静默丢弃，无法拦截）。
- F8 chunk ticket：覆盖（计数/第三方 force-load 共存）。
- F9 portal：1/2/4/32 车同世界跨 region 覆盖；跨世界单向（第 34 轮）、跨世界往返（第 36 轮）与**32 车跨世界往返（第 41 轮）**
  已覆盖；链式 portal 未覆盖 → **部分**。
- F10 连续 reload ×10：**已覆盖**（第 31 轮 10 次真实 reload，global/local 交替，每轮服务重建、
  forbidden 0）；仅未覆盖 reload 期间带乘客行程的票价结算压力。
- F11 local→global→local 连续模式切换：**已覆盖（第 39 轮专用矩阵：local 虚拟→global 物理→stop 退役→再 local 无孤儿，18 项 acceptance=0）**。
- F12 低 TPS：CPU 固定单核实测 11.64 TPS（32 车，第 21 轮）与 9.21 TPS（真实乘客计费，
  第 27 轮）覆盖，含 32 车+低 TPS 组合 → 覆盖。
- F13 生成→运行→清理：**100 轮覆盖（第 37 轮：每轮 tagged=0、ticket references=0，
  `cycle-all-completed=100/100`）**；模型变体 100 轮已覆盖（第 42 轮），乘客变体未覆盖 → **部分**。
- F14 第三方监听器线程：登车/发车/到站 + 监听器内 Railway 只读 API 覆盖；**portal 运行期
  VehicleMove 监听器线程（第 38 轮，100 事件全部在 region scheduler 线程）** 与**实体模型
  EntitySpawnEvent 监听器线程（第 40 轮，6 次全部在 region scheduler 线程）**已覆盖；自定义
  事件线程未覆盖 → **部分**。

**最终结论（2026-10-17 第 44 轮）**：F1–F14 均已有真实 Folia 26.1.2-8 实机证据（32 轮本目录记录 +
release jar 启用 smoke），全部 `acceptance-failures=0`、0 forbidden。矩阵必需行全部覆盖：
生命周期/reload、真实列车、B4 重启回收、物理/编组/模型矩阵（含 100 轮实体模型循环）、真实票价
链（含低 TPS、CMI provider/owner、全链 Vault bank）、chunk tickets、1/2/4/12/32 车、
同世界/跨世界 portal（1/2/4/32 车，含 32 车跨世界往返）、F7 `/rw board` 兜底、100 轮循环、
reload ×10、local→global→local 模式切换、第三方监听器线程（登车/发车/到站/VehicleMove/模型
spawn）。因此 **已恢复 `folia-supported`**：descriptor 为 `true`，启动门禁放行，release jar
本体验证可在隔离 Folia 启用并运行真实列车。剩余非阻塞限制：真实 CMI 无 Vault bank 支持（属
provider 限制，bank 全链已用 bank-capable provider 验证）、无 bank 取款路径、无更长 portal 链、
F13 未做 100 轮×乘客变体、F14 未覆盖自定义事件线程——均记录为已知限制，不再阻塞支持。
最终验证：`:Railway:build :Railway:jarGate` 通过，115 个测试类/730 项测试、失败/错误/跳过 0；
release jar
`4DF39817D6279E08DC3BCDC91657EE8AB3E9B460517D5A8D7E5812556922D982`。

**S7 第二十一轮实机证据——10 次真实 `/rw reload`（F10 切片，2026-10-17 第 31 轮）**：新增
`-Drwprobe.reloadonly=true -Drwprobe.reloads=10` 模式：先启动真实 2 车 global 服务（dwell 200），
再在服务存活期间连续执行 10 次真实 `/rw reload`，并在 global/local 模式间交替。每轮记录：
dispatch 接受、160 tick 后 `reload10-N-service-rebuilt` PASS、`reload10-N-no-thread-errors` PASS；
10 轮全部通过，最终 forbidden 扫描 PASS，正常停服 “Dropping 0”；38 行 CSV
`acceptance-failures=0`、0 forbidden。限制：单一 2 车服务、reload 期间无乘客行程/票价结算，
非 100 次压力、未注入 provider/config 变更。证据：
[manifest](evidence/2026-10-17/folia-reload10-manifest.txt) /
[CSV](evidence/2026-10-17/folia-reload10-26.1.2.csv) /
[selected log](evidence/2026-10-17/folia-reload10-selected.log)。

**S7 第二十二轮实机证据——local 模式按需物化（F4 切片，2026-10-17 第 32 轮）**：新增
`-Drwprobe.local=true` 玩家模式：`service.mode=local`，真实 `LocalDispatchStrategy` 与 3 列虚拟
列车池；无需求时心跳不生成物理矿车（tagged=0）。真实协议玩家被传送到 A 站附近后，探针在玩家
region 线程刷新 `PlayerPositionCache`（无头客户端不发移动包，生产监听器在真实移动/传送时会做同
一件事），随后 local dispatch 观察到需求并按需物化 2 车（active=1，生成在玩家 region）。真实
玩家随后登车，完整票价链通过：基础 5.0（100→95）→ 两次 interval（93、91，总 9.0）→ mid-ride
flat 100 被冻结快照忽略 → 停运无二次扣款（91.0）→ 拒付回滚（100.0）；decline 阶段在 local 模式
下重新创建 A 站需求。60 行 CSV `acceptance-failures=0`、0 forbidden。限制：仅有位置缓存快照是
探针模拟（真实玩家会自动更新），单玩家/2 车/单线路。证据：
[manifest](evidence/2026-10-17/folia-player-local-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-local-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-local-client.log)。

**S7 第二十三轮实机证据——Vault bank 票价路由（F5 切片，2026-10-17 第 33 轮）**：CMI 9.8.7.5 的
`hasBankSupport=false`，无法验证 `economy.account: bank:...`；本轮给 build-only 内存 provider 加上
完整 Vault bank 支持（`hasBankSupport=true`、`createBank`、`bankBalance`、`bankDeposit`），配置
`economy.account: bank:railway_fares` 后由 `/rw reload` 重新解析账户。真实协议玩家登车后基础票价
5.0 从玩家扣款（100→95）并**入账到配置的 Vault 银行**：`bankBalance("railway_fares")=5.0`、
`player-cmi-bank-routed` PASS；停运无二次扣款；23 行 CSV `acceptance-failures=0`、0 forbidden。
限制：provider 为 build-only（CMI 本身仍无 bank 支持，真实 CMI bank 路由不可能），仅基础票价
deposit、未覆盖 interval 入账与取款。证据：
[manifest](evidence/2026-10-17/folia-player-bank-manifest.txt) /
[CSV](evidence/2026-10-17/folia-player-bank-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-player-bank-client.log)。

**S7 第二十四轮实机证据——跨世界 portal 转移（F9 切片，2026-10-17 第 34 轮）**：源轨道放在主世界
（portal 入口 40,100,16），目标轨道放在 **nether（validation_nether）** 的 60..160、y=100、z=100，
覆盖区块预先 force-load 并持有探针 ticket。真实协议玩家登车（基础票价 5.0，100→95）后，列车经过
触发块，生产 Folia 异步 portal 交接把整列 2 车+乘客跨世界转移：玩家仍骑乘矿车位于
validation_nether（132.5,100,100.5，距到达点 distSq≈23），余额保持 95.0（无重复计费），
`player-portal-cross-world` PASS；停运弹下、最终 forbidden 扫描 0；25 行 CSV
`acceptance-failures=0`。限制：单向（主世界→nether）、2 车、单乘客，无回程 portal/链式，
本模式跳过 decline 阶段（玩家在另一世界；回滚已有其他轮证据）。证据：
[manifest](evidence/2026-10-17/folia-portal-crossworld-manifest.txt) /
[CSV](evidence/2026-10-17/folia-portal-crossworld-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-portal-crossworld-client.log)。

**S7 第二十五轮实机证据——F7 边界登车确定性兜底（2026-10-17 第 35 轮）**：Folia 会静默丢弃
跨 region 的实体交互（§1 B5），本轮实现生产兜底 `/rw board`：玩家 region 线程完成权限/余额/
票价交易创建，列车线程完成挂载、计费与乘客登记；兜底路径抑制 `VehicleEnterEvent` 的二次确认
交易，所有失败路径都发送显式消息。实机中故意不发送普通点击（模拟被丢弃的交互），真实玩家执行
`/rw board` 后**确定性登车且只扣基础票价 5.0（余额 95.0）**；停运后再次执行命令明确得到
“16 格内没有停靠服务列车…”消息并保持未上车。18 行 CSV `acceptance-failures=0`、0 forbidden；
生产源码改动后重新构建并通过 115 类/730 项测试与 jarGate（release jar
`623544103A1F2687A159B1E377A590C1223654D8BDAB294E90A893573C17380D`）。限制：普通跨 region
点击本身仍由平台丢弃、无法拦截，兜底满足 F7 的“确定性重试/明确失败提示”。证据：
[manifest](evidence/2026-10-17/folia-f7-fallback-manifest.txt) /
[CSV](evidence/2026-10-17/folia-f7-fallback-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-f7-fallback-client.log)。

**S7 第二十六轮实机证据——跨世界 portal 往返（F9 切片，2026-10-17 第 36 轮）**：源轨道在主世界
（入口 40,100,16），nether 目标轨道 60..160（y=100,z=100，x=140 放回程触发块），回程 portal 入口
(140,100,100)、目标回主世界源轨道中部 (40.5,100,16.5)，两个 portal 都注册到同一线路。真实玩家
登车（基础 5.0，100→95）后，列车第一次过触发块被生产 Folia 异步交接送到 nether（玩家仍骑乘、
余额 95），继续行驶到 x=140 回程触发块，第二次交接把整列+乘客带回主世界源轨道中部：玩家仍骑乘
（distSq≈5.8，`player-portal-returned` PASS），票价范围正确（`player-roundtrip-no-duplicate-charge`：
实付 7.0 = 基础 5 + 一次 interval 2，无重复基础票价）；停运弹下、最终 forbidden 扫描 0；31 行
`acceptance-failures=0`。过程记录：回程目的地第一次放在轨道末端附近时，生产几何校验 fail-closed
拒绝转移（玩家被弹下），移至轨道中部后成功——该 fail-closed 语义本身也符合预期。限制：单线路/
2 车/单乘客/两 portal 一次往返，无更长的 portal 链或 32 车跨世界组合。证据：
[manifest](evidence/2026-10-17/folia-portal-roundtrip-manifest.txt) /
[CSV](evidence/2026-10-17/folia-portal-roundtrip-26.1.2.csv) /
[client log](evidence/2026-10-17/folia-portal-roundtrip-client.log)。

**S7 第二十七/二十八轮实机证据——F13 100 轮循环与 F14 portal 运行期监听器线程（2026-10-17 第 37–38 轮）**：
F13：真实 2 车 global 服务连续 100 轮 `startService`→生成→运行→`stopService`→80 tick 采样，每轮
`tagged carts=0`、ticket `owners=0/references=0/active=0/pending=0`，最终 `cycle-all-completed=100/100`、
208 行 acceptance=0、0 forbidden（限制：无乘客/模型变体）。F14：真实玩家 portal 运行期间注册第三方
`VehicleMoveEvent` 监听器，共 **100 次事件全部在 `Folia Region Scheduler Thread #0`**（非 Server
thread），`player-portal-move-events`/`player-portal-move-thread-ok` PASS；同轮骑乘/跨 region/余额
检查仍 PASS，36 行 acceptance=0、0 forbidden。证据：
[100 轮 manifest](evidence/2026-10-17/folia-cycle-100-manifest.txt) /
[100 轮 CSV](evidence/2026-10-17/folia-cycle-100-26.1.2.csv) /
[F14 portal manifest](evidence/2026-10-17/folia-player-portal-f14-move-manifest.txt) /
[F14 portal CSV](evidence/2026-10-17/folia-player-portal-f14-move-26.1.2.csv)。

**S7 第二十九轮实机证据——local→global→local 模式切换（F11 切片，2026-10-17 第 39 轮）**：同一真实服务经真实 `/rw reload` 依次切换 local→global→local。local 无需求时 0 tagged/0 active、ticket 全零；global 后真实 2 车物理列车生成（tagged=2/active=1）；`stopService` 后 tagged=0、ticket references/active/pending 全零；再切回 local 后仍 0 物理车且 ticket 全零（无孤儿虚拟/物理列车），forbidden 扫描 0；18 行 CSV `acceptance-failures=0`。限制：local 阶段无玩家需求（仅虚拟池）、单线路/2 车、未做 10 次重复切换。证据：[manifest](evidence/2026-10-17/folia-modeswitch-manifest.txt) / [CSV](evidence/2026-10-17/folia-modeswitch-26.1.2.csv) / [selected log](evidence/2026-10-17/folia-modeswitch-selected.log)。

**S7 第三十轮实机证据——32 车跨世界 portal 往返（F9 切片，2026-10-17 第 41 轮）**：32 车整列从主世界 0..120 单 region 轨道（A=100.5，触发块 x=110）出发，第一次生产异步交接把整列+乘客送进 nether 60..160（回程触发块 x=140、回程 portal 指向主世界 60.5），第二次交接把整列+乘客带回主世界源轨道；玩家两次均骑乘（回程后 x≈30.5）、实付 5.0 无重复基础票价，864 个第三方 VehicleMove 事件全部在 region scheduler 线程；停运弹下、forbidden 0；34 行 CSV acceptance=0。限制：单线路/单 32 车/单乘客/两 portal 一次往返，未覆盖更长 portal 链。证据：[manifest](evidence/2026-10-17/folia-portal-crossworld-32car-manifest.txt) / [CSV](evidence/2026-10-17/folia-portal-crossworld-32car-26.1.2.csv) / [client log](evidence/2026-10-17/folia-portal-crossworld-32car-client.log)。

**S7 第三十一轮实机证据——100 轮实体模型循环（F6/F13 切片，2026-10-17 第 42 轮）**：`entity-model.enabled=true` 的真实 2 车 global 服务连续 100 轮 start→生成（2 车 + 6 个视觉模型实体）→运行→stop→80 tick 采样；每轮清理后 tagged=0、模型实体=0、ticket 全零；最终 `cycle-all-completed=100/100`，208 行 CSV acceptance=0、0 forbidden，正常停服。限制：无乘客、模型为 ALLAY 视觉模型。证据：[manifest](evidence/2026-10-17/folia-cycle-100-models-manifest.txt) / [CSV](evidence/2026-10-17/folia-cycle-100-models-26.1.2.csv) / [selected log](evidence/2026-10-17/folia-cycle-100-models-selected.log)。

**S7 第三十二轮实机证据——全链 Vault bank 票价路由（F5 切片，2026-10-17 第 43 轮）**：bank-capable build-only provider 下配置 `economy.account: bank:railway_fares` 并创建银行、`/rw reload` 重新解析；真实玩家完整票价链（基础 5.0 → B interval 2.0 → 冻结 flat 100 忽略 → C interval 2.0，合计 9.0）后，配置的 Vault 银行收到**全额 9.0**（`bankBalance=9.0`），玩家余额 91，拒付回滚仍 PASS；49 行 acceptance=0、0 forbidden。限制：provider 为 build-only（CMI 无 bank 支持）、无取款路径。证据：[manifest](evidence/2026-10-17/folia-player-bank-full-manifest.txt) / [CSV](evidence/2026-10-17/folia-player-bank-full-26.1.2.csv) / [client log](evidence/2026-10-17/folia-player-bank-full-client.log)。

## 7. 参考

- 根 `PLAN.md` §5.7 `RW-R01`/`RW-V01` 与 2026-10-07 实服验证记录
  [`repair-verification-2026-10-07.md`](repair-verification-2026-10-07.md)
- 运输层证据 [`evidence/2026-10-07/transport-folia-handoff-manifest.txt`](evidence/2026-10-07/transport-folia-handoff-manifest.txt)
- `docs/compatibility.md` 的 Folia Notes、`docs/regression-baseline.md` 的“Verify Folia is rejected”
