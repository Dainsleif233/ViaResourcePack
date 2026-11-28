# 1 → 2：贴图路径、GUI/HUD 重排、新增/移除资源与声音现状

本分卷记录模型与方块状态之外的所有纹理路径变化、GUI/HUD UV 调整、15w31a 新增注册项、语言键变动、被删功能以及声音系统的实际情况。

---

## 一、已有纹理路径变更与模型纹理扩展

### 1. 箭纹理路径迁移（破坏性变更）
- 源码：`net/minecraft/client/render/entity/ArrowRenderer.java:13975–13987`、`EntityRenderDispatcher.java:14120–14123`

| 实体 | `1.8.8` 纹理路径 | `15w31a` 纹理路径 |
| --- | --- | --- |
| 普通箭矢（`AbstractArrowEntity`） | `textures/entity/arrow.png` | **`textures/entity/projectiles/arrow.png`** |
| 药水箭（`ArrowEntity`，`15w31a` 新增实体渲染绑定） | — | `textures/entity/projectiles/tipped_arrow.png` |
| 光灵箭（`SpectralArrowEntity`） | — | `textures/entity/projectiles/tracer_arrow.png` |

> [!IMPORTANT]
> 旧格式 `1` 资源包如果包含 `assets/minecraft/textures/entity/arrow.png`，升到格式 `2` 后该路径不再被 `ArrowRenderer` 读取；应迁移或补充至 `textures/entity/projectiles/arrow.png`。

### 2. 头颅扩展（末影龙首）
- 源码：`SkullItem.java:44492–44493`、`SkullRenderer.java:13884–13916`、`DragonSkullModel.java:17173–17235`、`ItemRenderer.java:14847`
- `SkullItem.SKULL_TYPES` 追加第 6 项 `"dragon"`（metadata `5`），物品模型 ID 注册为 **`"skull_dragon"`**。
- `SkullRenderer` 渲染 `meta == 5` 时绑定 **`textures/entity/enderdragon/dragon.png`** 并使用新建模型 **`DragonSkullModel`**（纹理画布 `256x256`，复用了末影龙贴图区域并附带下颌张合动画）。

### 3. 旗帜贴图缓存重组（路径不变）与未引用纹理新增
- 旗帜纹理生成逻辑由 `BannerRenderer.java` 抽至独立工具 `BannerTextureCache.java`（`12130–12200`），读取路径仍为 `textures/entity/banner_base.png` 与 `textures/entity/banner/<key>.png`，无破坏性改名。
- `ModelBakery.UNREFERENCED_TEXTURES`（`16383–16389`）新增空副手/盾牌槽位背景图：**`items/empty_armor_slot_shield`**（用于双持副手空槽图标）。

---

## 二、GUI / HUD 贴图与布局重大改动

### 1. Boss 血条重构（从 `icons.png` 迁往 `bars.png`）
- 源码：`net/minecraft/client/gui/BossBar.java:8863–8884`（已删除）、`GameGui.java:8983–8986, 9201–9222`、`net/minecraft/client/gui/overlay/BossEventOverlay.java:9276–9380`
- `1.8.8` 中由 `GameGui.renderBossBars()` 使用 `textures/gui/icons.png` 的 `(0, 74, 182, 5)` 底条与 `(0, 79, progress, 5)` 填充条绘制单个 Boss。
- `15w31a` 删除 `BossBar.java` 与旧绘制方法，新增支持多 Boss、多配色与分段覆盖的 `BossEventOverlay`，改为绑定 **`textures/gui/bars.png`**：
  - 底色背景条：`(0, color.ordinal() * 10, 182, 5)`
  - 进度填充条：`(0, color.ordinal() * 10 + 5, (int)(progress * 183.0F), 5)`
  - 分段刻度覆盖（`overlay != PROGRESS`）：背景 `(0, 80 + (overlay.ordinal() - 1) * 10, 182, 5)`，进度填充 `(0, 80 + (overlay.ordinal() - 1) * 10 + 5, k, 5)`。

