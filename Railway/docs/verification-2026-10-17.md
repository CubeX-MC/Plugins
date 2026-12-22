# Railway 候选包 Paper 实服验证（2026-10-17）：RW-R07 精细区间并行 / RW-R05 连续模式切换

本记录补充 2026-10-07 记录中仍开放的两项 Paper 实服证据：

- `RW-R07` 剩余项：**有完整录制 route 时的精细区间并行**（逐方块 `track:<world>:x,y,z` 键、owner 归属、无 route 回退串行化、两列四节编组真实并行的冲突与放行）。
- `RW-R05` 剩余项：**连续 local↔global 与 kinematic/reactive/leashed 模式切换、重复 reload**（带/不带已连接乘客；旧列车/区间/区块 ticket/实体归零、重载后正常派车、已结算票款不重复）。

## 结论

两项均有可复核的实服证据，全部探针场景通过：

- `section-parallel-paper-26.1.2.csv`：17 行，`acceptance-failures=0`（12 项直接 API 校验 + 3 项真实心跳场景 + 清理）。
- `mode-reload-paper-26.1.2.csv`：11 行，`acceptance-failures=0`（6 次真实 `Metro.reloadRailway()`，其中 2 次在载客行驶中重载）。
- 未发现这两项范围内的 Railway 源码缺陷。探针本身在早期运行中发现并修正了若干测试代码缺陷（见 §5），不记为候选包失败。

### 被测包边界（重要）

| 项目 | 值 |
|---|---|
| 被测候选包 | `Railway/build/verification-2026-10-17/railway-0.4.0.jar` |
| SHA-256 | `A75E631B48E9F6DDD1867C064532C1D9163B4A772597F4DA3D693BCB96BA0736` |
| 来源 | 2026-10-17 12:59:33 的 `Railway/build/libs/railway-0.4.0.jar`，13:12 冻结复制 |
| 探针 jar | `Railway/build/runtime-probe.jar`，SHA-256 `26995CB1306EF55A23100FA17F94243DF36DDB0A753E11E334A7ABCE5BF323FC`，用测试服 `jdk-25.0.2` javac 对冻结包编译 |
| 构建结果 | 按 Lead 交接：110 测试类 / 706 项全绿；`:Railway:build :Railway:jarGate` 通过。本轮**未运行任何 Gradle 任务**（Lead 并行改源码） |

Lead 在本轮验证之后又重建了候选包（`build/libs/railway-0.4.0.jar` 13:28:42，SHA-256
`869E314D…AF16`；同目录 Folia 门禁记录引用的是另一个 `F01D736F…` 包）。本记录只绑定
`A75E631B…`，不能外推到这些后续构建；需要时应在对应包上重跑同一探针。

## 方法

### 新增探针

`Railway/tools/runtime-probe/` 扩展（测试夹具，不进入发布 jar）：

- `FineSectionProbe` / 命令 `rwprobesections`：一次性 void 世界 `railway_probe_ror7_20261017`；
  3 条实际直轨（z=0/40/80），用 `Line.setRoutePoints` 写入 1 格采样的 route points（与
  `RouteRecorder` 输出同格式、同采样密度）：A/B 各自独立轨道、C/D 同一共享轨道中段重叠、N1/N2 无 route。
  直接校验 `LineService.sectionTrackKeys` 与 `BlockSectionManager`（独立实例 + 生产实例）后用
  **真实生产心跳/生成器**（手工注册的 `LineService` + `GlobalDispatchStrategy`，四节编组）跑隔离并行、
  共享冲突和无 route 串行化三组。
