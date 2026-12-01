# 资源包格式 17 → 18 源码变更与迁移完整性对比

> 基于 Minecraft 官方源码提交差异 `1.20.2-pre1@mojmap..1.20.2-pre2@mojmap`（对应参考仓库 `9a2a68164..141f21719`）建立。

---

## 一、 变更背景与官方定位

在官方发布日志中，1.20.2-pre2 的技术改动仅记录了一句话：
> *"The resource pack version was updated to 18 to account for the new UI icons introduced in the previous pre-release."*
> （资源包版本更新为 18，以核算上一预发布版 1.20.2-pre1 中引入的新 UI 图标。）

在此之前，行业 Wiki 与历史调研普遍记录为「*此版本仅提升格式号，没有与资源包内容相关的条目*」。然而，通过直接对比 `1.20.2-pre1` 到 `1.20.2-pre2` 的完整客户端源码（共 40 处客户端文件变更），我们得以复原格式 18 引入时的完整上下文。

---

## 二、 完整源码变更清单（按领域分类）

### 1. 核心版本与格式号常量
* **`client/net/minecraft/SharedConstants.java`**：
  * `RESOURCE_PACK_FORMAT`：`17` → `18`
  * `WORLD_VERSION`：`3572` → `3573`
  * `SNAPSHOT_NETWORK_PROTOCOL_VERSION`：`148` → `149`
  * `VERSION_STRING`：`"1.20.2-pre1"` → `"1.20.2-pre2"`
  * `getProtocolVersion()`：`0x40000094` → `1073741973` (`0x40000095`)
* **`client/net/minecraft/DetectedVersion.java`**：
  * `this.resourcePackVersion`：`17` → `18`
  * `this.worldVersion`：`DataVersion(3572, "main")` → `DataVersion(3573, "main")`

---

### 2. 客户端界面与语言本地化键（直接影响资源包）
在 1.20.2-pre2 中，Mojang 重构了若干设置界面的按钮文本与标题的语言键规范（修复 MC-261119 等）：

| 涉及类文件 | 变更前（格式 17 / pre1） | 变更后（格式 18 / pre2） | 变更性质 | 影响分析 |
|---|---|---|---|---|
| `CommonButtons.java` | `Component.translatable("options.accessibility.title")` | `Component.translatable("options.accessibility")` | 键名重命名 | 欢迎界面快捷无障碍按钮。旧包若提供带 `.title` 的自定义翻译将无法匹配。 |
| `OptionsScreen.java` | `Component.translatable("options.accessibility.title")` | `Component.translatable("options.accessibility")` | 键名重命名 | 选项主屏无障碍按钮。统一移除了顶级入口按钮的 `.title` 后缀。 |
| `OptionsScreen.java` | `Component.translatable("options.chat.title")` | `Component.translatable("options.chat")` | 键名重命名 | 选项主屏聊天设置按钮。同上，统一改为基础键名。 |
| `LanguageSelectScreen.java` | `Component.translatable("options.language")` | `Component.translatable("options.language.title")` | 键名重命名 | 语言选择子界面标题。将子界面的 Screen Title 规范为 `.title` 后缀，避免与主屏按钮混淆。**注意**：本 patch 未改动 `OptionsScreen.LANGUAGE`——选项主界面语言按钮仍读 `options.language`，该旧键在格式 18 依然存活，不能删除。 |
| `VideoSettingsScreen.java` | `Component.literal(monitor.getMode(n).toString())` | `Component.translatable("options.fullscreen.entry", ...)` | 格式化文本替换为本地化键 | 全屏分辨率显示改为本地化键，接受 4 个参数（宽、高、刷新率、色深）。 |
| `CommandSuggestions.java` / `Screen.java` | `Component.translatable("narration.component_list.usage")` | `narration.suggestion.usage.{cycle,fill}.{hidable,fixed}`（共 4 组） | 新增旁白本地化键 | 针对命令建议列表细化了 4 种无障碍语音播报文案（修复 MC-264759）。 |

---

