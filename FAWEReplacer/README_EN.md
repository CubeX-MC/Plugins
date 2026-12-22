<div align="center">
  <img src="img/fawereplace.webp" width="112" alt="FAWEReplace Logo">
  <h1>FAWEReplace</h1>
  <p>A high-performance Paper plugin for large-scale world cleanup</p>
  <p>
    <a href="https://github.com/CubeX-MC/FAWEReplace"><img src="https://img.shields.io/github/stars/CubeX-MC/FAWEReplace?style=flat-square&logo=github&label=Stars" alt="GitHub Stars"></a>
    <a href="https://github.com/CubeX-MC/FAWEReplace/network/members"><img src="https://img.shields.io/github/forks/CubeX-MC/FAWEReplace?style=flat-square&logo=github&label=Forks" alt="GitHub Forks"></a>
    <a href="https://github.com/CubeX-MC/FAWEReplace/issues"><img src="https://img.shields.io/github/issues/CubeX-MC/FAWEReplace?style=flat-square&label=Issues" alt="GitHub Issues"></a>
    <img src="https://img.shields.io/badge/Java-17%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+">
    <img src="https://img.shields.io/badge/Spigot%20%2F%20Paper-1.20.2%2B-5D8AA8?style=flat-square" alt="Spigot / Paper 1.20.2+">
  </p>
  <p>
    <a href="README.md">中文</a>
    ·
    <a href="https://github.com/CubeX-MC/FAWEReplace">GitHub</a>
    ·
    <a href="https://github.com/CubeX-MC/FAWEReplace/issues">Issues</a>
    ·
    <a href="https://modrinth.com/plugin/fawereplace">Modrinth</a>
  </p>
</div>

## Introduction

**FAWEReplace** is a high-performance Paper plugin designed for large-scale Minecraft world cleanup tasks. Built on FastAsyncWorldEdit (FAWE)'s asynchronous capabilities, it efficiently handles bulk block replacement and entity removal operations.

**Version**: 1.0.4  
**Supports**: Minecraft 1.20.2+, Paper/Spigot  
**Requires**: FastAsyncWorldEdit (FAWE); plain WorldEdit is not enough

## ✨ Key Features

- 🌍 **Bulk Block Replacement** - Support for hundreds of block types with batch operations
- 🚀 **High-Performance Async Processing** - Multi-threaded parallel processing based on FAWE
- 📦 **Lazy-Loading Tile Scheduling** - Handle 16w×16w regions without pre-generating millions of tasks
- 💾 **Resume from Checkpoint** - Auto-recovery after server interruption with progress tracking
- 🎭 **Entity Cleanup** - Optional entity type removal (dropped items, mobs, armor stands, etc.)
- 🌐 **Multi-Language Support** - Complete Chinese/English bilingual support
- 🛡️ **Memory Protection** - Auto-monitoring to prevent OutOfMemoryError
- 🔧 **Smart Chunk Repair** - Auto-fix heightmaps to prevent black chunks in MCA Selector
- 📊 **Real-time Progress Monitoring** - Live progress and detailed logs with replacement statistics
- ⚙️ **Flexible Configuration** - Support for both online server and offline processing modes

## 🚀 Quick Start

### 1. Install the Plugin

**Option A: Download from Releases**
```bash
# Download the pre-built JAR file from GitHub Releases
# Place FAWEReplace-1.0.4.jar in your server's plugins/ directory
```

**Option B: Build from Source**
```bash
./gradlew clean build
# Place the generated build/libs/FAWEReplace-1.0.4.jar in plugins/ directory
```

### 2. Pick a region and add rules

Everything can be done in game. Select the region with the WorldEdit wand, then:

```text
/fawereplace setregion                 # store the current selection as the region to clean
/fawereplace addrule SHULKER_BOX AIR   # replace shulker boxes with air
/fawereplace addrule ITEM AIR          # remove dropped items (entities; the target must be AIR)
/fawereplace rules                     # list the current rules
```

This is saved in `plugins/FAWEReplace/rules.yml`. You can also edit that file and run `/fawereplace reload`:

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

Entity rules only run once `entities.enabled: true` is set in `config.yml` (`rules` and `addrule` remind you).

