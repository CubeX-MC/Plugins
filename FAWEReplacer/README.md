<div align="center">
  <img src="img/fawereplace.webp" width="112" alt="FAWEReplace Logo">
  <h1>FAWEReplace</h1>
  <p>面向大型世界清理任务的高性能 Paper 插件</p>
  <p>
    <a href="https://github.com/CubeX-MC/FAWEReplace"><img src="https://img.shields.io/github/stars/CubeX-MC/FAWEReplace?style=flat-square&logo=github&label=Stars" alt="GitHub Stars"></a>
    <a href="https://github.com/CubeX-MC/FAWEReplace/network/members"><img src="https://img.shields.io/github/forks/CubeX-MC/FAWEReplace?style=flat-square&logo=github&label=Forks" alt="GitHub Forks"></a>
    <a href="https://github.com/CubeX-MC/FAWEReplace/issues"><img src="https://img.shields.io/github/issues/CubeX-MC/FAWEReplace?style=flat-square&label=Issues" alt="GitHub Issues"></a>
    <img src="https://img.shields.io/badge/Java-17%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+">
    <img src="https://img.shields.io/badge/Spigot%20%2F%20Paper-1.20.2%2B-5D8AA8?style=flat-square" alt="Spigot / Paper 1.20.2+">
  </p>
  <p>
    <a href="README_EN.md">English</a>
    ·
    <a href="https://github.com/CubeX-MC/FAWEReplace">项目主页</a>
    ·
    <a href="https://github.com/CubeX-MC/FAWEReplace/issues">问题反馈</a>
    ·
    <a href="https://modrinth.com/plugin/fawereplace">Modrinth</a>
  </p>
</div>

## 中文文档

### 定位

大型服务器清世界时，常见做法是停服跑离线工具，或者用命令方块硬扫——前者要停机，后者会把主线程拖垮。
FAWEReplace 借 FastAsyncWorldEdit 的异步能力，把**批量方块替换与实体清理**变成可以在线跑、
可暂停、可断点续跑的长任务。

**不做什么**（避免误装）：

- 不是建筑/选区编辑工具，那是 WorldEdit/FAWE 本身的职责。
- 不做地形生成或重置。
- 没有 FAWE 就无法工作——它是硬依赖，不是可选加速。普通 WorldEdit 不能代替。

### 简介

**FAWEReplace** 是一个面向大型 Minecraft 世界清理任务的高性能 Paper 插件，基于 FastAsyncWorldEdit (FAWE) 的异步能力实现高效的批量方块替换与实体移除。

**版本**: 1.0.4  
**支持**: Minecraft 1.20.2+, Paper/Spigot  
**依赖**: FastAsyncWorldEdit (FAWE)

### ✨ 核心特性

- 🌍 **批量方块替换** - 支持数百种方块类型的批量替换操作
- 🚀 **高性能异步处理** - 基于 FAWE 异步能力，支持多线程并行处理
- 📦 **懒加载切片调度** - 无需一次性生成数百万个任务，可直接处理 16w×16w 等超大区域
- 💾 **断点续跑** - 服务器中断后可根据进度记录自动恢复，继续处理未完成的切片
- 🎭 **实体清理** - 可选的实体类型清理功能（掉落物、怪物、盔甲架等）
- 🌐 **多语言支持** - 完整的中文/英文双语支持
- 🛡️ **内存保护** - 自动监控内存使用，防止 OutOfMemoryError
- 🔧 **智能区块修复** - 自动修复高度图，防止 MCA Selector 中出现黑色区块
- 📊 **实时进度监控** - 实时进度与详细日志输出，包含替换数量和实体统计
- ⚙️ **灵活配置** - 支持在线服务器和离线处理两种模式，可根据需求调整性能参数

FAWEReplace 是一个面向大型世界清理任务的 Paper 插件，依托 FastAsyncWorldEdit (FAWE) 的异步能力实现高效的批量替换与实体移除。本项目目前内置一套面向“垃圾方块回收/服务器清理”的工作流：

- 多种方块的批量替换（通过配置分组，统一替换为目标方块）
- 按指定区域拆分为切片并异步处理，支持自定义并行度
- **懒加载切片调度**：无需一次性生成数百万个任务，可直接覆盖 16w×16w 等超大区域
- **断点续跑**：服务器中断后可根据进度记录自动恢复，继续清理尚未完成的切片
- 可选实体清理（支持自定义实体类型名单）
- 实时进度与日志输出，包含替换数量和实体统计

