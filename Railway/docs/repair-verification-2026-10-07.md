# Railway 修复候选包验证（2026-10-07）

对应根 `PLAN.md` §5.7，实施开始于 2026-10-06。当前是 Bukkit/Paper 修复候选包，已部署到用户指定测试服，未发布/推送；
不能据此宣称完整可用、达到 Metro 成熟度或支持 Folia。基线 HEAD 为 `5b7893c`，
验证覆盖工作区 `Railway/`、`modules/cubex-scheduler/`、根 `PLAN.md` 与 `MODULES.md` 的本轮变更，不包含其他插件工作区。

## 后续施工与当前包

当前朝向修复包为 `AD188CF7C1F958B52E18FFEA62472C1C930B2FC9B064082FFAF937CB0C415A76`，
完整 `:Railway:build :Railway:jarGate` 通过，110 个测试类 / 706 项，零失败/错误/跳过。
前一轮完整矩阵包 `C4DAD42…61A9` 的 702 项与运行证据仍按该哈希保存；下列“矩阵包”指该轮。
最新包运行结果单独记录，不把旧 CSV 改标为新包。
前一环线包 `8E717…9293`（704 项）的速度/轨型、完整进程恢复及旧环线证据见独立 manifest。
共享 scheduler 的实体所有权/retired 回归及 Contract test/jarGate 已通过。
下表与原三份 CSV 是首轮包的历史证据；后续实测按各自 manifest 记录包哈希，不混用。

- Paper 服务运动已从车辆观察值计划唯一命令，再按实际提交结果推进；轨道几何可在不可变区域快照上计算。
  新增实体驱动的单次确认/退役、拒绝重入/旧序号/关闭回调及跨区域/世界异步交接；Folia 主插件仍禁止启用。
- 保护索引按 chunk 所有权异步采样，完整采样后按代次原子发布；旧索引保留至成功，新单线路请求不会
  中止其他线路，关闭不会晚发布。三项区域索引测试及既有同步保护回归通过。
- 32 趟真实三站的 64 区间 ETA：八趟 0.2 格/tick 后估计约 8.15 秒，实测均值约 7.46 秒；
  改为 0.8 的 24 趟后约 2.64 秒，实测均值约 1.95 秒。每趟保存并新建估计器加载，包括待确认的新工况；
  重复到站不改变样本，零验收失败。该次测试包为 `A5AD417BE17674C3FC746C3C69AD18088D145DA3A32CC303276BD634785F5126`，
  [CSV](evidence/2026-10-07/eta-paper-26.1.2.csv) / [日志](evidence/2026-10-07/eta-paper-selected.log)。
  实服促成的修复：三次新工况清空旧观测前，以已学习的后验作为新先验中心，避免更快工况反而回到旧默认值。
- 真实 CMI 账户故障代理覆盖扣款 false、扣款前/后 throw、owner false/入账后 throw、退款 false/退款后 throw，
  核对余额和 durable 阶段；新建 TicketService/FareJournal 后重复操作无新 provider 写入，未知结果阻止新交易。
  注册/撤除最高优先级委托 provider 后，Railway 自动刷新并恢复 CMI。账户归零并移除。
  这是代理注入故障，不声称 CMI 自然发生故障，见 [CSV](evidence/2026-10-07/fare-faults-paper-26.1.2.csv)。
- 隔离 Paper 1.18.2-388 / Java 17.0.16 与 Paper 1.21.10-76 / Java 21.0.5 的同一当前包已通过：
  无 Vault/CubeXLib/TrainCarts，三模式 × 1/4/32 节各 80 tick，位移 32 格、载客保留、车距及清理通过；
  语义 NMS 能力缺席时检查 Bukkit 回退和跨世界乘客。无 Vault 的 handler introspection 缺类错误已修复并实测消失。
  [最低版本 CSV](evidence/2026-10-07/compatibility-paper-1.18.2.csv) / [1.21.10 CSV](evidence/2026-10-07/compatibility-paper-1.21.10.csv)。
  前一矩阵包的 1.21 隔离服初建 flat 世界因夹具未提供 layers 出现一次 world-generation 设置错误；最新包复测无该错误。
  不将该环境错误归因 Railway，也不从本记录推定 GUI/经济/实验矿车均已验收。
