# Clarity 首发验证与语言取舍（2026-10-18）

> 任务：task-4 / `CL-V01`，根 `PLAN.md` §5.9。
> 范围：**只做文档与声明对齐**，不修改玩法行为代码；
> **不改 Java 21 编译目标、不改 `jarGate`**（`build.gradle.kts` 的 `options.release.set(21)`
> 与门禁校验保持原样）。未执行的实服项一律不勾选。

## 0. 核对到的当前事实（源码/资源为准）

| 项 | 事实 | 依据 |
|---|---|---|
| 版本 | `1.0.0`（待首个正式 release） | `Clarity/build.gradle.kts` |
| 平台 | Paper 1.21+；`api-version: '1.21'`；**无 `folia-supported`** | `src/main/resources/plugin.yml` |
| 字节码/java | 全仓唯一的 Java 21 目标（`options.release.set(21)`，major 65）；`jarGate` 按 major 65 校验 | `build.gradle.kts`；`PLAN.md` §5.9 |
| 依赖 | 仅 `cubex-core`；无 SQLite、无 Adventure（Paper 自带 Adventure） | `build.gradle.kts` |
| bStats | ID `31800` | `ClarityPlugin.kt`（`BSTATS_PLUGIN_ID = 31800`） |
| 语言资源 | **没有** `lang/`、没有 `en_US.yml`/`zh_CN.yml`；命令反馈全部是英文硬编码 `§` 颜色字符串 | `src/main/resources/` 只有 `config.yml`、`plugin.yml`；`ClarityCommand.kt`/`ClarityService.kt` |
| 调度 | 玩家属性/效果/物品操作经 `player.scheduler`（Paper EntityScheduler）执行；bStats `Metrics` 自带 Folia 检测分支 | `ClarityService.kt:23-56`、`metrics/Metrics.java:94-116` |
| 文档 | `README.md`、`docs/release-checklist.md`；无 `CHANGELOG.md`/`REAL_SERVER_TEST.md` | 目录清点 |

## 1. `CL-V01` 语言（i18n）取舍

### 1.1 结论

**v1 不把 i18n 作为发布阻塞项，接受“仅英文硬编码管理命令反馈”**——但这是一个**有意识的取舍**，
不是“已支持国际化”。理由与边界：

- **存在玩家可见文本**：`clarity.use` 虽默认 `op`，但可授予非 OP；`ClarityCommand.kt` 的
  usage/错误/帮助（约 25 条）与 `ClarityService.kt` 的扫描/清理结果（约 20 条）都是用
  `sender.sendMessage("§…English…")` 直接发出的。因此**不能**说“没有玩家可见文本”。
- **文本受众是管理员**：全部输出都是清理工具的执行反馈/诊断，没有面向普通玩家的玩法文案；
  v1 的核心面（dry-run、黑名单、槽位回写、幂等清理）不依赖语言。
- **仓库规范允许**：`COMMAND_PERMISSION_GUIDE.md` 把 `clarity.use` 列为规范发布前的既有节点，
  并说明“待首个正式 release 的插件若要迁移它们，应在一个原子变更里同时修改实现、`plugin.yml`、
  README、语言帮助与测试”；换言之，迁移是可选的整体变更，不是仅补一个语言文件。
- **成本/风险**：引入 i18n 需要语言资源、把所有消息 key 化、占位符契约、`LanguageParityTest`
  级别的双语校验与验收，属于行为/文案改动——**超出本次文档任务边界**；硬塞半套会更糟。

**若用户要求中文服主体验 / 普通玩家可读，则 i18n 必须在首发前另立任务完成**，否则首发说明里
必须明确“命令反馈仅英文”。这是本决策唯一需要用户拍板的点（见 §4）。

### 1.2 如果以后要做 i18n，完成标准（先实现再承诺）

1. `src/main/resources/lang/{zh_CN,en_US}.yml` 走 `cubex-i18n`（MiniMessage、`<prefix>`、
   `lang-version` 键），所有 `sendMessage` 字面量迁入语言文件；代码中不再出现 `§` 颜色字面量。