- `ModeReloadProbe` / 命令 `rwprobemodes auto`：一次性 void 世界 `railway_probe_ror5_20261017`；
  通过公开 manager API 创建并落盘临时两站线路 `__rw_probe_ror5`（`base 2 + 0.5/格`，4 节，60 s 班距），
  交替写 `service.mode`（`saveConfig`）与线路 control mode（优先真实 `/rw line control` 命令，记录来源）
  后调用 **真实 `Metro.reloadRailway()`** 6 次；每轮记录 reload 报告、旧列车/编组 UUID 清理、
  `BlockSectionManager` 占用、`PluginChunkTickets` owner/active 与物理 chunk ticket、实体数、
  重载后派车、engine 类名、载客结算金额与 100 tick 内重复扣款检查。结束时删除临时线路/站点、
  写回原始 `config.yml/lines.yml/stops.yml` 字节并做一次最终 reload 复核。
- `RuntimeProbe` 增加 `autorun.txt` 执行器：插件启用后按行执行控制台命令，等待探针结束后写
  `autorun-complete.txt` 并 `Bukkit.shutdown()`；900 s 看门狗兜底停服。

### 实服与客户端

| 项目 | 值 |
|---|---|
| 测试服 | `C:\Users\Angus\Desktop\MC server\test server 26.1.2`（用户指定） |
| 服务端 | Paper `26.1.2-53-main@39a1aa5`（Minecraft 26.1.2），Java `25.0.2+10-69`，Windows 11 amd64，offline，25565 |
| 依赖 | Vault `1.7.3-CMI`，CMI `9.8.7.5`；未装 Metro/TrainCarts；地图 provider 关闭 |
| 运行 | 2026-10-17 13:37:55 启动（Done 12.116 s），`autorun` 自动执行两探针，13:39:52 正常停服 |
| 乘客 | minecraft-protocol 26.1 离线客户端，随机身份 `RWProbe018199`（真实 ServerPlayer，无图形渲染/Bedrock） |
| 备份 | `test server 26.1.2\railway-validation-backups\20261017-rwr07-rwr05`（旧 jar + 完整 Railway 数据 + 探针数据） |
| 证据 | `Railway/docs/evidence/2026-10-17/`（CSV、选摘日志、manifest、运行/恢复脚本） |

## RW-R07 逐项结果

CSV：[`section-parallel-paper-26.1.2.csv`](evidence/2026-10-17/section-parallel-paper-26.1.2.csv)（17 行，`acceptance-failures=0`）。

| 验收点 | 实测结果 |
|---|---|
| 有完整 route 时生成逐方块键 | A/B 各 82 个 `track:<world>:x,64,z` 键（x=-41..40），0 个通配；B 全程 z=40。与站点精确匹配时无回退 |
| 站点/route 匹配容差 | 实现是**平方距离** `> 4.0` 才回退（即实际 2.0 格，含边界）：偏移 1.5 格（平方 2.25）与 2.0 格（平方 4.0）仍是精细键；3.0 格（平方 9.0）回退。注意任务/注释写的“≤4 格”与代码实际 2.0 格阈值不一致，见 §5 |
| 不重叠区间并行（直接 API） | 独立 manager 上两个不同 owner 不同键集合同时 `tryEnter` 成功；重叠键/第二 owner 被拒绝；同一 owner 重复进入允许 |
| owner 只能释放自己的 keys | 另一 owner `leave` 不释放持有者；持有者 `leave` 后才释放并允许新 owner 进入；结束后隔离 manager 占用 0 |
| 无 route 回退通配并串行化（直接 API+真实心跳） | 无 route 线路键恰为 `track:railway_probe_ror7_20261017:*`；通配与精细键双向冲突、跨世界不冲突；真实心跳中两条无 route 线路只能生成一列实体车（另一列 `spawnConsist` 被拒并告警），胜者跑完后释放，败者手工再派车完成旅程；全程最大并发实体列车数 1 |
| 真实心跳两列四节编组并行 | 305 tick 内两列四节编组同时存在且**264 tick 同帧都在移动**；两车实际位移各 105.2 格；同帧最多 4 条 probe 世界 reservation；键集合无通配；结束后占用/实体均 0 |
| 共享区段冲突时后车被拒绝/等待 | C/D 共享中段（键交集 42 格）：D 先进入后 C 在站内 **WAITING 314 tick**，期间共享轨道从未两车同时移动；D 结束后 C 才发车并完成自己的终点行程；两车位移 115.5/114.5 格，生成数 2，结束后占用/实体均 0 |
| 清理 | 临时线路/站点从内存移除，probe 区块 ticket 释放，最终占用 0、实体 0 |