- 速度夹具在旧包 `24A5D4F69434AA9D3793F30A05A6CED1FF1F9A28A42C77BF5820A1ADDE39DBE5` 的 42 组中发现 12 组失败，
  Reactive/Leashed 高 cap 制动车距误差达 1.45 格，延迟 2/5 tick 更新会发散/退役，见
  [修复前 CSV](evidence/2026-10-07/speed-paper-before-fix.csv)。新增正式回归后修复：
  阻尼用同一完成帧的前/后车速度，位置反馈除以 delta，后车不能越过目标车距。
  环线包 `8E717…9293` 的 [48 组速度实测](evidence/2026-10-07/speed-paper-26.1.2.csv) 全部通过，最大车距误差 0.230030 格，
  停车误差与清理残留均为零；包括 1000 格直线的六组实际达到 8 格/tick 和延迟 2/5 tick 更新。
  延迟更新不是实际限 TPS；停车允许最后 0.25 格吸附，已分别检查位移和每 elapsed tick 的速度上限。
- 环线包 `8E717…9293` 的 [60 组轨型实测](evidence/2026-10-07/shapes-paper-26.1.2.csv) 通过：全部十种 Rail.Shape × 双向 × 三模式，
  单车低速每组一次更新，与独立几何预期核对。此证据不代替高速连续 S 弯、长编组压力或图形客户端验收。
- 矩阵包的 [Folia 运输层复测](evidence/2026-10-07/transport-folia-handoff-26.1.2.csv) 通过：
  三个实际区域线程、1/4/32 节各 40 次确认、跨区域及跨世界保留 Pig 乘客、原生 retired 单次回调、清理归零。
  合成测试 jar 只启动运输探针，未启用完整 Railway 主插件；不关闭 `RW-R01`。
- [多人共乘](evidence/2026-10-07/multi-player-paper-26.1.2.csv)：三名真实 ServerPlayer 共用 Happy Ghast，
  分别在 A/B 登车、B/C 退出，实际费用 5/8/5；途中改价不追改已冻结旅程，重复确认不收费，
  两名乘客随完整四节编组跨世界保留挂载和登记，资金/临时权限/模式/位置恢复，实体归零。
- [正式发车矩阵](evidence/2026-10-07/dispatch-paper-26.1.2.csv)：local/global × 三模式 × 1/4 节共 12 组，
  观察真实服务心跳、local 虚拟实体化/请求、正式 spawner 和登车监听器，不由观察器手动 update。
  每趟 231 tick、一次生成/231 次服务更新、总费 8、最大车距误差 0.195528 格，清理归零。
  双 owner plugin ticket 的错误/首次/最后释放实测保留其他插件 ticket 和服主 force-load。
- [实际 10 TPS](evidence/2026-10-07/journey-low-tps-paper-26.1.2.csv)：三模式 × 1/4 节三站每趟 187 tick、总费 8，
  单调墙钟区间约 7.5 秒、先验 10/强度 3 的单次后验约 9.37 秒；带客 10 格路程 reload 总费 7，重复 reload 不重付。
  原 target 20 TPS 已先 query 核对并在结束恢复，见 [日志](evidence/2026-10-07/dispatch-low-tps-paper-selected.log)。
- [异常退出恢复](evidence/2026-10-07/process-recovery.csv)：11 个 Java 17 子 JVM 使用成品的 JourneyStore/FareJournal，
  完成检查点/阶段落盘后 halt(73)，确认不运行 shutdown hook；新 JVM 保全确定欠费及未知付款，已付不重复生成欠费，
  第二次加载/恢复不追加记录。未终止 Minecraft 服务，也不涉及真实 provider 或模拟断电/部分写入。
- 最新环线修复包 [三模式真实四节两圈](evidence/2026-10-07/loop-paper-26.1.2.csv) 全部通过：
  正式 global 心跳及 spawner 驱动闭合矩形轨道的四个转角、三站，Kinematic 855 tick、Reactive/Leashed 904 tick；
  六次到站各只收一区间、总费 20，三个区间各两次完整样本、保存/新估计器加载一致，最大车距误差 0.219556 格，实体归零。
  首轮环线在西→北转角退役：车距行走用了领车切线，垂直后车轨道可能选反方向；另有零原生速度导致旧发车方向翻转。
  已修复两者并新增正式回归；保留 [初次失败](evidence/2026-10-07/loop-paper-initial.log) 和 [转角退出诊断](evidence/2026-10-07/loop-paper-before-fix.log)。
  诊断版探针在读取已清空编组位置时还有一次 NPE，不将其当作插件自身抛错；原故障仍是整列提前退役。
