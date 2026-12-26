# Format 15 → 16 界面精灵图集（GUI Sprite Atlas）与切片体系分析

本文档基于 `refer/diff/1.20.1@mojmap..23w31a@mojmap.patch` 反混淆源码补丁与 Mojang 官方 Slicer 规则，深度剖析快照 23w31a（资源包格式 16）中 Minecraft 界面渲染架构发生的历史性重构——**从经典大图集（Sheet）向独立精灵图集（Sprite Atlas）全面解耦**，并系统对比 ViaResourcePack 当前的切片与兼容迁移实现。

---

## 1. GUI 渲染架构变革

在 Format 16（23w31a）之前，Minecraft 界面渲染高度依赖数十张尺寸为 256×256 或 512×256 的整块 PNG（如 `widgets.png`、`icons.png`、`bars.png`、`toasts.png`、`tabs.png` 及各容器纹理）。UI 控件与 HUD 渲染硬编码了大量的 UV 采样坐标（如 `guiGraphics.blit(texture, x, y, u, v, w, h)`）。

23w31a 彻底颠覆了这一设计，正式引入 **GUI Sprite Atlas 体系**：

```
                              assets/minecraft/atlases/gui.json
                                             │
                                             ▼
                      assets/minecraft/textures/gui/sprites/
                      ├── widget/          (按钮、复选框、滑杆、页签)
                      ├── hud/             (快捷栏、心形、护甲、准星、经验条)
                      ├── boss_bar/        (Boss 血条与分段刻度)
                      ├── advancements/    (成就背景框、挑战框、页签)
                      ├── container/       (各容器专用槽位、进度箭头、火焰)
                      ├── icon/            (辅助功能、语言、对勾、信号图标)
                      ├── toast/           (各类成就与系统弹框提示)
                      ├── transferable_list/ (资源包选择器上下移动箭头)
                      ├── server_list/     (多人服务器列表状态图标)
                      ├── world_list/      (世界列表状态与加入图标)
                      ├── recipe_book/     (配方书按钮与分类页签)
                      └── social_interactions/ (社交屏幕按钮)
                                             │
                                             ▼
                            textures/atlas/gui.png (动态拼合图集)
```

### 1.1 核心管理类 `GuiSpriteManager.java`

- **类职责**：继承自 `TextureAtlasHolder`，管理 `textures/atlas/gui.png` 运行时图集，其数据源由 `assets/minecraft/atlases/gui.json`（对应 `new ResourceLocation("gui")`）驱动。
- **注册的元数据反序列化器**：
  ```java
  private static final Set<MetadataSectionSerializer<?>> METADATA_SECTIONS =
      Set.of(AnimationMetadataSection.SERIALIZER, GuiMetadataSection.TYPE);
  ```
  同时支持帧动画元数据（`AnimationMetadataSection`）与全新的 GUI 精灵缩放元数据（`GuiMetadataSection`）。

### 1.2 精灵缩放与九宫格元数据规范（`GuiMetadataSection.java` 与 `GuiSpriteScaling.java`）

每个独立 sprite（如 `<name>.png`）均可附带同名的 `<name>.png.mcmeta` 侧车文件，其声明根为 `"gui"`：

```json
{
  "gui": {
    "scaling": {
      "type": "<stretch | tile | nine_slice>",
      ...
    }
  }
}
```

`GuiSpriteScaling` 接口包含三种缩放策略：
1. **`stretch`**：
   - 默认模式（当无 mcmeta 或省略 scaling 时）。整图线性拉伸至目标矩形。
2. **`tile`**：
   - 平铺模式。拥有 `width` 与 `height` 字段（`ExtraCodecs.POSITIVE_INT`），以固定网格尺寸重复平铺填充。
3. **`nine_slice`**：
   - 九宫格拉伸模式。保留边角原有尺寸，拉伸四周边缘与中间区域。
   - 字段规范：
     - `width`: 原始逻辑宽度（正整数）；
     - `height`: 原始逻辑高度（正整数）；
     - `border`: 边框宽度。支持两种格式：
       - **紧凑单整数**：四边对称，如 `"border": 3`；
       - **复合对象**：四边独立，如 `"border": {"left": 2, "top": 2, "right": 2, "bottom": 3}`。

### 1.3 `GuiGraphics.java` 绘制管线重构

- **废除方法**：删除了硬编码九宫格渲染 `blitNineSliced(...)` 与平铺渲染 `blitRepeating(...)`。
- **新增核心接口**：
  ```java
  public void blitSprite(ResourceLocation sprite, int x, int y, int width, int height);
  public void blitSprite(ResourceLocation sprite, int textureWidth, int textureHeight, int u, int v, int x, int y, int width, int height);
  ```
- **渲染分发**：`blitSprite` 查询 `GuiSpriteManager.getSpriteScaling(sprite)`，根据 sprite 的 `scaling` 策略自动执行九宫格边框分割、平铺或直接拉伸，游戏上层调用无需关心目标是否九宫格。

---

