# SC-B01 数据基线与保护验证

2026-10-20 工作树，风险 R3。存档/config/lang 仍为 2/2/2；本轮不改变计费与经济路由。
最终候选 SHA-256、构建测试与隔离 Paper 结果统一见
[`../../verification/nonhuman-plan-2026-10-20/README.md`](../../verification/nonhuman-plan-2026-10-20/README.md)。

## 已修复并验证

先增加回归，旧实现 20 项 StateStorageTest 中 5 项失败：未来版本+旧备份、无 players 的版本
校验、dirty reload 覆盖、reload 保存失败吞错、修复主文件时覆盖好备份。随后修改实现，
存储回归全部通过。另补 config v1→v2 保留价格/指定账户、升级前原文备份及重复运行测试。

- load 在检查 players 之前严格读取整数版本；仅允许 1/2，无版本按 v1。
  未来/无效版本即失败，绝不偷偷回退旧备份，失败保留内存。
- 每次 dirty 保存先检查现有主文件。若已换成未来格式，保存/reload 都失败，主文件与 .bak
  原文保留，dirty 内存不丢失；reload 不再用会吞掉 IO 错误的 close 代替 flush。
- 主文件普通 YAML/条目损坏可读 .bak；后续修复主文件时保留最后有效备份。
  主文件与备份都坏且无可用内存时拒绝读取；运行中 dirty 内存可在 flush 成功后修复主文件。
- 写盘使用同目录唯一临时文件、atomic replace（不支持时 replace），失败清理临时文件。
- v1 预购记录明确警告且不折算；第一次写 v2 前 .bak 保留 v1 原文。
  v2 缺 session-charged 仍正常读取，从零累计，不提升格式版本。

## 基线与回退

`states.yml` v2 的四段仍为 active 列表、accrued long 秒数、session-charged double 金额、
可选 guard double。金额跨重启遵循 double 精度；保存窗口内的进度仍可能在异常终止时丢失。
config 1→2 仅补 economy.account 空串，显式账户保留；lang 2 由磁盘值优先/内置默认兜底，
没有语言版本迁移链。初始基线明细见 decision-baseline-2026-10-18.md §2，
其中关于未来版本 dirty reload 的风险已被本次修复替代。

停服后完整复制 plugins/StateCharge、states.yml.bak、Vault provider 数据库和玩家/世界数据，
记录候选 hash 与运行时版本。回退旧计费模型必须恢复引入 v2 前的整套备份；不能只换旧 jar
读取 v2，也不按比例猜测 v1 预购时长。不可用的备份保留供检查，不清空文件强行启动。

自动化与文件服务探针覆盖数据兼容和故障保全；真实属性/飞行、Vault 余额、跨区、Folia、
真人界面与可控进程崩溃仍在 SC-V01。SC-B01 的候选数据登记不代替这些验收。
