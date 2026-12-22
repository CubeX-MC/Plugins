# StateCharge 发布检查单

## 自动门禁

- [ ] `:modules:cubex-core:test`、`:StateCharge:test` 全部通过且无 skipped。
- [ ] `:StateCharge:build` 通过。
- [ ] `:StateCharge:shadowJar --rerun-tasks` 与 `:StateCharge:jarGate` 通过。
- [ ] 部署的是 `statecharge-<version>.jar`，不是 `plain` JAR。
- [ ] 最终 JAR 包含插件主类、relocate 后的 Kotlin/FoliaLib 与所需 CubeX 模块。

## 部署前

- [ ] 备份测试服、经济数据和 `plugins/StateCharge`，保留 `states.yml` 与 `.bak`。
- [ ] 记录 Paper/Folia、Java、Vault 和经济 provider 的实际版本。
- [ ] 确认 `economy.account` 指向测试账户，并记录测试前双方余额。
- [ ] 启动日志无 migration、storage、Vault、线程或配置解析错误。
- [ ] `/sc admin reload` 返回成功；修改计费/flush 周期后确认新周期已生效。

## 首发数据基线（`SC-B01`，2026-10-18 登记）

2026-10-20：数据保护修复、存储与配置迁移自动回归、候选 hash 已登记于
[存储验证](storage-verification-2026-10-20.md)。下面保留的是实际服务端操作矩阵，
自动化通过不等于这些操作已由真人/真实 provider 完成。

基线明细、schema 与回退边界见
[`docs/decision-baseline-2026-10-18.md`](decision-baseline-2026-10-18.md)。首发锁定：

- `storage-version: 2`：`players.<uuid>.active` / `accrued` / `session-charged` / `guard`；
  四段均可缺省，旧 v2 文件缺 `session-charged` 仍可加载。
- `config-version: 2`（v1→v2 只补 `economy.account: ""`）；
  `lang-version: 2`（无语言迁移步骤，新增键靠 jar 内默认值兜底）。
- 数据文件：`states.yml` + `states.yml.bak` + 写盘临时文件；回退只认升级前备份。

以下保留为 **SC-V01 实际部署与故障演练矩阵**；SC-B01 候选登记与文件/迁移自动化已完成。
服务端探针调用独立 StateStorage 实例，不代替插件启动自禁用或计费效果的整条链路：

- [ ] 备份 `states.yml` 与 `.bak`，记录升级前后的存档内容。
- [ ] 放一份 v1 预购格式存档启动：明确告警、忽略、不误换算；首次写盘后 `.bak` 保留 v1 原文。
- [ ] 改坏主文件 → 重启从 `.bak` 恢复；主文件与 `.bak` 都改坏 → 启动自禁用且不覆盖磁盘。
- [ ] 运行服上主文件与 `.bak` 都改坏时执行 `/sc admin reload` → 失败但内存 active 状态保留
      （分别记录 dirty / 非 dirty 两种：dirty 时 reload 先 flush 可能自动修复主文件，不能只测一种）。
- [ ] 构造“v2 但无 `session-charged`”的存档 → 正常加载，升级前已开启的状态从 0 累计（预期）。
- [ ] 构造 `storage-version` 高于当前版本的存档：启动应拒绝且不覆盖；运行服 dirty 状态 reload
      也应拒绝，主文件与 .bak 不变且内存 dirty 状态保留（自动回归已通过）。
- [ ] `config-version: 1` 旧配置启动 → 补出 `economy.account: ""`、版本变 2、行为与升级前一致。
- [ ] 记录最终 jar 名称、SHA-256、Paper/Folia/Java/Vault/provider 版本。

## 2026-10-18 隔离实服冒烟（部分证据，`SC-V01`）

环境：隔离 Paper 26.1.2-53 / Java 25.0.2（另跑 Paper 1.18.2 矩阵），完整套件（Vault 1.7.3-CMI +
CMI 9.8.7.5）与对照套件（仅 LuckPerms + Vault、无经济 provider）。详见
`verification/server-smoke-2026-10-18/report.md`。

- [x] 完整套件：StateCharge 启用成功、`/statecharge admin reload` 返回“重载完成”、干净停服。
- [x] **修复冒烟发现的真实缺陷（2026-10-18）**：Vault 在、经济 provider 缺席时 `abortEnable`
  触发关闭链，旧 `disablePlugin()` 无条件访问未初始化的 `service/scheduler`，抛出
  `IllegalStateException: service not initialized` → `Failed during plugin disable.` 栈。
  现改为按实际初始化状态清理（`runDisableCleanup`，未构造直接返回），新增
  `StateChargePluginLifecycleTest` 两条回归（未初始化 / 仅有 scheduler 的半初始化状态）；
  修复后 `:StateCharge:test :StateCharge:build :StateCharge:jarGate` 通过，
  候选 jar `statecharge-0.1.0.jar` SHA-256 `BE907C32ABD1D9DBAD27DFCC66D26D52EC399D99BEC6B72E18F2A3D18955FE48`。
  **本修复需在最终候选包上重跑一次“Vault 在、无 provider”冒烟确认无异常。**
- [x] `/sc` 别名为第三方（CMI）动态命令抢占：`/statecharge` 不受影响；README 已注明，
  命令文档不再假设 `/sc` 一定可用。
- [ ] 仍未覆盖：真实经济 provider 的余额/保险/离线计费、Folia 多区域、Regions 交叉
  scale/fly、provider 崩溃/reload/停服恢复（见下方真人验收与 `SC-B01` 数据基线项）。

## 真人验收

- [ ] 完成 [`../REAL_SERVER_TEST.md`](../REAL_SERVER_TEST.md) 的 Paper 流程。
- [ ] 在真实 Folia 完成计费、切换、reload、跨区和重登流程，无线程违规。
- [ ] 与 Regions 交叉开启/关闭 scale 与 flight，两种退出顺序都不覆盖另一方效果。
- [ ] 模拟 Vault provider 抛错/拒付，状态被关闭且无重复扣款。
- [ ] 损坏 `states.yml` 时从 `.bak` 恢复；两者都损坏时 reload 失败并保留运行中状态。
- [ ] 正常停服、重启与一次可控异常终止后，在线时长、累计金额和效果恢复符合预期。

所有阻断项修复并记录证据后，才创建首发标签。