## RW-R05 逐项结果

CSV：[`mode-reload-paper-26.1.2.csv`](evidence/2026-10-17/mode-reload-paper-26.1.2.csv)（11 行，`acceptance-failures=0`；6 次真实 reload）。

| 轮次 | 切换 | 结果要点 |
|---|---|---|
| 1 | 初始 global + KINEMATIC，reload #1 | 报告 ok；新 GLOBAL 服务派车，engine=`KinematicRailPhysics` |
| 2 | global→local，KINEMATIC→LEASHED（**真实 `/rw line control __rw_probe_ror5 LEASHED` 命令生效**），reload #2 | 重载前 occupancy=2、tickets=30、物理 chunk ticket=18、实体=7，重载后全部 0；旧四节编组 UUID 全部消失；local 服务按需实体化，engine=`LeashedRailPhysics` |
| 3 | local→global，LEASHED→REACTIVE，reload #3 | 重载前 local 无乘客列车 **按设计不持有 chunk ticket**（占用=1、实体=7，tickets=0），重载后占用/ticket/实体=0；新 GLOBAL 服务 engine=`ReactiveRailPhysics` |
| 4 | 载客 global→local（行驶中 reload #4） | 连接乘客在 moving 四节车上；重载前 occupancy=1、tickets=30、物理 ticket=18、实体=4，重载后全 0；本次按实测 12.4 格结算增量 **6.2**（期望 6.2，登车基础费 2 已另收），journey checkpoint 清除、乘客被弹出；之后 100 tick 余额不变（无重复扣款） |
| 5 | local→global，REACTIVE→KINEMATIC，reload #5（重复 reload） | 已结算旅程未重扣；旧 local 列车清理；新 GLOBAL 服务 engine=`KinematicRailPhysics` 正常派车 |
| 6 | 第二段载客、行驶中 reload #6 | 同样实测 12.4 格→增量 6.2（期望 6.2）；占用/ticket/实体归零；100 tick 无重复扣款 |
| 收尾 | 删除临时线路/站点、写回原始三份配置字节、最终 reload | 临时服务不再存在；probe 世界占用/ticket/实体=0；`service.mode` 恢复 `local`；最终 reload 报告 ok |

附加结论：每轮 reload 后旧 `LineService` 的 `activeTrains` 为空、旧车 UUID 在 worlds 中不可再找到；
`BlockSectionManager` 占用（probe 世界）、`PluginChunkTickets` owners/active、物理 chunk ticket 三重检查均为 0；
重载后均能重新派车（global 立即生成，local 由站内乘客需求实体化）。

## 实服观察与发现

1. **候选包缺陷：本范围内未发现。** 两轮完整通过（run2 与最终 run4 均为 `acceptance-failures=0`）；
   中间 run3 的失败来自探针新增的“重载前必须有 ticket”断言，与候选行为无关（见下条）。
2. **容差语义与任务文字不一致（建议同步文档/注释）**：`LineService.sectionTrackKeys` 用平方距离与
   `4.0` 比较，实际容差是 **2.0 格**（含边界），并非文字描述的“4 格”。探针用 1.5/2.0/3.0 格实测确认：
   2.0 格仍精细、3.0 格回退。本轮未改源码，供 Lead 决定是否修正注释/PLAN 措辞。