### 3. UI 图标与探险家地图（官方 bump 18 的触发源）
* **背景**：1.20.2-pre1 加入了制图师新出售的 7 种群系探险家地图（沼泽、丛林、热带草原等村庄与神庙地图），并在 `textures/map/map_icons.png` 中添加了对应的图钉标记。
* **现状分析**：由于 pre1 漏改了资源包格式号，pre2 补升到 18。但此时（1.20.2 阶段）`map_icons.png` 依然作为单张大图集存在，并未拆分成单独的 Sprite 文件（直至 24w11a / Format 30 引入 `splitMapIcons` 时才正式解耦至 `textures/map/decorations/`）。

---

### 4. 底层图形与图片内存分配（健壮性优化）
* **`client/com/mojang/blaze3d/platform/NativeImage.java`**：
  * **内存分配校验**：构造函数新增 `this.pixels == 0L` 检查，失败时抛出带有尺寸和通道数的显式 `IllegalStateException`，防止底层静默崩溃。
  * **垂直翻转（`flipY()`）防爆栈**：原先使用栈内存 `MemoryStack.stackPush()` 分配行扫描缓冲区，在截取超过 16384 像素的超宽截图时会导致 `OutOfMemoryError: Out of stack space`（MC-235762）。pre2 将其改为直接在堆外分配 `MemoryUtil.nmemAlloc(n2)` 并在 `finally` 块中通过 `nmemFree` 释放。
* **`client/com/mojang/blaze3d/platform/GLX.java`**：
  * 初始化时增加 `GLFWNativeGLX.setPath((FunctionProvider)GL.getFunctionProvider())`，增强特定平台下的窗口初始化兼容。

---

### 5. 交互控件、配方书与搜索树（客户端运行时逻辑）
* **`RecipeBookComponent.java` / `RecipeCollection.java`**：
  * 彻底回滚了 pre1 中的前缀匹配逻辑（该逻辑导致了非英语语言与复合词搜索失效 MC-265237、MC-265241 以及错误展示不可合成配方 MC-265243）。
  * 重新挂接回 `SearchRegistry.RECIPE_COLLECTIONS` 的 `FullTextSearchTree`。
* **`MultiLineEditBox.java`**：
  * 调整 `mouseClicked` 调用顺序，优先判断 `withinContentAreaPoint`，修复 `AbstractScrollWidget` 导致的点击移动光标失效问题（MC-262754）。
* **`CommandSuggestions.java` / `ChatScreen.java` / `AbstractCommandBlockEditScreen.java`**：
  * 增加 `allowHiding` 状态位与 Tab 键交互控制，允许在命令方块输入框中正常使用 Tab 键换行或切焦（MC-206182）。

---

### 6. 网络协议与实体同步（网络层变动）
* **删除 `ClientboundAddPlayerPacket.java`**：
  * 玩家实体的生成逻辑完全并入通用的 `ClientboundAddEntityPacket`，删除了独立的玩家生成包，协议版本号相应 bump。
* **`ClientPacketListener.java` / `ClientLevel.java` / `RemotePlayer.java`**：
  * 优化远端玩家与实体的网络位置平滑插值（修复刚进入视野面朝南方、矿车与船抖动等问题）。

---

## 三、 对比 ViaResourcePack 项目的迁移实现与完整性评估

根据上述完整的源码差异，对 ViaResourcePack 当前的实现进行逐项对比审计：

```mermaid
graph TD
    A["17 → 18 差异事实"] --> B["格式号与版本路由"]
    A --> C["历史切片职责隔离 (16/17 vs 18)"]
    A --> D["语言键重构 (options.*)"]
    A --> E["探险家地图大图 (map_icons)"]
    A --> F["非资源包逻辑 (代码/网络协议)"]

    B --> B1["已完整实现 (PackFormatHistory & Route)"]
    C --> C1["严格逐级分工 (16 切图 / 17 紧凑手柄 / 18 只管语言键)"]
    D --> D1["已实现 (migrateOptionLanguageKeys)"]
    E --> E1["符合红线 12 (A 类新增，不伪造像素)"]
    F --> F1["无需迁移 (属于游戏引擎与协议变更)"]
```