### 2. HUD 药水状态效果图标（复用 `inventory.png`）
- 源码：`net/minecraft/client/gui/GameGui.java:8996, 9038–9075`、`InventoryMenuScreen.java:10028`
- 新增 `GameGui.renderStatusEffects(Window)` 在游戏画面右上角直接渲染当前激活的非环境状态效果图标：
  - 绑定 **`textures/gui/container/inventory.png`**（原为 `protected`，改为 `public`）。
  - 底板槽框 UV：`(141, 166, 24, 24)`（旧格式 `1` 的 `inventory.png` 若在 `(141, 166)` 处是空白或未绘制槽框，HUD 将缺少图标背景！）。
  - 状态图标 UV：`(m % 8 * 18, 198 + m / 8 * 18, 18, 18)`（与背包界面左侧共享同一套图标区），`isUsable()`（有益）排第一行、`l = 1`，有害效果排第二行、`l = 27`，剩余时长 `<= 200` tick 时透明度振荡闪烁。

### 3. 副手快捷栏与背包 GUI 坐标偏移
- **HUD 快捷栏副手框**（`GameGui.java:9082–9097, 9113–9121`）：
  - 当副手有物品时，在 **`textures/gui/widgets.png`** 读取独立槽位边框：
    - 副手在左（主手为右）：屏幕 `i - 91 - 29, height - 23` 处绘制 UV `(24, 22, 29, 24)`。
    - 副手在右（主手为左）：屏幕 `i + 91, height - 23` 处绘制 UV `(53, 22, 29, 24)`。
  - **影响**：格式 `1` 资源包修改过 `widgets.png` 且没有在上述 UV `(24, 22)` / `(53, 22)` 画副手格时，副手框会隐形或截到其他废像素。
- **创造模式物品栏背包标签页**（`CreativeInventoryScreen.java:9919–9928, 9948–9949`）：
  - 四个护甲槽位水平起点右移：`inventorySlot.x = 54 + l * 54`（原为 `9 + l * 54`），`y = 6 + m * 27` 不变。
  - 新增第 45 号槽位（副手/盾牌槽）于 `(35, 20)`。
  - 玩家预览中心向右迁移：`this.x + 88, this.y + 45`（原为 `this.x + 43, this.y + 45`）。
  - **影响**：覆盖 `CreativeModeTab.INVENTORY` 创造模式背包标签页背景纹理的自定义材质包必须适配上述护甲槽、副手槽 `45` 与人物预览偏移后的新槽位坐标。
- **生存模式背包**（`SurvivalInventoryScreen.java:10078–10079`）：
  - `"container.crafting"` 标签文字坐标从 `(86, 16)` 移至 `(97, 8)`（配合为副手槽与新的 `inventory.png` 纹理腾出空间）。
- 注：主手左右切换按钮加入皮肤自定义界面（`SkinCustomizationScreen.java:10327–10345`），`options.txt` 新增 `mainHand:right|left`（`GameOptions.java:11764, 12054–12056`）。

---

## 三、新增实体、方块实体、方块、物品与粒子资产清单

### 1. 新增实体 / 方块实体渲染器及纹理
| 类型 | 源码文件（补丁行号） | 绑定资源路径 |
| --- | --- | --- |
| 潜影贝（Shulker） | `ShulkerRenderer.java`（`15272–15431`） | `textures/entity/shulker/endergolem.png`（模型 `ShulkerModel`） |
| 潜影弹（ShulkerBullet） | `ShulkerBulletRenderer.java`（`15210–15271`） | `textures/entity/shulker/spark.png`（模型 `ShulkerBulletModel`） |
| 末地折跃门（EndGateway） | `EndGatewayRenderer.java`（`13645–13809`） | `textures/environment/end_sky.png`、`textures/entity/end_portal.png`、`textures/entity/end_gateway_beam.png` |
| 结构方块（StructureBlock） | `StructureBlockRenderer.java`（`13933–13949`） | `15w31a` 中为空渲染器桩，未绑定外部纹理 |