3. **local 模式无乘客列车不持有 Railway chunk ticket 是设计行为**：冻结包
   `TrainRuntimeDecisions.shouldKeepChunksLoaded(enabled, globalMode, hasAnyPassengers, onlyWhenMoving, state)`
   在 `!globalMode && !hasAnyPassengers` 时返回 false。探针因此把“reload 前 ticket>0”限定到
   global 或载客列车，并在 CSV 中记录 `before-mode`/`tickets-expected`；这不是泄漏。
4. **reload 会触发数据迁移并累积 `.bak`**：探针写入的临时 lines.yml（schema 1）在每次 reload 的
   `data-migrations` 阶段被迁移，产生 `lines.yml.bak-1.8..1.11`（日志可见 `Migrated Metro data file`）。
   探针结束写回原始字节，测试服最终数据目录与备份逐字节一致；临时 `.bak` 已随整体恢复清除。
   这是既有迁移行为，探针侧已证明可恢复，不是本轮新增缺陷。
5. **环境噪声**：测试服既有真实线路 `l1`（service enabled，2 节 Happy Ghast）在多个 reload 重建后被
   Railway 记录 `Not enough connected rail behind the platform for 2 cars on l1` / `Failed to spawn minecart
   consist for line l1`。该警告来自既有 l1 配置与实际轨道长度，不属于本轮测试线路，也不影响两组探针结果。
6. **探针侧缺陷（已修正，不属候选）**：早期运行修正了包私有嵌套类反射访问、粗粒度容差断言、
   共享/回退阶段状态机越界与 local 无乘客 ticket 预期等问题；run2 已完整通过，run4 为加入
   reload 前后对照后的最终证据。

## 限制与未覆盖

- 无图形 Java/Bedrock 客户端、无地图 provider（用户已确认暂不可用）：不验证渲染/视觉平滑/鼠标交互/Bedrock。
- 录制路线由测试夹具用 `setRoutePoints` 写入 1 格采样点（与 recorder 同格式、同密度），不是玩家骑乘录制的真实曲线；
  已覆盖端点匹配/容差/回退/共享轨道重叠，未覆盖真实弯曲录制路线的并行行为。
- 两探针车辆均为普通矿车（线路 entity override `MINECART`），未覆盖 Happy Ghast 外观路径。
- 单次运行、单测试服；未做高负载/长时压测；未覆盖经济 provider 调用内崩溃、断电/强杀窗口与完整 Folia 生命周期
  （Folia 另有 Lead 的 `RW-R01` 拒绝加载门禁记录，与本包不是同一候选）。
- 本记录只绑定冻结包 `A75E631B…`；Lead 后续重建（`869E314D…`、Folia 记录中的 `F01D736F…`）不能引用本结果。

## 测试服收尾与恢复

- 服务器以 `Bukkit.shutdown()` 正常停止；探针 `RailwayRuntimeProbe.jar` 已撤除，探针数据目录恢复为运行前备份。
- 最终安装包为候选 `A75E631B…`（按要求保留候选安装）；`plugins/Railway` 数据目录与运行前备份
  **逐文件 SHA-256 完全一致**（config/lines/stops 及 data 目录）；旧 jar 备份 `AD188C…` 留在
  `railway-validation-backups/20261017-rwr07-rwr05`。
- 端口 25565 关闭、无残留 Paper 进程；未改动 EULA/offline-mode/端口/经济配置；未启动 25566 的 Folia 实例。
- 探针 void 世界保留在 `world/dimensions/minecraft/railway_probe_ror5_20261017` 与
  `.../railway_probe_ror7_20261017` 作为测试产物（auto-save 关闭，不涉及用户世界数据）。

## 最终候选包重跑（2026-10-17 15:47–15:50，Folia 重构后）

上面的 `A75E631B…` 结论绑定的是 Lead 开始 Folia 重构前的冻结包。S1–S7 Folia 源码、B4 回收与
实体矩阵修复完成后，Lead 用同一个 runtime-probe 在**最终候选包**上重跑了同样的两组场景，
避免 Paper 结论停留在旧包：