> ⚠️ **Back up the world first.** Every generated chunk in the region is processed, including loaded chunks and
> player builds, and there is no undo.

### 3. Start cleaning

| Command | What it does |
|---|---|
| `/fawereplace start` | Start, or continue from saved progress |
| `/fawereplace start --fresh` | Ignore saved progress and start over |
| `/fawereplace status` | Show progress |
| `/fawereplace stop` | Stop and save progress |
| `/fawereplace removerule <block or entity>` | Remove a rule |
| `/fawereplace reload` | Reload `config.yml`, `rules.yml` and the language files |

Short forms: `/frl`, `/fawerl`. **Permission**: `fawereplace.use` (default: op).

## 📋 Configuration Guide

### Core Options

| Option | Type | Description |
|--------|------|-------------|
| `language` | string | Language: `zh_CN` (Chinese) or `en_US` (English) |
| `parallel` | int | Parallel processing threads, adjust based on RAM and CPU cores |
| `region.x/z/y` | int | Tile size, `region.y` optional to cover full height |
| `auto-fix-heightmap` | bool | **[New]** Auto-fix chunk heightmaps to prevent black chunks |
| `skip-ungenerated-chunks` | bool | Skip ungenerated chunks to avoid loading errors |

### Performance Tuning

| Option | Type | Description |
|--------|------|-------------|
| `performance.delay-between-batches-ms` | long | Delay between batches (ms) to reduce server load |
| `performance.delay-between-chunks-ms` | long | Delay between chunks (ms) |
| `performance.gc-every-chunks` | int | Run GC every N chunks (0=disabled) |

### Memory Protection

| Option | Type | Description |
|--------|------|-------------|
| `memory-protection.enabled` | bool | Enable memory protection |
| `memory-protection.min-free-memory-percent` | double | Minimum free memory ratio (0.0-1.0) |
| `memory-protection.wait-on-low-memory-ms` | long | Wait time when low on memory (ms) |
| `memory-protection.max-memory-retries` | int | Max retries when low on memory |

### Resume/Checkpoint

| Option | Type | Description |
|--------|------|-------------|
| `resume.enabled` | bool | Enable resume from checkpoint |
| `resume.file` | string | Progress filename (default `progress.yml`) |
| `resume.save-every` | int | Save progress every N tiles |

### Blocks and Entities

| Option | File | Description |
|--------|------|-------------|
| `world` | `rules.yml` | Target world name |
| `target.start/end` | `rules.yml` | Region to clean (x, y, z coordinates) |
| `blocks` | `rules.yml` | Block replacement rules (origin → target) |
| `entities` | `rules.yml` | Entity types to remove (e.g., ITEM, ZOMBIE) |
| `entities.enabled` | `config.yml` | Whether entity rules run at all, off by default |

## 🎯 Configuration Presets

### 🔵 Online Server (Safe & Stable)
**Recommended for servers with players online**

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

**Expected Performance**: ~1,000-2,000 chunks/sec

### 🟢 Offline High-Performance (Maximum Speed)
**Recommended for offline world processing**

```yaml
parallel: 8  # 8-12, adjust to available RAM
auto-fix-heightmap: true
performance:
  delay-between-batches-ms: 0
  delay-between-chunks-ms: 0
  gc-every-chunks: 0
memory-protection:
  min-free-memory-percent: 0.12
```

**Expected Performance**: ~2,000-4,000 chunks/sec  
**Speed Improvement**: 20-40% faster than default

### 🟡 Balanced (Good Performance & Safety)
**Recommended for general use**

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

**Expected Performance**: ~1,500-3,000 chunks/sec

> **💡 Tip**: For large 16w×16w maps, use `region.x/z = 512`, parallel 4-8, and enable `resume.enabled = true`

## 💾 Resume & Logging System

### Progress Saving

- **Location**: `plugins/FAWEReplace/progress.yml`
- **Save Triggers**: 
  - `/fawereplace stop`, or a normal server shutdown
  - Automatic: Every `resume.save-every` tiles processed
  - Auto-delete: After task completion
- **Contents**: Current region, tile size, completed tiles, replacement statistics

### Resume from Checkpoint