### 🚀 快速开始

#### 1. 安装插件

**方式一：从 Releases 下载**
```bash
# 下载预编译的 JAR 文件
# 将 FAWEReplace-1.0.4.jar 放入服务器 plugins/ 目录
```

**方式二：从源码构建**
```bash
./gradlew clean build
# 生成的 build/libs/FAWEReplace-1.0.4.jar 放入服务器 plugins/ 目录
```

#### 2. 选区域、加规则

全部可以在游戏里完成。先用 WorldEdit 的木斧选好区域，然后：

```text
/fawereplace setregion                 # 把当前选区存成要清理的区域
/fawereplace addrule SHULKER_BOX AIR   # 把潜影盒替换成空气
/fawereplace addrule ITEM AIR          # 清除掉落物（实体，目标只能是 AIR）
/fawereplace rules                     # 看看现在有哪些规则
```

这些内容保存在 `plugins/FAWEReplace/rules.yml`，也可以直接编辑它，再 `/fawereplace reload`：

```yaml
world: "world"
target:
  start: { x: -1000, y: -64, z: -1000 }
  end:   { x: 1000,  y: 320, z: 1000 }
blocks:
  - origin: SHULKER_BOX
    target: AIR
entities:
  - ITEM
```

清除实体还要在 `config.yml` 里打开 `entities.enabled: true`，否则实体规则不会执行（`rules` 和 `addrule` 会提醒你）。

> ⚠️ **先备份世界。** 区域内所有已生成的区块都会按规则替换，包括正在加载的区块和玩家的建筑，没有撤销。

#### 3. 开始清理

| 命令 | 说明 |
|---|---|
| `/fawereplace start` | 开始清理；有上次的进度就接着跑 |
| `/fawereplace start --fresh` | 忽略上次进度，从头开始 |
| `/fawereplace status` | 查看进度 |
| `/fawereplace stop` | 停止并保存进度 |
| `/fawereplace removerule <方块或实体>` | 删除一条规则 |
| `/fawereplace reload` | 重新加载 `config.yml`、`rules.yml` 和语言文件 |

简写 `/frl`、`/fawerl`。**权限节点**: `fawereplace.use`（默认 OP）。

### 📋 配置说明

#### 核心配置选项

| 配置项 | 类型 | 说明 |
|--------|------|------|
| `language` | string | 语言设置：`zh_CN` (中文) 或 `en_US` (英文) |
| `parallel` | int | 并行处理线程数，建议根据内存和 CPU 核心数设置 |
| `region.x/z/y` | int | 单个切片的尺寸，`region.y` 可省略以覆盖全部高度 |
| `auto-fix-heightmap` | bool | **[新]** 自动修复区块高度图，防止黑色区块问题 |
| `skip-ungenerated-chunks` | bool | 跳过未生成的区块，避免区块加载错误 |

#### 性能调优选项

| 配置项 | 类型 | 说明 |
|--------|------|------|
| `performance.delay-between-batches-ms` | long | 批次间延迟（毫秒），用于降低服务器负载 |
| `performance.delay-between-chunks-ms` | long | 区块间延迟（毫秒） |
| `performance.gc-every-chunks` | int | 每处理 N 个区块执行垃圾回收（0=禁用） |

#### 内存保护选项

| 配置项 | 类型 | 说明 |
|--------|------|------|
| `memory-protection.enabled` | bool | 启用内存保护机制 |
| `memory-protection.min-free-memory-percent` | double | 最小可用内存百分比（0.0-1.0） |
| `memory-protection.wait-on-low-memory-ms` | long | 内存不足时等待时间（毫秒） |
| `memory-protection.max-memory-retries` | int | 内存不足时最大重试次数 |

#### 断点续跑选项

| 配置项 | 类型 | 说明 |
|--------|------|------|
| `resume.enabled` | bool | 启用断点续跑功能 |
| `resume.file` | string | 进度文件名称（默认 `progress.yml`） |
| `resume.save-every` | int | 每处理多少切片保存一次进度 |