| 项目 | 值 |
|---|---|
| 被测候选包 | `Railway/build/libs/railway-0.4.0.jar`（源码与发布一致） |
| SHA-256 | `E150BD8E55839D191EA2916A2CA16B19329DA4BEE99D0BECA1D61D42A864B919` |
| 探针 jar | 对最终包重新编译，SHA-256 `FE2846E2AE35BF71CF5D8868DEC061D7047BB32BC78D54FC853C8A7D6D29E79C` |
| 运行 | 2026-10-17 15:47:13 Done（61.4 s），autorun `rwprobesections` → `rwprobemodes auto`，15:49:35 正常停服 |
| 乘客 | minecraft-protocol 26.1 离线客户端 `RWProbe4e8c64`（真实 ServerPlayer） |
| 结果 | sections CSV 16/16 PASS、`acceptance-failures=0`；mode/reload CSV 10/10 PASS、`acceptance-failures=0` |
| 新证据 | `evidence/2026-10-17/paper-final-*`（CSV/manifest/selected log/done 标记） |

关键结果与旧包一致：82 个逐方块 route 键（0 通配）、两列四节编组同帧移动 264 tick（位移各
105.2 格）、共享轨道冲突 314 tick 后放行、无 route 回退串行化；6 次真实 reload 中载客中途重载
实扣 6.2、第二次 reload 不再扣款、结束时恢复原始 config/lines/stops 字节。运行中未发现 Folia
重构引入的 Paper 行为回归（源码在 Paper 路径只增加了 debug 日志/关闭期状态注释与年轻模型残留
的 40 tick 回收宽限，测试全部通过）。测试服数据已按 `railway-validation-backups/20261017-final-candidate`
恢复，最终候选包保留安装。

## 复核入口

- 探针源码/说明：`Railway/tools/runtime-probe/`（`FineSectionProbe.java`、`ModeReloadProbe.java`、
  `RuntimeProbe.java` autorun、`build.ps1`、README 新增 `rwprobesections`/`rwprobemodes` 段落）。
- 证据与 manifest：[`Railway/docs/evidence/2026-10-17/`](evidence/2026-10-17/README.md)。
- 运行/恢复脚本：[run-paper-probe.ps1](evidence/2026-10-17/run-paper-probe.ps1)、
  [restore-paper-probe.ps1](evidence/2026-10-17/restore-paper-probe.ps1)。
- 历史基线：[2026-10-07 验证记录](repair-verification-2026-10-07.md)、根 `PLAN.md` §5.7（本记录不修改 PLAN/CHANGELOG/README）。

## Folia 支持启用（2026-10-17 第 44 轮，RW-R01 收口）

- `folia-supported: true`，`FoliaStartupGate` 对 Folia/Paper 均放行（单测已更新）；32 轮隔离
  Folia 26.1.2-8 实机证据全部 `acceptance-failures=0`、0 forbidden，覆盖 F1–F14（生命周期/
  reload、真实列车、B4、物理/模型矩阵、真实票价链含低 TPS/CMI/bank、tickets、1/2/4/12/32 车、
  同世界/跨世界 portal 含 32 车往返、F7 `/rw board`、100 轮循环、reload×10、模式切换、监听器线程）。
- **release jar 本体**（sha256 `4DF39817D6279E08DC3BCDC91657EE8AB3E9B460517D5A8D7E5812556922D982`，
  115 测试类/730 项测试全绿、jarGate 通过）已在隔离 Folia 上验证：`Railway has been enabled!`，
  真实 2 车物理列车生成/运行，证据见
  `docs/evidence/2026-10-17/folia-release-enable-manifest.txt`。
- 已知非阻塞限制：真实 CMI 无 Vault bank 支持（bank 全链用 bank-capable provider 验证）、无取款、
  无更长 portal 链、无 100 轮×乘客变体、无自定义事件线程断言。未提交/未推送。