<div align="center">
  <h1>StateCharge</h1>
  <p>按实际开启时长计费的玩家状态插件</p>
  <p>
    <img src="https://img.shields.io/badge/Java-21%2B-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 21+">
    <img src="https://img.shields.io/badge/Paper-1.21%2B-5D8AA8?style=flat-square" alt="Paper 1.21+">
  </p>
</div>

按**实际开启时长**计费的玩家状态插件：变小、变大、飞行等状态由玩家自己开关，开着才扣钱。

## 它怎么工作

- 玩家在交易页里点一下就**开启**某个状态，再点一下**关闭**。
- 开启期间按费率从 Vault 扣钱；**关闭即停止计费**，并立刻结算不足一个周期的零头。
- 关闭提示报的是**本次开启到关闭累计扣掉的总额**，不是刚结算的那点零头 ——
  开了一小时的状态中间已经按周期扣过很多次，只报最后一次会让玩家以为整段就这么便宜。
  玩家只为真正开着的时间付钱。
- **离线不计费**。开关状态保留，重新上线接着算。
- 收上来的钱**转进 `economy.account` 配置的账户**，不是凭空销毁 —— 服务器经济可以做内循环。
- **余额保险**：余额跌破玩家自设的阈值时，自动关掉他全部收费状态，防止忘关被扣干。
- `scale` 与 `allowFlight` 使用玩家 PDC 中的 CubeX lease 栈；和 Regions 重叠、以任意顺序退出时，
  只移除自己的层，不会把另一插件仍持有的体型或飞行权限重置掉。

> 玩家**不预购时长**。没有"买 3 小时"这种概念，也就没有囤时长、没有到期提醒。

## 命令

| 命令 | 说明 |
|---|---|
| `/sc` | 打开交易页（最常用） |
| `/sc help [命令]` | 查看自己能用的命令；写命令名则只看那一条 |
| `/sc list` | 列出全部状态与费率 |
| `/sc status` | 自己开着的状态 + 当前余额保险 |
| `/sc toggle <状态>` | 开/关一个状态 |
| `/sc on <状态>` / `/sc off <状态>` | 明确地开/关（已经是目标状态时不动） |
| `/sc guard <金额\|off>` | 设置余额保险；`off` 恢复配置默认值 |
| `/sc admin off <玩家> [状态]` | 关掉某在线玩家的状态 |
| `/sc admin reload` | 重载配置、语言与存档 |

`/sc` 与 `/statecharge` 等价。

> **`/sc` 别名可能被别的插件抢占**：Bukkit 命令表按注册顺序解析，CMI 等插件会动态注册 `/sc`。
> 2026-10-18 隔离 Paper 26.1.2 实测：装 CMI 时 `/sc ...` 落到 CMI、StateCharge 的 `/statecharge ...`
> 一切正常。遇到这种情况请统一用 **`/statecharge`**（权限与行为完全相同）。

## 交易页

一状态一按钮，**只显示玩家有权限的状态**（状态的 `permission` 为空则所有人可见）。
开着的状态会发光，lore 显示费率。右下角的盾牌是**余额保险**：点击后在聊天栏输入金额，
输入 `clear` 恢复默认、`cancel` 取消。

## 配置要点

费率由两个字段合成：`price` / `unit-seconds`，读作"每 `unit-seconds` 秒收 `price`"。
例如 `price: 100, unit-seconds: 1800` 就是每 30 分钟 100 块，开 10 分钟收 33.3 块。

```yaml
billing:
  # 多久结算一次。调小扣费更细,但每周期每个开着状态的在线玩家都要走 Vault(扣款 + 入账)。
  interval-seconds: 60
  # 余额保险默认阈值,0 = 不设。玩家可自行覆盖。
  default-guard: 0.0

economy:
  # 玩家付的钱转到哪个账户。留空 = 直接销毁。
  #   uuid:<uuid>     按 UUID 精确指定玩家账户(最稳)
  #   name:<名字>      名字原样交给 Vault,由经济插件认账户
  #   <玩家名>         先把名字解析成 UUID 再入账
  #   bank:<名字>      Vault 的 bank 账户(需要经济插件支持 bank)
  account: ""

states:
  small:
    price: 100.0        # 每 unit-seconds 的价格,0 = 免费
    unit-seconds: 1800
    permission: ""      # 非空时,交易页只对有该权限的玩家显示这个状态
    conflict-group: scale   # 同组同时只能开一个
    icon: RABBIT_FOOT       # 交易页图标
    effect:
      type: scale
      scale: 0.5
```

只想开"随地大小变"就把 `states.fly.enabled` 设成 `false`。
`small` 与 `giant` 同属 `scale` 互斥组，不会叠加成怪尺寸。

### `economy.account` 的三种玩家账户写法怎么选

| 写法 | 适用 | 代价 |
|---|---|---|
| `uuid:<uuid>` | **拿得到 UUID 就用它** | 无。不解析、不依赖 profile 缓存、不受改名影响 |
| `name:<名字>` | **从不登录的虚拟银行账户** | 插件无从核对钱进了哪个账户，以经济插件的判断为准 |
| `<玩家名>` | 想让启动日志核对具体账户 | 依赖服务器的 profile 缓存 / profile 查询 |

`name:` 是把名字**原样交给 Vault 的 name 重载**，由经济插件用它自己的 name↔账户映射去认
（EssentialsX、CMI 都维护这样一张表）。账户从不登录也没关系 —— 这条路径根本不需要 UUID。

裸名字写法会在启动时解析：在线玩家 → 服务器 profile 缓存 → profile 查询（在线模式下会去
LittleSkin / Mojang 查一次，查到后服务器自己会记进 `usercache.json`）。查不到时 Bukkit 不会失败，
而是**凭名字编造**一个离线 UUID —— 那是另一个账户。插件把这个编造算法复刻了一份做比对，
识别出来就拒绝入账并报错，**不会**把钱转进幽灵账户。解析成功时启动日志会打出 UUID 并提示你抄回配置。

账户不可用时插件照常启动、照常扣钱，但每笔扣款都会记一条 WARNING —— 那些钱确实丢了。
修好配置后 `/statecharge admin reload` 会重新解析，不必重启服务器。

## 前置

- **Vault** + 任一经济提供方。**缺少会直接自禁用**（记 WARNING，不是报错）。
- Paper 1.21+（`plugin.yml` 的 `api-version: '1.21'` 由服务端强制；体型走现代 `Attribute.SCALE` API），Java 21 运行；已在 26.4.1（ALPHA 构建）上检查启动、部分控制台指令与重载。

## 已知边界

- 扣款失败时该状态会被**强制关闭**，已经用掉的那段时间收不回来，控制台记 WARNING。
- 扣款成功但入账 `economy.account` 失败时**不退款**：玩家已经用掉了服务，退款等于白送。
  这笔钱确实消失了，控制台按笔记 WARNING 供对账。
- 免费状态（`price: 0`）不参与结算，也不受余额保险影响。
- 管理员关闭状态需要玩家**在线**——移除体型/飞行效果要作用在实体上。
- `states.yml` 未来或无效版本会阻止读取及保存，重载失败时保留未保存的内存状态；普通文件损坏可从
  `.bak` 恢复，修复主文件不会用坏文件覆盖有效备份。版本与回退步骤见
  [数据验证](docs/storage-verification-2026-10-20.md)。

## 发布验证

自动门禁与部署检查见 [`docs/release-checklist.md`](docs/release-checklist.md)，真人测试步骤见
[`REAL_SERVER_TEST.md`](REAL_SERVER_TEST.md)。Paper 与 Folia 都必须完成对应流程后再部署生产服。