1. Keep `resume.enabled = true` in config
2. Ensure `progress.yml` exists after interruption
3. Execute `/fawereplace start` again
4. Plugin verifies config consistency and continues from last checkpoint

### Log File

- **Location**: `plugins/FAWEReplace/clean-log.txt`
- **Contents**: 
  - Start/stop/completion timestamps
  - Processed region and tile information
  - Block replacement statistics
  - Entity cleanup statistics
  - Task duration and performance metrics

## 🏗️ Technical Architecture

### Core Features

- **Lazy-Loading Tile Scheduling**: Uses atomic counters to generate tile coordinates on-demand, avoiding memory overhead from pre-generating millions of task objects
- **Multi-threaded Async Processing**: Parallel block replacement via FAWE's `EditSession` in worker threads
- **Thread-Safe Design**: Entity operations on main thread, block operations async for data safety
- **Progress Persistence**: Real-time progress and statistics saved to YAML for resume capability
- **Smart Memory Management**: Real-time monitoring with auto-GC and pause mechanisms to prevent OOM
- **Auto Heightmap Repair**: Refreshes chunk heightmaps after processing to avoid rendering issues

### Safety Mechanisms

#### 1. Chunk checks
- Ungenerated chunks are skipped, so cleaning never generates new terrain
- Block entity data left behind on air blocks is removed, which avoids chunk save errors

#### 2. Data Integrity Protection
- Config consistency validation before resume
- Progress file verification
- Exception recovery mechanisms

#### 3. Performance Monitoring
- Real-time memory usage tracking
- Processing speed statistics
- Auto-throttling when resources are constrained

## 🛠️ Development & Building

### Requirements

- **Java**: 17 or higher
- **Build Tool**: Gradle (Wrapper included)
- **IDE**: IntelliJ IDEA / Eclipse / VS Code (recommended)

### Build Commands

```bash
# Clean and build project
./gradlew clean build

# Run local test server
./gradlew runServer

# Compile only (no packaging)
./gradlew compileJava

# Generate Shadow JAR (with dependencies)
./gradlew shadowJar
```

### Project Structure

```
src/main/java/org/cubexmc/fawereplace/
├── FAWEReplace.java              # Main plugin class
├── LanguageManager.java          # Multi-language manager
├── commands/
│   ├── FaweReplaceCommand.java   # Command executor
│   └── FaweReplaceTabCompleter.java  # Tab completion
└── tasks/
    ├── CleaningTask.java         # Core cleanup task
    └── ChunkRepairTask.java      # Chunk repair utility

src/main/resources/
├── config.yml                    # Configuration file
├── plugin.yml                    # Plugin metadata
├── paper-plugin.yml              # Paper plugin info
└── lang/
    ├── zh_CN.yml                 # Chinese language file
    └── en_US.yml                 # English language file
```

### Contributing

We welcome Issues and Pull Requests! Before submitting a PR, please ensure:

1. ✅ Code follows the project's existing style
2. ✅ Add necessary comments and documentation
3. ✅ Tests pass without obvious bugs
4. ✅ Update relevant documentation (if necessary)

## ❓ Frequently Asked Questions

### Q1: How to resume from interruption?

**Answer**: 
1. Ensure `resume.enabled = true` in config
2. Check that `plugins/FAWEReplace/progress.yml` exists after stopping
3. Execute `/fawereplace start` again
4. Plugin auto-verifies config and continues from last saved position

---

### Q2: Seeing black chunks in MCA Selector?

**Answer**: This is caused by corrupted heightmaps after block replacement. 

**Solutions**:
1. **Automatic Fix (Recommended)**: Enable `auto-fix-heightmap: true` in config
2. **Manual Repair**: Use repair scripts:
   - Windows: `scripts/fix_black_chunks.bat`
   - Linux/Mac: `scripts/fix_black_chunks.sh`

---

### Q3: Server running out of memory or lagging?

**Answer**: Optimize your configuration:

1. **Reduce parallel processing**: Set `parallel: 2-4`
2. **Add delays**: Set `performance.delay-between-batches-ms: 50-100`
3. **Increase memory threshold**: Set `memory-protection.min-free-memory-percent: 0.20` or higher
4. **Enable periodic GC**: Set `performance.gc-every-chunks: 50`