#### 方块和实体清理

| 配置项 | 所在文件 | 说明 |
|--------|------|------|
| `world` | `rules.yml` | 目标世界名称 |
| `target.start/end` | `rules.yml` | 需要清理的区域范围（x, y, z 坐标） |
| `blocks` | `rules.yml` | 方块替换规则列表（origin → target） |
| `entities` | `rules.yml` | 要清理的实体类型列表（如 ITEM, ZOMBIE） |
| `entities.enabled` | `config.yml` | 是否真的清理实体，默认关闭 |

### 🎯 配置预设推荐

#### 🔵 在线服务器（安全稳定）
```yaml
parallel: 2  # 2-3
auto-fix-heightmap: true
performance:
  delay-between-batches-ms: 100
  delay-between-chunks-ms: 20
  gc-every-chunks: 50
memory-protection:
  min-free-memory-percent: 0.20
```

#### 🟢 离线高性能处理（最大速度）
```yaml
parallel: 8  # 8-12，根据 RAM 调整
auto-fix-heightmap: true
performance:
  delay-between-batches-ms: 0
  delay-between-chunks-ms: 0
  gc-every-chunks: 0
memory-protection:
  min-free-memory-percent: 0.12
```

#### 🟡 平衡配置（性能与稳定兼顾）
```yaml
parallel: 4
auto-fix-heightmap: true
performance:
  delay-between-batches-ms: 50
  delay-between-chunks-ms: 10
  gc-every-chunks: 0
memory-protection:
  min-free-memory-percent: 0.15
```

> **💡 提示**: 16w×16w 大型地图建议使用 `region.x/z = 512`、并行度 4-8、启用 `resume.enabled = true`

### 💾 断点续跑 & 日志系统

#### 进度保存机制

- **进度文件位置**: `plugins/FAWEReplace/progress.yml`
- **保存时机**: 
  - 执行 `/fawereplace stop` 或正常关服时保存
  - 运行过程中按 `resume.save-every` 频率自动保存
  - 任务完成后自动删除进度文件
- **保存内容**: 当前区域、切片尺寸、已完成切片数、替换统计

#### 断点恢复

1. 保持 `resume.enabled = true`
2. 任务中断后确保 `progress.yml` 存在
3. 再次执行 `/fawereplace start`
4. 插件会验证配置一致性后自动继续

#### 日志文件

- **文件位置**: `plugins/FAWEReplace/clean-log.txt`
- **记录内容**: 
  - 每次任务开始/停止/完成的时间戳
  - 处理的区域范围和切片信息
  - 方块替换数量统计
  - 实体清理数量统计
  - 任务耗时和性能指标

### 🏗️ 技术架构

#### 核心技术特点

- **懒加载切片调度**: 使用原子计数器按需生成切片坐标，避免预先创建数百万个任务对象
- **多线程异步处理**: 通过 FAWE 的 `EditSession` 在工作线程中并行处理方块替换
- **线程安全设计**: 实体操作在主线程调度，方块操作在异步线程，确保数据安全
- **进度持久化**: 切片进度、统计数据实时保存到 YAML 文件，支持断点续跑
- **内存智能管理**: 实时监控内存使用，自动触发 GC 和暂停机制，防止 OOM
- **高度图自动修复**: 处理后自动刷新区块高度图，避免渲染问题

#### 安全保障机制

1. **区块检查**:
   - 跳过未生成的区块，不会因为清理而生成新地形
   - 替换后清掉残留在空气方块上的方块实体数据，避免区块保存报错

2. **数据完整性保护**:
   - 配置一致性验证
   - 进度文件校验
   - 异常恢复机制

3. **性能监控**:
   - 内存使用率监控
   - 处理速度统计
   - 自动节流机制

### 🛠️ 开发与构建

#### 开发环境要求

- **Java**: 17 或更高版本
- **构建工具**: Gradle (已内置 Wrapper)
- **IDE**: IntelliJ IDEA / Eclipse / VS Code

#### 构建命令

```bash
# 清理并构建项目
./gradlew clean build

# 运行本地测试服务器
./gradlew runServer

# 仅编译（不打包）
./gradlew compileJava

# 生成 Shadow JAR（包含依赖）
./gradlew shadowJar
```

#### 项目结构

