# Regions 首发候选数据基线（REG-B01）

2026-10-20 工作树候选；未发布、未创建 tag。最终候选 hash、内置资源及自动门禁见
[`../../verification/nonhuman-plan-2026-10-20/README.md`](../../verification/nonhuman-plan-2026-10-20/README.md)。

| 文件 | 版本键/值 | 兼容、迁移和恢复边界 |
|---|---|---|
| config.yml | config-version 4 | RegionBaseline 起点；无版本补 4，无低版本迁移步骤，不推测旧结构 |
| regions.yml | regions-version 4 | 同上；保存场地、revision、Source、规则/动作/名单等，不保存第二份托管资金/装备 |
| templates.yml | templates-version 2 | 1→2 有迁移；内置模板只在内存补缺，不覆盖服主条款 |
| lang/zh_CN.yml、en_US.yml | lang-version 12 | 完整 6→7→…→11→12；分别保留自定义翻译并补键；12 只替换与旧默认逐字相同的值（2026-11-30） |
| effect-escrow.yml | escrow-version 1 | ScopedEffectService 的持久化租约；重启恢复/归还，不把基础设施状态 shade 后各持一份 |
| combat-escrow.yml | escrow-version 1 | CombatGearStore 的玩家原装备/状态；唯一原物品来源 |
| race-escrow.yml、round-escrow.yml | escrow-version 1 | 竞速/轮次玩法复用 CombatGearStore 格式，独立文件隔离 |
| matches.yml | match-store-version 1 | 比赛恢复快照和每场地最后结果；引用 gear/funding，不复制实物或余额 |
| reward-funding.yml | funding-version 1 | Contract 奖励 lease、固定 UUID 收款人、operation id 与恢复进度；余额由 Contract 管理 |
| audit.yml | audit-version 1 | 场地、actor、动作、原因、details；有容量限制，不能替代经济 provider 对账 |

RegionBaselineTest 逐项核对 bundled 资源版本和完整迁移链；Templates/Lang migration、
CombatMatchCoordinator、MatchStore、RewardFunding、ScopedEffect、RegionAudit 等现有回归
负责读取、恢复与拒绝路径。新增基线断言已纳入全量 Regions 测试。

## 备份和回退

停服后完整备份 plugins/Regions、plugins/Contract、Vault provider 数据库和玩家/世界数据，
同时记录 jar hash、Lands/RuleGems/Contract/Vault/Paper/Folia/Java 版本。MigrationRunner
升级前备份只保护当次文件，不能替代整套恢复点。

先在隔离副本演练升级；核对 revision、模板自定义文本、未结 gear/effect lease、资金
operation id、比赛恢复与结果。迁移失败保持当前原文件/备份，修复原因后用同一条迁移链重试。
未来版本文件不降级改写；没有迁移步骤的旧 config/regions 不手改版本号假装兼容。

含未恢复装备或未决资金时不换旧 jar；禁止通过删 escrow/matches/funding 解锁。
回退采用同时间点 jar 与完整数据；如果外部付款/背包写入已经发生，先核账/恢复再开服，
不能只恢复 lease 后让系统再次交付。首发后任何结构改变须升版本、单向迁移并加自动测试。

真实 Lands、真人装备/比赛/资金与 Folia 验收仍按 Regions/PLAN.md §10.2，未被数据基线替代。