- 环线包 `8E717…9293` 的 [完整 Minecraft 启动恢复](evidence/2026-10-07/server-recovery-paper-26.1.2.csv)：另建隔离 Paper 26.1.2，
  仅安装 Railway 和恢复夹具，11 个合成付款阶段的检查点/意图落盘后直接 halt(73)，未运行 onDisable。
  首次重启由 Railway 自身 onEnable 恢复 11 条旅程，正确保全欠费/未知交易；第二次启动日志无重复恢复，
  journal 字节完全不变。两次随后正常停服，见 [日志](evidence/2026-10-07/server-recovery-paper-selected.log)。
  此夹具无 Vault，未覆盖真实 provider 调用内崩溃、断电或部分写入。

- 最新包 [三模式同轨反向双线路](evidence/2026-10-07/service-resources-paper-1.21.10.csv)：在隔离 Paper 1.21.10
  空世界使用两条未录制路线，正式生成器和心跳驱动四节编组；每组 380 tick、两次完整单程。
  前列占用期间 189 次反向生成均被拒绝，前列到终点并清理后反列可生成，全部矿车清理归零。
  这验证保守世界范围串行占用，不代替已录制精细区间的并行压力。
  实测促成第三处修复：尚未发车时无 navigator 方向，旧代码默认东向历史，西向四节在构造时退役。
  改为从领车与第一节后车的轨道几何推导方向；单车才回退 yaw。Bukkit 可能丢弃 spawn Location 的 yaw，
  四方向、零 yaw 和真实西向构造回归均通过。最初普通世界还生成了两辆 y15/y16 的自然废弃矿井矿车，
  不将其当作 Railway 泄漏；最终使用无结构空世界检查全实体，未删除自然实体来通过验收。
  中途隔离服产物更新留下了两个不同文件名的 Railway jar；混装尝试仅保留诊断，不作候选包验收。
  最终已撤除重复原始/重映射产物，唯一 `railway-0.4.0.jar` 核对哈希后重跑全部三组，通过日志无混装错误。

最新包及清理归属见 [manifest](evidence/2026-10-07/latest-paper-manifest.txt)。用户测试服于 18:30:12 正常停止，
临时 RuntimeProbe jar 已撤除；已安装候选包哈希一致，20 TPS 已核对，lines/stops 无 `__rw_` 数据，活跃旅程为空。
最新部署前原 jar/完整 Railway 数据保存在 `railway-validation-backups/20261007-cardinal-fix`；未发布或推送。

## 首轮完整包与自动化（历史记录）

| 项目 | 当前记录 |
|---|---|
| 最终命令 | PowerShell：`.\gradlew.bat :Railway:build :Railway:jarGate --console=plain` |
| 结果 | BUILD SUCCESSFUL；105 个测试类、680 项测试，失败/错误/跳过均为 0 |
| 部署包 | `Railway/build/libs/railway-0.4.0.jar`，不是 `Railway-0.4.0-plain.jar` |
| SHA-256 | `34B82FABDF5CD006D411B58F30BFC2EFFC28A02A9E8330F1893A7B0D47160329` |
| jarGate | EMBEDDED；自身字节码 major 61（Java 17）；未重定位 Kotlin=0、共享模块原包=0、反射实现=0 |
| 插件元数据 | `Railway` / `0.4.0` / `org.cubexmc.metro.Metro` / API `1.18` / `folia-supported: false`；无必需 CubeXLib/TrainCarts 依赖 |
| bStats | 成品 `Metro.BSTATS_PLUGIN_ID = 25825`，保持既有 Railway id |
| SQLite/原生库 | 未发现 sqlite、dll、so、dylib 条目；本插件不使用 SQLite，相关平台门禁不适用 |
| Adventure | 仅 `org/cubexmc/railway/libs/kyori/adventure/`（578 条）；原始 `net/kyori/adventure/`=0 |
| 废弃桥 | 成品 `TrainCartsBridge`=0，运行源码未保留连接调用 |

