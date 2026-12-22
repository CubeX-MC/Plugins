<div align="center">
  <img src="img/railway.webp" width="112" alt="Railway Logo">
  <h1>Railway 地铁系统</h1>
  <p>Minecraft 地铁交通系统插件</p>
  <p>
    <a href="https://github.com/CubeX-MC/Railway"><img src="https://img.shields.io/github/stars/CubeX-MC/Railway?style=flat-square&logo=github&label=Stars" alt="GitHub Stars"></a>
    <a href="https://github.com/CubeX-MC/Railway/network/members"><img src="https://img.shields.io/github/forks/CubeX-MC/Railway?style=flat-square&logo=github&label=Forks" alt="GitHub Forks"></a>
    <a href="https://github.com/CubeX-MC/Railway/issues"><img src="https://img.shields.io/github/issues/CubeX-MC/Railway?style=flat-square&label=Issues" alt="GitHub Issues"></a>
    <img src="https://img.shields.io/badge/Java-17%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+">
    <img src="https://img.shields.io/badge/Paper-1.18%2B-5D8AA8?style=flat-square" alt="Paper 1.18+">
    <a href="https://github.com/CubeX-MC/Railway/actions/workflows/ci.yml"><img src="https://github.com/CubeX-MC/Railway/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  </p>
  <p>
    <a href="README_en.md">English</a>
    ·
    <a href="https://github.com/CubeX-MC/Railway/wiki">Wiki</a>
    ·
    <a href="https://discord.com/invite/7tJeSZPZgv">Discord</a>
    ·
    <a href="https://pd.qq.com/s/1n3hpe4e7?b=9">QQ频道</a>
    ·
    <a href="https://modrinth.com/plugin/metro-railway">Modrinth</a>
  </p>
</div>

Railway 是一个 Minecraft 地铁交通系统插件。管理员创建线路服务，玩家在站内查询到站时间，点击到站车辆登车。

## 定位

把"服务器里的交通"做成一套可运营的基础设施，而不是一堆手搓的命令方块。
管理员用 GUI 配置线路、划停靠区、设换乘与票价；玩家在站内右键轨道或使用 GUI 请求服务，再点击到站车辆乘坐。

差异化在于它是**线路网络**而不是单纯的传送点：停靠区有顺序、有换乘、有按距离或站数的计价，
矿车会自动发车与到站，网页地图上能看到整张网。

**不做什么**（避免误装）：

- 不是传送插件；玩家仍然坐着矿车在世界里真实移动。
- 不接管铁轨建造，线路铺设仍是管理员的工作。
- **Railway 与 Metro 不支持同时安装**（两者同源、包名相同）。

## 功能特性

- **多线路网络** — 创建多条线路，设置停靠区和换乘
- **图形化管理** — 内置 GUI 界面
- **定价系统** — 单一票价、固定票价、按距离/站数计价
- **权限管理** — 元素级信任与所有权
- **安全模式** — 保护矿车免受推动、攻击和破坏
- **矿车传送门** — 跨区域 / 跨世界传送
- **网页地图** — 支持 BlueMap / Dynmap / Squaremap
- **经济系统** — 可选 Vault 集成；没有 owner 的线路，票款可由 `economy.account` 指定入账账户（留空 = 销毁，即旧行为）
- **多语言** — 中英文等多国语言
- **服务列车** — local 虚拟班次与 global 定时发车；支持逐段学习行程时间

## 基本概念

| 概念 | 说明 |
| :--- | :--- |
| **线路 (Line)** | 按顺序排列的停靠区列表，定义列车行驶路径 |
| **停靠区 (Stop)** | 由两个对角点定义的三维站台区域 |
| **停靠点 (StopPoint)** | 停靠区内设置的停车位置与发车朝向 |
| **换乘 (Transfer)** | 在停靠区转乘其他线路 |

## 运行要求

| 项 | 要求 |
|---|---|
| 服务端 | Paper 1.18+，已在 26.4.1（ALPHA 构建）上检查启动、部分控制台指令与重载 |
| Java | 17 |
| 必需依赖 | 无 |
| 可选依赖 | Vault（经济）、BlueMap / Dynmap / Squaremap（网页地图）、PlaceholderAPI |
| Folia | 支持（RW-R01 已完成隔离 Folia 26.1.2-8 实机矩阵，`folia-supported: true`；证据见 `docs/folia-rw-r01-design.md` 与 `docs/evidence/2026-10-17/`） |

## 安装

1. 把 `railway-<version>.jar` 放进服务器 `plugins/`。
2. 启动服务器生成默认配置。
3. 用管理 GUI 开始铺线路；命令帮助见 Wiki。