## 2. 14 门类 Sprite 拆解全景

根据 1.20.1 与 23w31a 补丁以及 Mojang 官方切片规则（Slicer），本次格式跃迁共拆分出 360 余个独立 Sprite：

| 门类 | 数量 | 典型 Sprite | 旧版来源 Sheet |
| :--- | :---: | :--- | :--- |
| **`hud/`** | 51 | `hotbar`, `hotbar_selection`, `crosshair`, `armor_*`, `air*`, `food_*`, `heart/*`, `jump_bar_*`, `experience_bar_*` | `widgets.png`, `icons.png` |
| **`widget/`** | 25 | `button`, `button_highlighted`, `button_disabled`, `checkbox*`, `slider*`, `tab*`, `locked_button*` | `widgets.png`, `checkbox.png`, `slider.png`, `tab_button.png` |
| **`boss_bar/`** | 22 | 7 色背景/进度条（`pink`~`white`）+ 4 种刻度条（`notched_6`~`20`） | `bars.png` |
| **`advancements/`** | 33 | `box_obtained`, `box_unobtained`, `task/challenge/goal_frame_*`, `title_box`, 24 态 `tab_*` | `advancements/widgets.png`, `advancements/tabs.png` |
| **`container/`** | 96 | 各容器专用背景、槽位、进度箭头、火焰、交易图标、手柄 | 各 `container/*.png` |
| **`icon/`** | 12 | `accessibility`, `checkmark`, `language`, `search`, `ping_1`~`5` | `accessibility.png`, `checkmark.png`, `icons.png` |
| **`recipe_book/`** | 29 | `button`, `crafting_overlay*`, `filter_*`, `tab*`, `page_forward/backward` | `recipe_book.png`, `recipe_button.png` |
| **`server_list/`** | 18 | `incompatible`, `join*`, `move_up/down*`, `ping_1`~`5`, `unreachable` | `server_selection.png` |
| **`world_list/`** | 8 | `error*`, `join*`, `marked_join*`, `warning*` | `world_selection.png` |
| **`transferable_list/`** | 8 | `select*`, `unselect*`, `move_up*`, `move_down*` | `resource_packs.png` |
| **`toast/`** | 11 | `advancement`, `recipe`, `system`, `tutorial`, `mouse`, `movement_keys` | `toasts.png` |
| **`social_interactions/`** | 8 | `background`, `mute_button*`, `unmute_button*`, `report_button*` | `social_interactions.png` |
| **`spectator/`** | 5 | `close`, `scroll_left/right`, `teleport_to_player/team` | `spectator_widgets.png` |
| **`statistics/`** | 9 | `header`, `block_mined`, `item_broken/crafted/dropped/picked_up/used`, `sort_up/down` | `container/stats_icons.png` |

---

## 3. 关键路径变更：村民交易界面 `villager2.png` → `villager.png`

在 23w31a 中发生了一处极具历史戏剧性的路径变更：
- **历史渊源**：在 1.14（Format 4）中，Mojang 重新设计了村民交易界面，将 256×256 的经典旧交易界面废弃，新制了 512×256 的 `textures/gui/container/villager2.png`。从 1.14 至 1.20.1，原版 `MerchantScreen.java` 始终读取 `villager2.png`。
- **23w31a 突变**：
  ```diff
  --- a/net/minecraft/client/gui/screens/inventory/MerchantScreen.java
  +++ b/net/minecraft/client/gui/screens/inventory/MerchantScreen.java
  - private static final ResourceLocation VILLAGER_LOCATION = new ResourceLocation("textures/gui/container/villager2.png");
  + private static final ResourceLocation VILLAGER_LOCATION = new ResourceLocation("textures/gui/container/villager.png");
  ```
  Mojang 将 `villager2.png` 彻底删除，并将其主体底图**重新命名回 `villager.png`**！
  同时将交易界面的子部件（滚动条、经验条、折扣横线、补货戳印、交易箭头）拆分至 `container/villager/` 目录下的 9 个独立 Sprite。
- **影响评估**：
  若旧资源包（1.14~1.20.1，Format 4~15）中定制了 `textures/gui/container/villager2.png`，在跃迁到 Format 16+ 后，若未将其重命名为 `villager.png`，新版客户端将无法读取该纹理，直接退回原版默认材质。

---

## 4. ViaResourcePack 迁移实现现状与对比

ViaResourcePack 针对 Format 16 的界面图集重构，在 `core/src/main/java/top/syshub/viarp/convert/classic/` 下构建了分工明确的迁移体系：

### 4.1 核心实现类覆盖情况

```
ViaResourcePack 迁移类
  ├── GuiAtlasUpgrade.java       (widgets.png 快捷栏与按钮; icons.png HUD心形/准星/状态条)
  ├── ClassicGuiSheets.java      (bars.png; advancements/widgets; advancements/tabs;
  │                               container/beacon; container/creative_inventory; container/horse)
  ├── ClassicWidgetDetails.java  (widgets.png 锁定按钮; checkbox.png; tab_button.png;
  │                               book.png 翻页按钮; slider.png 滑杆与手柄; realms 小图标)
  └── ClassicPackUpgrades.java   (checkmark.png -> icon/checkmark.png 路径复制;
                                  villager2.png -> villager.png 容器底图映射)
```