测试报告在 `Railway/build/reports/tests/test/index.html`；XML 在 `Railway/build/test-results/test/`。
该轮构建执行了测试与 shadowJar；后续源码及成品变化见上节，各份历史 CSV 保持原测试包归属。
Gradle 8.14.3 仍提示既有 Gradle 9 弃用项；旧 Java 测试有 unchecked 警告，不影响此次结果。

## 已补充的关键回归

| 场景 | 验证位置/结果 |
|---|---|
| 确认挂载前取消/失败、无权限、支付失败、重复确认 | `ServiceBoardingTest`：无提前收款/登记；成功一次 |
| owner 入账 false、入账/扣款 throw、退款 false/throw、重复交易 | `TicketServiceTest`：补偿失败/未知结果留待复核，禁止重复付款；退款成功也返回交易失败 |
| 付款/活跃旅程中途重启 | `FareJournalTest`、`JourneyStoreTest`：付款前后关联检查点、付款后保存前崩溃、稳定欠费 ID、未知结果不重放；provider 中途禁用和坏/未来检查点保全 |
| 距离、实际回环区间、冻结票价/时段、成功支付游标 | `JourneyFareTest` 与旧 `TrainMovementTask` 回归：只收累计未支付增量 |
| 贝叶斯更新/迁移/衰减 | `TravelTimeEstimatorTest`：非法数值、带点 ID、旧 posterior、`.bak-2`、UTC 衰减一次、零方差离群、持续三次改速跨重启学习、弱/交替离群隔离 |
| 坏/未来版本估计文件 | 非法 YAML、非数值 schema、缺失/错误 sections、残缺 schema 2 行均保留内存估计并阻止覆盖；复用共享原子 YAML 校验和同步写盘；成功 load 后才绑定自动保存 |
| 到站采样 | `TrainTravelSampleTest`：中间站/终点/闭环捕获原 from/to，一次采样；200 tick 实际耗时 20 秒按单调墙钟记录 20 秒 |
| 连通轨道 | `ConnectedRailPathTest`：曲线、坡道、断轨/平行轨不跳线、弧长最近片段选择、Kinematic 初始弯道历史不走车间弦线 |
| 真实引擎调用的时序/车距 | `TrainMotionIntegrationTest`：delta=2 位移 0.8，一次位置命令；重复 tick 不再写；外部 x=10 后 Reactive 从 10.4 续行；Reactive/Kinematic 两车连续 20 次更新保持 1.6±0.03 车距 |
| NMS/挂载失败 | `NmsMinecartAdapterTest`、`MountedEntityTeleportTest`：不按同签名猜测语义；false/throw 不作成功，仍逐个尝试恢复乘客 |
| 编组 portal | `ServicePortalTransferTest`：整列恢复、部分失败清理；配置 delay、清理代次取消旧回调、效果异常独立处理 |
| 区间/ticket 归属 | `BlockSectionOwnershipTest`、`PluginChunkTicketsTest`：不同线路冲突、只允许 owner 释放、世界区分/同 UUID 包装、最后引用才移除，不修改 force-loaded 状态 |
| 清理异常 | 一辆车 remove 抛错仍清理其余车，重复 cleanup 不重做；每车异常隔离，不中断其他列车更新 |
| 文案/迁移 | 7 种语言的服务 GUI 键；lang v2→v3 只合并缺失默认键；修改班距不再静默启用线路 |

上述自动化使用模拟对象；真实服务器证据另见下节，不能据此证明客户端平滑或 Folia 区域线程。

## 指定 Paper 测试服

目录为 `C:\Users\Angus\Desktop\MC server\test server 26.1.2`；Paper `26.1.2-53-main@39a1aa5`，Java `25.0.2+10-69`，Vault `1.7.3-CMI`，CMI `9.8.7.5` 的 `CMIEconomy` provider。Metro 未启用，没有 TrainCarts、Geyser/floodgate 或地图 provider。其他既有插件保持安装。原 jar 与完整 Railway 数据备份在该服 `railway-validation-backups\20261007-121002`。

