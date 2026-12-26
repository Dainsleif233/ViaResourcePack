# Format 63 → 64 源码级变更分析（1.21.7-rc1 → 1.21.7-rc2）

> 依据 `refer/diff/63-64.patch`：1 文件 = 1 修改，1 hunk，+1/−1，全部位于 `net/minecraft/client/**`。
> 版本锚点：`net/minecraft/client/multiplayer/chat/report/ReportEnvironment.java` 补丁 :41「1.21.7 Release Candidate 1」→「1.21.7 Release Candidate 2」。
> 快照比对：1.21.7-rc1 客户端 JAR sha1 `fe914f4f60698ca4e494af61b24a94ed1b341a63`（29,522,539 B，`{resource 63, data 80}`，world 4436）→ 1.21.7-rc2 sha1 `815969764933fcd1a8ccb80308f05d0c965d8f06`（29,522,966 B，`{resource 64, data 81}`，world 4437）；两个 sha1/size 与官方 version manifest 一致。

## 核心结论

1. **本节点没有任何资源包可见的契约变化**：唯一的源码变更就是 `ReportEnvironment.getClientVersion()` 的版本字符串（RC1 → RC2）。
2. 资产差分：`assets/**` 条目 9732 → 9732，**新增 0 / 删除 0 / 变更 0** —— 两端 `assets/` 逐字节一致。
3. 整个客户端 JAR 26530 条目对 26530，**无增删**；1222 个条目的字节变化全部在 `assets/` 之外：`data/**` 1205（结构 NBT 等，随 data 80→81）、13 个混淆 `.class`、`META-INF` 3（JAR 签名）、`version.json`。这些都不是资源包消费的内容。
4. **当前实现没有 `case 64`（也没有 `case 63`）**，`IntermediatePackUpgrades` 走 `default` 原样通过；`PackFormatHistory.FORMATS` 含 64。本节点无需迁移，pass-through 即完整实现，见 §4/§5。
5. 63 节点的待办（`rendertype_clouds.vsh` 回退、`player_head` special 类型）属于 [format-62-to-63](../format-62-to-63/README.md) 的范围；按红线 14，本节点不为 63 的缺口做处理。

## 1 版本跃迁与文件分组

补丁只有 1 个文件：

| 分组 | 数量 | +/− | 内容 |
|---|---|---|---|
| `multiplayer/chat/report/` | 1 | +1/−1 | `ReportEnvironment.getClientVersion()` 的版本字符串 |

### 1.1 快照与资产差分

用两个官方客户端 JAR 全量解包后逐条目 sha1 比对：

- 总条目 26530 → 26530：**新增 0 / 删除 0 / 变更 1222**。
- 其中 `assets/**` 9732 条：**新增 0 / 删除 0 / 变更 0**。
- 其余 1222 条：`data/**` 1205（试炼密室、村庄、海底神殿等结构 NBT 的数值修正，属服务端/数据包内容，随 data 版本 80→81）、混淆 `.class` 13 个、`META-INF/{MANIFEST.MF,MOJANGCS.RSA,MOJANGCS.SF}`（JAR 签名）、`version.json`（id/name/protocol/world_version/pack_version/build_time）。

说明：`.class` 的字节变化不等于源码语义变化 —— 源码差分（映射后的补丁）只显示版本字符串一处；JAR 重新构建/混淆会让类文件字节不同。对资源包而言，判定依据是 `assets/**` 的逐字节一致。

## 2 变更分类与红线 12–14 判定

| 变化 | 类 | 红线判定 | 需要迁移 |
|---|---|---|---|
| 版本字符串 RC1 → RC2 | 内部 | 不改变资源文件的路径、字段或加载语义 | 否 |
| `data/**` 1205 个 NBT | 数据侧 | 资源包不消费 | 否 |
| 13 个 class / `META-INF` 签名 / `version.json` | 内部 | 不影响资源包契约 | 否 |
| `assets/**` | 无变化 | — | 否 |

## 3 子文档索引

本节点只有单一文档，没有子文档。

## 4 迁移实现对比

- `PackFormatHistory.FORMATS` 含 64（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:21`）。
- `IntermediatePackUpgrades` 的 switch 没有 `case 64`（也没有 `case 63`），落到 `default: break`（原样通过；见 `core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java:277-279`）。
- `src/test` 没有 64 的测试；本页建立前 `docs/diff/README.md` 也没有 63→64 行。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| 版本字符串 | 内部 | 不需要 | pass-through（无需 case） |
| assets 无变化 | — | 不需要 | 无需迁移 |

### 4.1 结论：完善

本节点没有任何需要迁移的资源契约变化，pass-through 是正确且完整的实现；不存在旧包作者资源被静默破坏的场景，因此也没有告警缺口。

## 5 完善方案

- **P0（必做）**：无代码改动，不需要 `case 64`，也不需要 64 的单测。
- **P1（文档）**：在 `docs/diff/README.md` 登记 `63 → 64` 索引行（本页完成后已登记）。
- **P2（可选）**：与 62 相同，若要回归保护，可为「未处理节点原样通过」加通用测试，而不是 64 专属规则。
