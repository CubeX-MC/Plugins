# REG-D04 / REG-D05：本轮框架取舍

2026-10-20 源码核对；本轮决定维持现有命令/菜单实现，不启动替换工程。
这是可选方向的已完成取舍，不宣称 Brigadier 节点或 Menu/InventoryButton 已迁移。

## REG-D04 命令

RegionsPlugin 通过 LifecycleEvents.COMMANDS 注册 RegionsCommand（BasicCommand）。现有
子命令已由服务层统一检查 authority/owner AND admin；RegionsCommandSuggestionsTest 和
MatchCommandPolicyTest 覆盖补全与参赛入口。当前缺陷没有证明需要强类型树才能解决。

采用原生 Brigadier 树可以提前提示参数类型，但同时要迁移整个 `/regions` 子命令图、
兼容现有别名/可选参数、保留权限过滤与控制台行为。当前验收的关键是比赛/装备/资金恢复，
本轮不承担这项语法兼容成本。后续出现无法靠当前补全/提示解决的明确玩家任务时，先以
只读子命令试点，保留旧语法并用命令/权限/补全回归和实服记录决定扩展。

## REG-D05 菜单

Regions 已使用 cubex-gui 的分页、ConfirmationState、ChatInputState 等共享能力；本地
RegionsHolder/View 与各菜单负责草稿 revision、按接收者语言、授权和场地/玩法导航。
完整换成 Menu/InventoryButton 将波及创建器、模板发布、玩法设置、活动大厅、结果页和
点击/拖动监听，不是只替换按钮类即可完成。

当前已有陈旧草稿拒绝、按玩家 locale 渲染、重载会话刷新和权限回归；没有确定的玩家收益
足以承担本轮大范围点击语义变更。因此保留本地协调层，继续把已证明可复用的无状态能力
放进 modules。以后新增独立菜单时可先用共享 Menu 试点，须验证 reload、迟到点击、拖动、
跨页、聊天取消与权限，不把整套迁移列为本轮发布前置。
