# ECO-L01 文件日志生命周期修复（2026-10-20）

R3 文件资源/归档修复，来自本轮全仓隔离冒烟；未改事件税、资金、SQLite 或配置格式。
开工时已有 ECO-C01 的事件税 WIP 原样保留，无提交或推送。

## 复现与根因

首轮 Paper 26.1.2 的 A/B 两轮中，启用和关闭各出现一次 `Could not rename the log file.`。
这是 2026-10-18 及更早 REAL_SERVER_TEST 已记录的旧问题。
首次 `loadConfiguration()` 的日志阶段已经打开 handler，随后 enable 再调用一次初始化并轮转
仍被前一个 handler 持有的 `latest.log`。新 handler 覆盖字段，前一个未关闭；Windows 不能改名，
关闭阶段也只释放最后一个 handler。

## 修复与保全

- 首次配置加载负责唯一 handler；删除 enable 的重复初始化，初始化本身也防止重复打开。
- 在配置加载前绑定清理，避免后续启用阶段失败时遗留已经打开的 handler。
- file-logging 从关变开时先归档关闭后的文件；正常 reload 不新增 handler。
- 同一分钟内已有 `.log` 或 `.log.gz` 时使用递增后缀，不覆盖既有归档。
- 压缩失败保留未压缩文件，不继续删除恢复来源。

既有 `file-logging` 设置、日志目录和 gzip 格式不变；无需迁移。回退旧 jar 会重新引入重复 handler
问题，恢复时保留全部原始/压缩日志，不用删除历史日志来消除错误。

## 验证

`FileLoggerLifecycleTest` 使用真实 FileHandler 和临时磁盘文件，覆盖重复初始化只保留一个 handler、
关闭后释放锁/生成可解压日志、关/开重载、同分钟三份归档各自保留内容。新增 **2 项**。

- 定向测试及 `:EcoBalancer:build :EcoBalancer:jarGate` 通过。
- 随后未带 `--tests` 的全仓 `build jarGateAll` 通过：EcoBalancer **13 类 / 90 项**，
  failures/errors/skipped 为 0。注意带测试过滤器的 build 不代表完整测试，本轮已另跑完整门禁。
- 最终隔离 Paper 26.1.2-53 / JDK 25.0.2，Vault + CMI，A/B 两轮启动、`/eb reload`、停服均通过。
  真实探针确认各只有一个 handler；两轮 ERROR/SEVERE/Exception 过滤结果均为 0，
  并解压检查停服归档中的探针 marker 与无遗留 `latest.log.lck`。

最终 `EcoBalancer-1.2.1.jar` SHA-256：
`45284AEAF9F5E17D856AE095CF399929287C4C5BFC9F4AE0E01100DF9111231B`。

完整前后对照及复跑入口见
[`verification/framework-progress-2026-10-20`](../../verification/framework-progress-2026-10-20/README.md)。
本项不补齐 ECO-C01 的真实死亡税/余额/Folia 验收；压缩 I/O 异常的保全分支未在真实服做磁盘故障注入。