**JVM Arguments (Recommended)**:
```bash
java -Xms5G -Xmx5G -XX:+UseG1GC -XX:+ParallelRefProcEnabled \
     -XX:MaxGCPauseMillis=200 -XX:+UnlockExperimentalVMOptions \
     -XX:+DisableExplicitGC -XX:G1NewSizePercent=30 \
     -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M \
     -XX:G1ReservePercent=20 -jar paper.jar nogui
```

---

### Q4: How to clean only entities, not blocks?

**Answer**: Set `entities.enabled: true` in `config.yml`, run `/fawereplace reload`, then add entity rules only:
```text
/fawereplace addrule ITEM AIR
/fawereplace addrule ARROW AIR
/fawereplace addrule EXPERIENCE_ORB AIR
```

---

### Q5: Does it support distributed processing?

**Answer**: **Yes!** FAWEReplace supports distributed processing for extremely large worlds.

**Quick Start**:
1. Split your world into regions using `scripts/split_world.sh`
2. Process each region on different machines
3. Merge the results using `scripts/merge_worlds.sh`

**Example**:
```bash
# Machine 1: Process region 1
./split_world.sh world region1 -8000 -8000 0 0

# Machine 2: Process region 2
./split_world.sh world region2 0 -8000 8000 0

# After processing, merge on main server
./merge_worlds.sh world region1 region2
```

---

### Q6: Will it change player builds?

**Answer**: **Yes, if a block is inside the region and matches a rule.** The plugin cannot tell natural blocks from
placed ones and does not skip loaded chunks; only ungenerated chunks are skipped. Back up the world, check
`/fawereplace rules`, and try a small region first.

---

### Q7: Can I add custom block types to replace?

**Answer**: Yes, with `/fawereplace addrule <origin> <target>` (Tab completes block and entity names), or in the
`blocks` list of `rules.yml`. Use Bukkit Material names.

---

### Q8: How to process only specific Y levels?

**Answer**: Select only those levels before `/fawereplace setregion`, or set Y in `rules.yml`:

```yaml
target:
  start:
    x: -1000
    z: -1000
    y: -64      # Start from Y=-64
  end:
    x: 1000
    z: 1000
    y: 100      # End at Y=100
```

This will only process blocks between Y=-64 and Y=100.

---

## 📚 Complete Documentation

### User Guides
- **[README_EN.md](README_EN.md)** - This document (English)
- **[README.md](README.md)** - Chinese version
- **[tools/OFFLINE_CLEANING.md](tools/OFFLINE_CLEANING.md)** - Offline entity and container cleanup

## 🔧 Utility Scripts

Located in `scripts/` directory:

### Chunk Repair
- **`fix_black_chunks.bat`** (Windows) - Repair black chunks
- **`fix_black_chunks.sh`** (Linux/Mac) - Repair black chunks

### World Management
- **`split_world.ps1`** / **`split_world.sh`** - Split world into regions for distributed processing
- **`merge_worlds.ps1`** / **`merge_worlds.sh`** - Merge processed regions back together

## 🎮 Usage Examples

### Example 1: Clean shulker boxes around spawn

`rules.yml`:

```yaml
world: "world"
target:
  start: { x: -500, y: -64, z: -500 }
  end: { x: 500, y: 320, z: 500 }
blocks:
  - origin: SHULKER_BOX
    target: AIR
  - origin: YELLOW_SHULKER_BOX
    target: AIR
```

### Example 2: Remove dropped items and hostile mobs

`rules.yml`:

```yaml
world: "world"
target:
  start: { x: -10000, y: -64, z: -10000 }
  end: { x: 10000, y: 320, z: 10000 }
blocks: []
entities:
  - ITEM
  - ARROW
  - ZOMBIE
  - SKELETON
  - CREEPER
```

`config.yml`:

```yaml
entities:
  enabled: true
```

### Example 3: Offline processing at full speed

`config.yml`:

```yaml
parallel: 12
auto-fix-heightmap: true
performance:
  delay-between-batches-ms: 0
  delay-between-chunks-ms: 0
  gc-every-chunks: 0
memory-protection:
  min-free-memory-percent: 0.10
resume:
  enabled: true
  save-every: 100
```