```
src/main/java/org/cubexmc/fawereplace/
├── FAWEReplace.java              # 主插件类
├── LanguageManager.java          # 多语言管理器
├── commands/
│   ├── FaweReplaceCommand.java   # 命令执行器
│   └── FaweReplaceTabCompleter.java  # Tab 补全
└── tasks/
    ├── CleaningTask.java         # 核心清理任务
    └── ChunkRepairTask.java      # 区块修复工具

src/main/resources/
├── config.yml                    # 配置文件
├── plugin.yml                    # 插件元数据
├── paper-plugin.yml              # Paper 插件信息
└── lang/
    ├── zh_CN.yml                 # 中文语言文件
    └── en_US.yml                 # 英文语言文件
```

#### 贡献指南

欢迎提交 Issue 和 Pull Request！在提交 PR 前请确保：

1. 代码遵循项目现有风格
2. 添加必要的注释和文档
3. 测试通过且无明显 Bug
4. 更新相关文档（如有必要）

### ❓ 常见问题

#### Q1: 如何从中断处继续？

**答**: 
1. 确保配置中 `resume.enabled = true`
2. 停止任务后检查 `plugins/FAWEReplace/progress.yml` 是否存在
3. 再次执行 `/fawereplace start`
4. 插件会自动验证配置并继续处理

#### Q2: 遇到黑色区块（在 MCA Selector 中显示）怎么办？

**答**: 这是高度图损坏导致的。解决方法：
1. 在配置中启用 `auto-fix-heightmap: true`（推荐）
2. 或使用修复脚本：`scripts/fix_black_chunks.bat` (Windows) 或 `scripts/fix_black_chunks.sh` (Linux)

#### Q3: 服务器内存不足/卡顿怎么办？

**答**: 
1. 降低 `parallel` 值（建议 2-4）
2. 增加 `delay-between-batches-ms`（建议 50-100）
3. 设置 `min-free-memory-percent: 0.20` 或更高
4. 启用 `gc-every-chunks: 50`

#### Q4: 如何只清理掉落物不清理方块？

**答**: 在 `config.yml` 打开 `entities.enabled: true`，`/fawereplace reload`，然后只加实体规则：
```text
/fawereplace addrule ITEM AIR
/fawereplace addrule ARROW AIR
```

#### Q5: 支持分布式处理吗？

**答**: 支持！使用 `scripts/split_world.sh` 和 `scripts/merge_worlds.sh` 工具。

#### Q6: 会误删玩家建筑吗？

**答**: **会，只要方块在区域内、又写在规则里。** 插件不区分方块是自然生成的还是玩家放的，也不跳过已加载的区块；
它只会跳过还没有生成的区块。开始之前请备份世界，用 `/fawereplace rules` 确认规则，并先在一小块区域试跑。

#### Q6b: `/fawereplace start` 提示需要 FAWE？

**答**: 只装普通 WorldEdit 时可以编辑规则，但不能开始清理：清理在后台线程写方块，只有 FAWE 支持这样做。
请换成支持你服务端版本的 FastAsyncWorldEdit。

#### Q7: 大范围清实体或清容器物品应该在线跑吗？

**答**: 不建议。大范围实体清理和容器物品清理更适合关服后离线处理：
1. 在线 `/fawereplace start` 主要用于方块替换
2. 离线清实体使用 `tools/clean_entities_mca.py --mode entities`
3. 离线清容器物品使用 `tools/clean_entities_mca.py --mode containers`
4. 详见 `tools/OFFLINE_CLEANING.md`

### 📚 相关文档

- **[README_EN.md](README_EN.md)** - English version
- 待办与路线：仓库根 [`PLAN.md`](../PLAN.md)
- 离线实体与容器清理：[tools/OFFLINE_CLEANING.md](tools/OFFLINE_CLEANING.md)

### 📝 许可证

本项目采用 MIT 许可证。详见 [LICENSE](LICENSE) 文件。

### 🤝 贡献者

- **cong0707** - 初始开发
- **angushushu** - 功能增强、多语言支持、性能优化

### 💬 支持与反馈

- **GitHub Issues**: [提交问题](https://github.com/CubeX-MC/FAWEReplacer/issues)
- **查看日志**: `plugins/FAWEReplace/clean-log.txt`