测试开始前服已停止；未修改 EULA、offline-mode、端口或经济配置。启动命令为 `jdk-25.0.2\bin\java.exe -Xmx2048M -Xms512M --add-modules=jdk.incubator.vector -jar paper-26.1.2-53.jar --nogui`。探针源码与步骤见 [runtime-probe](../tools/runtime-probe/README.md)，不进入发布包。

首轮包复测于 2026-10-07 完成，原三份 CSV 均为零失败；该轮结束已正常停服并撤除探针。
随后为本页上节的新修复重新部署当前候选包和探针，继续单独记录实测。候选 Railway jar、探针世界、专用数据与初始备份保留供复核。
原线路/站点文件没有写入临时 `__rw_probe_*` 条目，首轮已结算活跃旅程文件为空。平台与 Railway 选摘日志见 [证据目录](evidence/2026-10-07/README.md)。

| 实服场景 | 结果/边界 |
|---|---|
| NMS | 实际 CraftMinecart handle 的位置能力成功，目标位置核对成功 |
| 直线 | 三模式 × 1/4/32 节 × 0.8/1.6/3.0，共 27 组；各 100 tick、0.4 格/tick，通过 |
| 弯坡 | 三模式各 4 节、300 tick；两转角及连续上坡/坡顶/下坡；Kinematic 最大弧长车距误差约 `4.0e-14` 格，Reactive/Leashed 为 `0.218045` 格，低于 0.35 格门限 |
| 原生领车 | Kinematic 直线 100 tick、弯坡 300 tick；最大投影弧长车距误差约 `3.7e-14` 格；不代表客户端视觉误差 |
| CMI | 新三账户核对 owner 入账 7、重复操作不再收款、系统 UUID 入账 5；结束后新账户归零并移除 |
| 清理 | 100 次 4 节 Leashed 矿车/Kinematic Happy Ghast 循环，延迟回调后实体数 0 |
| 跨世界 | 1/4/32 节 × 矿车/Happy Ghast；真实僵尸乘客挂载树恢复，全部车/模型到目的世界，清理后两世界实体归零 |
| 连接玩家 | 随机 Java 协议客户端真实登录；矿车和 Happy Ghast：权限拒绝不收费、基础费一次、重复确认不收费、区间增量、跨世界保持挂载且不另收费、下车即时清理；测试资金与余额恢复 |
| 三站载客 | 三种模式 × 1/4 节，各 187 tick；中间站和终点自动停靠，基础费 2 + 两区间各 3 = 总计 8；重复到站不另收费；最大车距误差 0.240216 格，Railway 实体清理归零 |
| 实际 ETA | 完整乘客两区间均产生样本；先验 10 秒按强度 3 更新为约 8.437 秒，保存/重新加载一致。这是一次观测后的后验，不是已完成多轮收敛 |
| 带乘客 reload | 真实服务心跳更新 4 节行驶列车，10 格路程按 2 + 0.5×10 = 7 结算；重复 reload 不重复扣款，挂载、车 UUID 索引与已结算旅程检查点清除 |

物理 [CSV](evidence/2026-10-07/physics-paper-26.1.2.csv)、玩家 [CSV](evidence/2026-10-07/player-paper-26.1.2.csv) 和三站/reload [CSV](evidence/2026-10-07/journey-paper-26.1.2.csv) 均以 `acceptance-failures=0` 结束。物理矩阵直接驱动引擎；三站通过 `TrainInstance.update` 驱动导航/到站/结算，reload 使用真实服务心跳；没有覆盖 local/global 的请求/发车策略和完整 GUI 操作。

连接玩家为 minecraft-protocol 26.1 协议在 Paper 26.1.2 上的真实 ServerPlayer；夹具临时用 Creative 避免无图形客户端闲置死亡，完成恢复模式/位置/余额。外观点击由测试事件触发、重复确认调用共享入口，没有图形渲染；不证明鼠标交互、视觉平滑或 Bedrock 同步。三站世界的新加载地形有自然动物、掉落物和落沙，清理列统计所有矿车、Happy Ghast 与 Railway 标记实体；不将自然地形实体当作列车残留。完整物理矩阵单独保留全实体检查。