### 1. 已完整实现的项
1. **格式生命周期与路由（`PackFormatHistory`）**：
   - 项目正确将 18 登记为已发行节点，正确支持从旧格式向 18 及更高现代目标演进的单向拓扑路径。
2. **格式 16 / 17 / 18 严格逐级分工**：
   - 经由格式 15 升至 18 时，流水线严格按节点推进：16 完成经典 GUI 图集、`checkmark`、`villager2` 与 200×20 宽手柄切分，17 完成 8×20 紧凑手柄降维，18 仅执行本版本的选项语言键重构，不跨节点回补前代规则。

---

### 2. 发现的缺失项（缺口分析）
* **缺口：语言键名重构（C 类静默失效）**：
  - **事实**：`1.20.2-pre1..1.20.2-pre2` 源码明确修改了以下 3 个核心界面的按钮/标题绑定：
    - `options.accessibility.title` → `options.accessibility`
    - `options.chat.title` → `options.chat`
    - `options.language` → `options.language.title`
  - **现状**：项目当前在 `case 18` 中没有针对语言文件的键名映射转换。
  - **影响评估**：
    - 若旧包在 `assets/minecraft/lang/*.json` 中提供了自定义汉化或美化文案（例如将 `options.chat.title` 汉化为“聊天设置”，或将 `options.accessibility.title` 汉化为“无障碍辅助”），在 1.20.2（格式 18+）中，原版客户端读取的是不带 `.title` 的新键名，导致旧包的自定义文案**静默失效并回退到原版默认文案**。
    - 反之，语言界面的标题改为了 `options.language.title`，旧包仅提供的 `options.language` 也会静默失效。
  - **结论**：完全符合 AGENTS.md 红线 12 “只迁移旧包既有内容的定义变更”，应在格式 18 的迁移中增加此三项语言键的重写转换。

---

### 3. 判定为无需迁移的项
1. **探险家地图图标（`map_icons.png`）**：
   - 官方提升至 18 的理由虽为探险地图图标，但 1.20.2 阶段它依然是未拆分的大图集。
   - 新增图标属于新版本新特性（A 类新增）。旧包若未画新图标，原版会自然由默认贴图兜底，模组绝不能凭空在大图上伪造像素（符合红线 12）。该资产直到 Format 30 拆分独立 Sprite 时才需要由模组执行裁剪迁移。
2. **代码级内存、控件与网络修复**：
   - `NativeImage.flipY()` 堆外内存防爆栈、`RecipeBook` 回滚、`MultiLineEditBox` 光标点击、`ClientboundAddPlayerPacket` 移除等，均属客户端引擎逻辑与网络通信，不属于资源包定义与文件格式范畴，模组不应亦无需对此介入。

---

## 四、 结论与落地成果

* **完整性判定**：
  - **GUI 纹理与精灵切片**：**由 16 / 17 逐级节点完整承接**（18 节点保持职责纯粹）。
  - **语言本地化键**：**已落地实现**（已支持 `options.accessibility`、`options.chat`、`options.language.title` 的平滑迁移与旧无用键清理）。
* **实现方案**：
  在 `IntermediatePackUpgrades.case 18` 中调用 `migrateOptionLanguageKeys(workspace)`，对全包 `assets/*/lang/*.json` 按键的消费方事实区分两种处置：
  - **真死键（迁值后删除）**：`options.accessibility.title`→`options.accessibility`、`options.chat.title`→`options.chat`——vanilla 各处统一去 `.title` 后缀，旧键不再被任何界面读取；目标现代键已存在时保留目标键并清理旧键，不存在时迁移原值并清理旧键。
  - **拆键派生（旧键保留）**：`options.language`→`options.language.title` 仅是标题消费方拆出，选项主界面语言按钮仍读旧键——旧键必须保留，仅在 `.title` 不存在时用旧值派生标题键，删除旧键会让按钮自定义文案静默回退原版。