2. 消息 key 分 `messages.*`/`ui.*` 或按命令域划分，沿用 `COMMAND_PERMISSION_GUIDE.md` §4 的颜色语义。
3. 语言文件 parity 测试：两份 locale 的 key 集合一致、占位符一致、代码引用的 key 都存在。
4. README 命令/权限/配置表保持与 `plugin.yml`、默认 `config.yml` 同步；更新 “仅英文” 边界说明。
5. 双语验收：分别在 `language: zh_CN` / `en_US` 下跑 help、usage 错误、scan/sweep/purge 输出。
6. 不改 Java 21 目标与 `jarGate`；新增资源不得把 Adventure 等服务器自带库打进 jar。

## 2. `CL-V01` 声明核对与本次修正

- **Folia 声明不符（已按事实收窄）**：`README.md` 头部有 `Folia-supported` 徽章，
  “运行要求”表写 `Folia | 走 EntityScheduler，Folia 安全`；但 `plugin.yml` **没有**
  `folia-supported: true`，而 Folia 会拒绝加载未声明的插件
  （[Paper 文档](https://docs.papermc.io/paper/dev/folia-support/)）。
  内部 `player.scheduler` 只是“按实体线程写”，不等于“已声明/已验证支持”。
  修正：移除 Folia 徽章；运行要求改为“未支持（`plugin.yml` 未声明，未在 Folia 验证）”；
  保留“内部按 EntityScheduler 设计”的事实描述，避免误导为已验证。
  `plugin.yml` **未改**（不添加声明）。
- **i18n 事实**：README 原本没有“已国际化”字样，因此不存在需要删除的虚假承诺；
  本次在“已知边界”补一条“命令反馈仅英文硬编码（v1 取舍，见 decision 文档）”，让服主不误期待。
- README 其余部分（命令表、权限、配置、已知边界）与源码核对一致：
  `clarity.use` 默认 op、别名 `clar`/`clarify`、范围枚举 `hand/inventory/equipment/ender/all`、
  默认 `dry-run: true`/`auto-clean-on-join: false` 等均与 `plugin.yml`/`config.yml` 一致。
- Java 21 编译目标与 `jarGate`：**未改**（发布检查单继续要求 major 65；不要为了让门禁过而降 release）。

## 3. `Clarity/docs/release-checklist.md` 仍无证据的项 + 可执行验证步骤

2026-10-18 盘点：该检查单**所有条目都还没有本轮证据**（历史证据见根 `REAL_SERVER_TEST.md`
§2.4/§2.7，但那是 2026-08-20 的旧包，且 §2.7 的样本构造本来就标着待执行）。按下面的步骤执行，
**在真的跑完并留下记录前不勾选**。

### 3.1 自动门禁（可先跑，记录命令与结果）

- [ ] `:Clarity:test` 全部通过且无意外 skipped
  → `.\gradlew.bat :Clarity:test --no-daemon`；记录测试数、失败/跳过数、日期。
- [ ] `:Clarity:clean :Clarity:build :Clarity:jarGate` 通过
  → `.\gradlew.bat :Clarity:clean :Clarity:build :Clarity:jarGate --no-daemon`；
  记录 `Clarity/build/libs/Clarity-1.0.0.jar`（不是 `*-plain.jar`）与 jarGate 的 major 65 结论。
- [ ] `:Clarity:shadowJar --rerun-tasks` 通过
  → `.\gradlew.bat :Clarity:shadowJar --rerun-tasks --no-daemon`。

### 3.2 JAR 人工确认（在最终 shadow JAR 上做，记录命令输出）

- [ ] `plugin.yml` 的版本/主类/`api-version: '1.21'`/命令/别名/`clarity.use` 正确
  → 用 JDK 的 `jar tf`/解包最终 jar 读 `plugin.yml`；确认 `${version}` 已展开为 `1.0.0`。
- [ ] bStats ID 仍为 `31800`，后台项目名与发布名称一致
  → 源码核对 `ClarityPlugin.BSTATS_PLUGIN_ID`；后台人工核对项目名（需 bStats 账号，属人工步骤）。
- [ ] JAR 内没有 `org/sqlite/native/**`（Clarity 不用 SQLite）
  → `jar tf` 后按前缀过滤；结果写“无此类条目”。
- [ ] JAR 内没有额外的 `net/kyori/**` 副本（不使用 Adventure 打包）
  → 同上；注意服务器自带 Adventure，不能出现打包副本。
- [ ] 最终 JAR 能读取默认 `config.yml` 与 `plugin.yml`（文件在 jar 根、可被插件加载）
  → `jar tf … | Select-String '^(config|plugin)\.yml$'`。

### 3.3 部署前与真人验收（全部未执行，不勾选）

- [ ] 备份测试服、玩家数据与 `plugins/Clarity`；记录当前黑名单与 dry-run 设置（步骤：复制目录 → 记录 config.yml 原文）。
- [ ] 记录 Paper/Folia、Java 实际版本；必须 Java 21（启动日志 / `java -version` 截图或文本）。
- [ ] 清除旧 Clarity JAR，只部署最终 shadow JAR（避免重复加载；确认 `plugins/Clarity*.jar` 只有一份）。
- [ ] 首次启动保持 `dry-run: true` + `auto-clean-on-join: false`，确认配置解析与 bStats 无错误
  → 看启动日志无异常；`/clarity player scan <测试玩家>` 只读输出。
- [ ] 用 scan 核对实际残留 id 后再配黑名单
  → 按根 `REAL_SERVER_TEST.md` §2.7 A/B/C 造样本（LevelTools PDC/lore、配置 `adapt:leftover`
     道具 modifier、无限时长再生/生命提升），确认 `/clarity reload` 后规则命中。
- [ ] 在 Paper 1.21+ 用测试玩家验证 scan、sweep、attr/effect purge 与全部物品范围
  → 逐条记录命令、目标槽位标签（`hand`/`equipment[helmet]`/`inventory[12]`/`ender[3]`）与写回结果；
    重点覆盖副手与四件盔甲、末影箱（根 `REAL_SERVER_TEST.md` §2.4.1–2.4.3）。
- [ ] 验证 `@s`、`@p`、`@r`、`@a`，并确认控制台与玩家执行结果一致
  → 每个选择器至少 1 条命令记录；控制台执行时按现有 usage 要求提供 target。
- [ ] dry-run 不修改任何状态；关闭 dry-run 后只清除显式黑名单命中，绝不触碰 `minecraft` 命名空间
  → 用 `/clarity player purge <玩家> attr minecraft` 之类反向验证（应被拒）；对比清理前后 NBT/属性快照。
- [ ] 停用/降级前保留配置；回滚 JAR 不会自动恢复已清除数据
  → 在清理前留玩家/物品数据快照；记录“不可逆清理”的备份路径。
- [ ] 若计划支持 Folia：先在 `plugin.yml` 添加 `folia-supported: true`，再在真实 Folia 验证
  进服延迟扫描与命令清理无线程错误（**当前不支持/未验证，不能先勾选**）。

## 4. 剩余证据与未决事项

- `CL-V01` 的全部实服项仍未执行；本记录只做“语言取舍 + 检查单证据盘点”，不替代实服验收，
  也不改变 `PLAN.md` §5.9 的未勾选状态。
- 待用户确认（1 项）：**v1 是否接受仅英文硬编码命令反馈**。建议接受（管理向工具、默认 OP、
  不影响清理正确性），并把 i18n 作为首发后独立任务；若要求中文体验，则必须在首发前另立
  i18n 任务（§1.2）。
- Folia：本次按事实收窄为“未支持/未验证”；若要恢复声明，先完成 `plugin.yml` 声明 + 真实
  Folia 验收（检查单最后一条），本次未做。
- 不得改 Java 21 编译目标与 `jarGate`：本次未改（`build.gradle.kts` 与门禁配置保持原样）。

## 5. 建议写入根 `PLAN.md` §5.9 的文本（由 Lead 决定是否落地）

```markdown
- [ ] **`CL-V01` 首发验证与语言取舍**：2026-10-18 已完成语言取舍与检查单证据盘点：
      v1 **接受仅英文硬编码管理命令反馈**（有玩家可见文本但全部为管理诊断；i18n 若要
      中文体验需另立任务，完成标准见决策文档），并确认 Java 21 目标/`jarGate` 不动；
      仍**未执行** `Clarity/docs/release-checklist.md` 的自动门禁与实服项
      （dry-run、清理范围/槽位、目标属性、正常/异常结束、不可逆清理备份）。
      决策与证据步骤见 [决策记录](Clarity/docs/decision-baseline-2026-10-18.md)。
```