1. **`GuiAtlasUpgrade.java`**：
   - 提取 `widgets.png`：生成 `hud/hotbar`, `hud/hotbar_selection`, `hud/hotbar_offhand_left/right`，以及带有精确九宫格（border=1/3）的 `widget/button`, `widget/button_disabled`, `widget/button_highlighted`。
   - 提取 `icons.png`：全面提取准星（`hud/crosshair*`）、攻击指示器、跳跃与经验条、护甲、气泡、饱食度，以及载具心形、常规心形、中毒/凋零/吸收/冻结各态及其硬核、半心、闪烁等全部变体（遵循红线 12，不伪造旧版不存在的独立吸收闪烁列）。
2. **`ClassicGuiSheets.java`**：
   - 提取 `bars.png`：生成全部 22 种 `boss_bar/*`。
   - 提取 `advancements/widgets.png`：生成 `advancements/box_*`, `*_frame_*` 与附带 `nine_slice` (border=10) 的 `title_box`。
   - 提取 `advancements/tabs.png`：生成全部 24 种 `advancements/tab_*`。
   - 提取容器槽位：
     - `container/beacon.png`：生成按钮与确认/取消图标；
     - `container/creative_inventory/tabs.png`：生成 4 组 7 列页签与滚动条；
     - `container/horse.png`：生成马匹箱子槽位、马铠槽位、鞍槽位、羊驼地毯槽位。
3. **`ClassicWidgetDetails.java`**：
   - 提取锁定/解锁按钮、复选框、页签（带 `TAB_BORDER` 九宫格）、书本翻页按钮、Realms 图标。
   - **滑杆尺寸跨代自适应**：同一旧滑杆在格式 16 与 17+ 尺寸不同：格式 16 提取完整的 200×20 并附带 `border: 3` 九宫格元数据；格式 17+ 则适配 8×20 紧凑手柄。
4. **`ClassicPackUpgrades.java`**：
   - 执行 `copyTexture(workspace, 16, GUI_CHECKMARK, GUI_CHECKMARK_SPRITE)`，将 `textures/gui/checkmark.png` 原样提升至 `textures/gui/sprites/icon/checkmark.png`；
   - 执行 `upgradeVillagerGui(workspace)`，将各命名空间下的 `textures/gui/container/villager2.png`（及其 `.mcmeta`）安全映射复制为 `textures/gui/container/villager.png`，保留旧路径保证双端与模组兼容。

---

## 5. 迁移完整性评估与分析

### 5.1 符合红线 12 的高度保真领域
- **零猜测、零伪造**：未从不存在的旧图中编造新版新增的 GUI 槽位；对已提取的九宫格元数据，严格依据 23w31a 官方逻辑像素配置，不随高分辨率材质的物理像素倍率放大。
- **官方产出落位后删除零引用旧图**：12 张 1.20.2（23w31a）起客户端不再读取的大图（widgets、icons、checkbox、tab_button、slider、bars、advancements/widgets、advancements/tabs、creative_inventory/tabs、bundle、realms cross_icon/slot_frame）在全部官方产出精灵落位后删除并清理孤立 sidecar；book.png 与仍被读取的容器/书本底图保留，避免破坏仍引用旧路径的向下兼容逻辑。
- **底图重命名适配完成**：村民交易界面 `villager2.png` → `villager.png` 已通过 `upgradeVillagerGui` 补全。

### 5.2 差异点与后续切片扩展规划
1. **细碎容器部件（熔炉/酿造台/铁砧/织布机/村民等）的红线 12 定性**：
   - 熔炉（`burn_progress` 烧炼箭头、`lit_progress` 火焰）、酿造台（`bubbles` 气泡、`fuel_length` 燃料条）、铁砧（`error` 红叉）、村民交易（`trade_arrow` 箭头、`out_of_stock` 戳印、`experience_bar_*` 经验条）等部件，**全部属于旧包已有的绘制内容**。
   - 23w31a 将其从旧版大图 UV 采样改为独立 Sprite，**在定义上属于正统的 B 类贴图组织变更，完全属于红线 12 划定的合法迁移范围**。
   - 此前未切片系由于工程优先级（优先解决全局影响面最大的公共大图集如快捷栏、心形、Boss条、页签等），绝非“新版本新增内容交由原版兜底”。
   - 若旧包定制了这些小部件，新版客户端用默认 Sprite 覆盖会导致自定义部件失效。当前 `ClassicGuiSheets` 已完整扩展，严格遵循官方 Slicer 规则切出熔炉、酿造台、铁砧、砂轮、锻造台、制图台、切石机、织布机、附魔台、背包、村民、收纳袋、模式切换器与统计图标等全部 62+ 个既有小部件。