### 2. 新增方块与物品注册表 ID（需配套 `blockstates/`、`models/`、`textures/`）
- **新方块**（`Block.java:798–830`、`ItemRenderer.java:14769, 14777, 14785–14793, 14864–14867`）：
  - 数字 ID `198..209`：`end_rod`、`chorus_plant`、`chorus_flower`、`purpur_block`、`purpur_pillar`、`purpur_stairs`、`purpur_double_slab`、`purpur_slab`、`end_bricks`、`beetroots`、`grass_path`、`end_gateway`；以及 `255`：`structure_block`。
  - 另：`ItemRenderer` 同时给原已有方块 `Blocks.FARMLAND` 注册了 `"farmland"` 物品模型，`StructureBlock` 四个 `Mode` 均指向 `"structure_block"`。
- **新物品 / 拆分物品**（`Items.java:43370–43430`、`ItemRenderer.java:14807–14808, 14835–14840, 14855–14856`）：
  - `spectral_arrow`（光灵箭）、`tipped_arrow`（药水箭）
  - `splash_potion`（从 `potion` 拆分，见下节）
  - `chorus_fruit`、`chorus_fruit_popped`
  - `beetroot_seeds`、`beetroot`、`beetroot_soup`

### 3. 新增粒子与图集帧索引（`textures/particle/particles.png`）
- 源码：`ParticleType.java:37396–37409`、`ParticleManager.java:8258–8259`、`DragonBreathParticle.java:8622–8695`、`EndRodParticle.java:8696–8722`、`AnimatedParticle.java:8535–8621`
- `DRAGON_BREATH`（键名 `"dragonbreath"`，ID `42`）：`DragonBreathParticle` 在 `age++ < lifetime` 分支执行 `3 * this.age / this.lifetime + 5`（`8658–8661`），随 `age` 从 `1` 到 `lifetime` 递进，对应图集索引 **`5..8`**。
- `END_ROD`（键名 `"endRod"`，ID `43`）：`EndRodParticle` 调用 `AnimatedParticle(world, d, e, f, 176, 8, -5.0E-4F)`（`8707`，Feather 反混淆将 `AnimatedParticle` 的起始纹理索引与帧数、竖直速度字段误映为 `velocityX/Y/Z`），帧索引公式为 `176 + (8 - 1 - age * 8 / lifetime)`（`8602`），存活期对应图集索引 **`183..176`** 倒序播放 8 帧（临近移除的最后一刻 `age == lifetime` 时计算出 `175`）。

---

## 四、药水拆分与语言键（`.lang`）变动

### 1. `Potion` / `SplashPotionItem` 模型分离与新增注册表
- 新增 `Potion` 注册表与 `Potions` 类（`46475–46676`，包含 `water`、`mundane`、`thick`、`awkward` 及各效果基础/加长/加强版）。
- `Items.SPLASH_POTION` 从 `Items.POTION` 拆分：
  - `1.8.8` 的 `ItemRenderer` 通过判断 `PotionItem.isSplashPotion(meta)` 在 `bottle_drinkable` 与 `bottle_splash` 之间切换（`14824–14834`）。
  - `15w31a` 中 `Items.POTION` 固定对应模型 **`bottle_drinkable`**，`Items.SPLASH_POTION` 固定对应 **`bottle_splash`**，`ModelBakery` 也拆成两条独立 item variant 注册（`16705, 16708`）。