实服发现两处问题并补了回归：Reactive/Leashed 转弯时跨轨道切向量投影误判零速度，车距误差曾达 1.5075 格，改为弧长速度与整编组最低限速后为 0.218045 格；原生领车弯道位置偏离轨道折线，旧代码误判外部移位，现投影观察位置后更新历史/旅程，并取消原生领车时序错位的车距减速。完整构建和上述实服复测通过。

## 迁移与操作边界

- jar 版本保持 0.4.0；CHANGELOG 的 1.1.x 是导入的开发历史。安装/回退前停服并备份完整数据目录与原 jar。
- `travel_times.yml` 写为 schema 2；旧原始 ID/旧 posterior 读取成功后保留 `travel_times.yml.bak-2`，带点 ID 改用 Base64URL 键。
- `decay-per-day` 保持原有每日保留比例：0.05 是次日保留 5%，不是衰减 5%。实际区间样本/已运行时间用单调墙钟秒；调度/停站/物理仍用 tick。
- `data/fare-journal.tsv` 是 append-only 意图/阶段日志；`data/journeys.yml` 原子保存活跃旅程，每个完成心跳刷新，关键付款前后强制关联操作 ID/游标。崩溃窗口为当前尚未完成持久化的心跳；重启保全确定未付，已付/未知不自动重放。备份/回退同时保留两文件，见 [核账说明](fare-reconciliation.md)。
- 未录制可靠 route 时保守占用同世界铁路网络，生成阶段也先申请该范围；不要把这种限制写成精细并行防撞。
- 服务编组 portal 应用配置 delay/effects，清理取消旧代次；跨世界前释放原线路/旧区块资源，目的轨道预占用；部分失败整列退役。

## 未执行与后续验收

已使用用户指定 Paper 测试服、真实 CMI provider 与无图形 Java 协议客户端，未触及生产服、推送或发布。以下仍保持开放：
用户已确认暂时没有图形 Java/Bedrock 客户端及地图 provider，这些验收保留未执行。

> **后续记录**：本文件之后的相关进展见
> [2026-10-17 Paper 实服验证](verification-2026-10-17.md)（RW-R05 连续模式切换 / RW-R07 精细
> 录制区间并行）与 [Folia RW-R01 设计](folia-rw-r01-design.md)（阶段 1 执行域边界，Folia 仍不支持）。
> 两份新记录绑定各自的候选包哈希，不能把结论回填到本文件的 2026-10-07 包。

- `RW-R01`：区域轨道快照、实体命令确认/退役和保护索引已实现，运输层多区域实测通过；完整服务/票务/模型 actor、异步 reload/停服仍待接入，当前禁止 Folia 主插件启动。
- `RW-R04`/`RW-R05`：真实经济 provider 调用内崩溃与连续模式切换仍待验；多人独立冻结旅程、provider 注册/替换/撤除、七种注入失败、实际 10 TPS 带客 reload、11 个异常退出子 JVM 和完整 Minecraft 自身启动恢复已通过。
- `RW-R06`/`RW-R07`：Bedrock 跨世界、站台/录制区间精细并行完整占用实测仍待验；实体乘客编组、两名真实共乘玩家跨世界、多 owner 与其他插件/force-load ticket 保留、三模式同轨反向双线路保守串行已通过。
- `RW-P01`–`RW-P05`：高速连续 S 弯、实验矿车世界、长编组视觉与稳定性能压力仍待验；十种单车低速轨型、48 组速度/制动/跳 tick、实际 10 TPS 载客、1.18.2 回退/1.21.10 原生位置、Paper 原生领车、100 次清理和四节两圈全转角已通过。
- `RW-R08`：32 趟真实站间 ETA 收敛/改速重学/逐趟数据重建、环线六次采样/重复到站和实际 10 TPS 墙钟样本已通过；图形 ETA 与异常/离线/portal 组合显示仍待验。
- `RW-D01`/`RW-V01`：真人 GUI/Bedrock、地图 provider、完整 Folia 服务与 CI；最低 Java 17/1.18.2、Paper 1.21.10 基础运输兼容已通过，不能推定这些平台的所有玩法路径已验。

执行入口：[运行回归](regression-baseline.md)、[发布检查](release-checklist.md)、根 `PLAN.md` §5.7。
未覆盖的高速/长编组/外观/Bedrock 路径仍为待验收候选功能；Folia 明确不支持。