## 🚦 Performance Tips

### Memory Allocation

**Recommended RAM allocation based on parallel threads**:

| Parallel Threads | Minimum RAM | Recommended RAM |
|------------------|-------------|-----------------|
| 2-3              | 2 GB        | 4 GB            |
| 4-6              | 4 GB        | 8 GB            |
| 8-12             | 8 GB        | 16 GB           |
| 12+              | 16 GB       | 32 GB           |

### JVM Tuning

**For 8GB Server**:
```bash
java -Xms8G -Xmx8G \
     -XX:+UseG1GC \
     -XX:+ParallelRefProcEnabled \
     -XX:MaxGCPauseMillis=200 \
     -XX:+UnlockExperimentalVMOptions \
     -XX:+DisableExplicitGC \
     -XX:G1NewSizePercent=30 \
     -XX:G1MaxNewSizePercent=40 \
     -XX:G1HeapRegionSize=8M \
     -XX:G1ReservePercent=20 \
     -jar paper.jar nogui
```

### Expected Performance

| Configuration | Chunks/Second | Use Case |
|---------------|---------------|----------|
| Online Server (parallel: 2-3) | 1,000-2,000 | Safe for players online |
| Balanced (parallel: 4-6) | 1,500-3,000 | General purpose |
| Offline High-Perf (parallel: 8-12) | 2,000-4,000 | Maximum speed |

### Optimization Checklist

- ✅ Use offline processing mode for best performance
- ✅ Set `performance.delay-between-batches-ms: 0` for offline processing
- ✅ Disable `performance.gc-every-chunks` for maximum speed (if enough RAM)
- ✅ Enable `auto-fix-heightmap: true` to prevent issues
- ✅ Enable `resume.enabled: true` for large jobs
- ✅ Use appropriate `parallel` value based on RAM
- ✅ Monitor server logs for memory warnings

## 📝 License

This project is licensed under the **MIT License**. See [LICENSE](LICENSE) file for details.

### What This Means

- ✅ **Commercial Use**: You can use this plugin on commercial servers
- ✅ **Modification**: You can modify the source code
- ✅ **Distribution**: You can distribute the plugin
- ✅ **Private Use**: You can use it privately
- ⚠️ **Liability**: No warranty provided, use at your own risk

## 🤝 Contributors

- **cong0707** - Initial development and core architecture
- **angushushu** - Feature enhancements, multi-language support, performance optimization

### Want to Contribute?

We welcome contributions! Here's how:

1. 🍴 Fork the repository
2. 🔨 Create a feature branch (`git checkout -b feature/amazing-feature`)
3. 💾 Commit your changes (`git commit -m 'Add amazing feature'`)
4. 📤 Push to the branch (`git push origin feature/amazing-feature`)
5. 🔍 Open a Pull Request

## 💬 Support & Feedback

### Get Help

- **📖 Documentation**: Check the docs listed above
- **🐛 Bug Reports**: [Submit an issue](https://github.com/CubeX-MC/FAWEReplacer/issues)
- **💡 Feature Requests**: [Open a discussion](https://github.com/CubeX-MC/FAWEReplacer/discussions)
- **📝 Logs**: Check `plugins/FAWEReplace/clean-log.txt` for debugging

### Common Log Locations

- **Plugin logs**: `plugins/FAWEReplace/clean-log.txt`
- **Server logs**: `logs/latest.log`
- **Progress file**: `plugins/FAWEReplace/progress.yml`

## 🌟 Acknowledgments

- **FastAsyncWorldEdit (FAWE)** - For providing the powerful async block editing API
- **Paper/Spigot** - For the excellent server platform
- **WorldEdit** - For the foundational world editing tools
- **Minecraft Community** - For feedback and support

## 📊 Statistics

- **Lines of Code**: ~2,000+
- **Supported Block Types**: 700+
- **Supported Entity Types**: 100+
- **Languages**: 2 (Chinese, English)
- **Documentation Files**: 9
- **Utility Scripts**: 4

---

**Made with ❤️ for the Minecraft community**

*Last Updated: October 7, 2025*