### 2. 源码 diff 涉及的翻译键增删改
| 类（补丁行号） | `1.8.8` 键名 / 格式 | `15w31a` 键名 / 格式 |
| --- | --- | --- |
| `PotionItem`（`43984–44088`） | `item.emptyPotion.name`、`potion.prefix.grenade`、`potion.empty`、`potion.effects.whenDrank` | 统一由 `getPotion(itemStack).getName()` 取药水名；空效果变为 **`effect.none`**；属性抬头改为 **`potion.whenDrank`** |
| `SplashPotionItem`（`44856`） | 与普通药水共用，前拼 `potion.prefix.grenade` | 直接拼前缀：**`"splash_" + getPotion(itemStack).getName()`** |
| `TippedArrowItem`（`45006`） | — | 直接使用 `PotionItem.getPotion(itemStack).getName()`（`15w31a` 快照初版尚未独立 `tipped_arrow.*` 键） |
| `StatusEffect`（`28088–28394`） | 如 `potion.heal`、`potion.harm`、`potion.jump`、`potion.resistance`、`potion.hunger`、`potion.saturation` | 大多数 `StatusEffect` 改为 **`effect.*`**（如 `effect.heal`、`effect.harm`、`effect.jump`、`effect.resistance`、`effect.hunger`、`effect.saturation`、`effect.glowing`）；但 **`LEVITATION` 暂用了 `"potion.levitation"`**（`28394`） |
| `ItemStack`（`43228`） | 无按装备槽位区分的属性抬头 | 新增按槽位：`item.modifiers.<equipmentSlot.getKey()>` |
| 废弃按钮/Twitch 文本 | `options.stream`、`options.stream.*`、`stream.*`、`key.stream*`、`Super Secret Settings...` | 已删除，语言包可不再维护 |

---

## 五、移除的渲染与资源相关特性

1. **移除「Super Secret Settings...」随机后处理着色器开关**：
   - `OptionsScreen`（`10251–10263, 10286–10288`）删除按钮 ID `8675309`；`GameRenderer`（`12225–12240`）删除 `nextShader()`。
   - **保留项**：`GameRenderer.loadShader(Identifier)` 与 `WorldRenderer.shouldRenderEntityOutlines()` 保留（服务于旁观者视角与新增发光效果 `StatusEffects.GLOWING` 的轮廓后处理 `shaders/post/*.json`）。
2. **移除 Twitch 直播集成**：
   - 删除 `net/minecraft/client/twitch/*`（10 个文件）、`StreamOverlay.java`（不再读取 **`textures/gui/stream_indicator.png`**）、`TwitchOptionsScreen`、`StreamIngestScreen`、`StreamUnavailableScreen`、`TwitchUserInfoScreen` 以及 `GameOptions` 内所有 `stream*` 与 `key.stream*` 配置项。

---

## 六、声音系统在 `15w31a` 中的实际边界（重要澄清）

经对整个 `54,906` 行补丁中的 `net/minecraft/client/sound/` 与所有 `playSound` 调用检索核实：
1. `SoundEngine.java`（`19802–19813`）与 `SoundRegistry.java`（`19862–19873`）仅做混淆映射与玩家眼高方法签名同步；
2. `SoundManager.java`（`19814–19861`）只删除了原服务于 Super Secret Settings 按钮点击音效的未使用方法 `getRandom(SoundCategory...)`；
3. **`15w31a` 中尚未重命名任何声音事件 ID 或改动 `sounds.json` 格式**，全源码的 `playSound` 调用依然使用 `"random.bow"`（如 `FishingRodItem:42297`、`SplashPotionItem:44865`）和 `"random.explode"`（`WorldRenderer:18236`）等 1.8 旧键名。

因此，[format-2-sound-events.tsv](../../../src/main/resources/viarp/migrations/classic/format-2-sound-events.tsv) 与 [classic-sounds.md](../../research/classic-sounds.md) 记录的 1.8.9 → 1.9 声音事件大规模改名（`gui.button.press → ui.button.click` 等）发生在**同属格式 `2` 的 1.9 后续快照中**，并非 `15w31a` 首日变更。