> 部署用的是 `build/libs/railway-<version>.jar`；同目录的 `*-plain.jar` **不要**部署。

## 命令

最短建线与乘车流程：

1. 用选择工具框出三个站的停靠区，分别执行 `/rw stop create a A站`、`/rw stop create b B站`、`/rw stop create c C站`；已有站可用 `/rw stop setcorners <站ID>` 更新选择。
2. 站在各站铁轨上，执行 `/rw stop setpoint <站ID> <朝向角度>`，确认发车方向沿本线路轨道。
3. `/rw line create demo 示例线`，然后依次 `/rw line addstop demo a`、`/rw line addstop demo b`、`/rw line addstop demo c`。
4. `/rw line enableservice demo`；新线路默认未开通服务。线路设置 GUI 也可启停、改班距/停站/编组及切换物理模式；修改班距不会自动开通线路。
5. `/rw line serviceinfo demo` 查看配置。在站内右键铁轨或使用乘车 GUI 请求到站并查询 ETA，车辆到达后点击实际矿车/外观登车。请求 ETA 本身不收费、不生成个人矿车。

玩家需要 `railway.use`；线路 owner/管理员可管理线路。编组 1–32 节，站后须有足够连通轨道容纳整列。
未录制可靠 route 的区间保守占用整世界铁路网络，共用世界的其他线路会等待；先录制完整路线可缩小占用范围。

启用贝叶斯学习时设置 `travel-time.enabled: true`，完成一次载客站间旅程。
默认只采集全程留在车内的乘客旅程；`use-unboarded-samples` 可允许较低权重的空载样本。
`decay-per-day` 沿用旧语义，表示每日**保留比例**：`1.0` 不衰减，`0.95` 每日保留 95%，打包值 `0.05` 每日仅保留 5%；请按线路需要设置。
三次连续且相近的有效完整旅程可适应车速/线路变化；ETA 仍是预测，不能保证准点。

启用经济后，挂载确认成功才收 base；每站按登车时冻结的票价、时段与累计路程/实际区间数收未结算增量。
中途下车或退出服务器也结算已有路程；跨世界传送的跳跃距离不计费。余额不足或支付失败会结束该乘客旅程。
owner 入账失败会尝试退款；结果不确定或退款失败写入 `data/fare-journal.tsv`，该玩家后续付款会被阻止，须按[票务核账说明](docs/fare-reconciliation.md)处理。

完整命令与权限清单见 [Railway Wiki](https://github.com/CubeX-MC/Railway/wiki)。

## 构建

```powershell
.\gradlew.bat :Railway:build      # 编译 + 测试 + 部署 jar
.\gradlew.bat :Railway:test       # 只跑测试
.\gradlew.bat :Railway:jarGate    # 部署 jar 门禁
```

Windows 必须用 PowerShell 跑 `.\gradlew.bat`（仓库路径含空格）。

## 已知边界

- **Railway 与 Metro 包名相同，不能同时安装。** 这是有意设计，便于两边同步功能更新。
- 网页地图集成依赖对应地图插件在场；缺席时该能力不宣告为可用。
- 当前是修复候选包，尚未通过完整实服矩阵，不能宣称达到 Metro 成熟度。已记录发车/票务、三模式两圈、速度制动、32 节基础运输与外观共乘等实测，范围见[验证记录](docs/repair-verification-2026-10-07.md)。Folia 已支持（RW-R01 实机矩阵）；连续复杂轨道高速长编组、图形/Bedrock 和实验矿车世界仍待验收。
- 当前构建与测试服量测见[修复验证](docs/repair-verification-2026-10-07.md)。活跃收费旅程保存到 `data/journeys.yml`；重启保全最后已落盘检查点的未付票款，未知付款保留人工核账，不自动扣款。
- TrainCarts 只作为算法参考；没有运行桥接或插件依赖。Reactive 使用位置控制和车距修正；Leashed 在其上增加绳索外观，不是物理牵引。`physics-lead-kinematic` 只控制 Kinematic 领车。

## 相关文档

- 完整文档：[Railway Wiki](https://github.com/CubeX-MC/Railway/wiki)
- 待办与路线：仓库根 [`PLAN.md`](../PLAN.md)
- 版本记录：[`CHANGELOG.md`](CHANGELOG.md)

---

![](https://bstats.org/signatures/bukkit/Railway.svg)
[![](https://img.shields.io/github/stars/CubeX-MC/Railway?style=social)](https://github.com/CubeX-MC/Railway/stargazers) [![](https://img.shields.io/github/forks/CubeX-MC/Railway?style=social)](https://github.com/CubeX-MC/Railway/network/members)
