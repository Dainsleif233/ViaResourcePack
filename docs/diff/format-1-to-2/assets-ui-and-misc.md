# 1 → 2：贴图路径、GUI/HUD 重排、新增/移除资源与声音系统重构

> 依据源码补丁：[1.8.9@mcp..1.9@mcp.patch](../../../refer/diff/1.8.9@mcp..1.9@mcp.patch)
> 核心涉及文件：
> - 实体与弹射物渲染器：
>   - `net/minecraft/client/renderer/entity/RenderArrow.java`（箭矢基础渲染器）
>   - `net/minecraft/client/renderer/entity/RenderTippedArrow.java`（药箭与普通箭分流）
>   - `net/minecraft/client/renderer/entity/layers/LayerElytra.java`（鞘翅渲染层）
>   - `net/minecraft/client/renderer/entity/RenderShulker.java`（潜影贝渲染器）
> - GUI、HUD 与状态覆盖层：
>   - `net/minecraft/client/gui/GuiBossOverlay.java`（Boss 血条覆盖层，重构自 `bars.png`）
>   - `net/minecraft/client/gui/GuiSubtitleOverlay.java`（1.9 全新无障碍字幕系统）
>   - `net/minecraft/client/gui/GuiIngame.java`（HUD 快捷栏副手槽与攻击冷却指示器）
> - 声音系统全量底层重构：
>   - `net/minecraft/util/SoundCategory.java`（音效分类由 5/8 扩充至 10 类并移入公共模块）
>   - `net/minecraft/client/audio/SoundList.java` 与 `SoundListSerializer.java`（`sounds.json` Schema 结构变更）
>   - `net/minecraft/client/audio/SoundHandler.java` 与 `SoundManager.java`（全局音频管线）
>   - `net/minecraft/client/particle/EffectRenderer.java`（粒子系统注册）

---

## 一、 已有纹理路径变更与模型纹理扩展

### 1. 箭矢纹理路径搬迁（破坏性变更）
在 1.8.9 中，箭矢纹理直接存放在实体根目录下：`textures/entity/arrow.png`。

在 1.9 中，伴随弹射物分类的整理与药箭（Tipped Arrow）、光灵箭（Spectral Arrow）的加入，原版 `RenderArrow` 与 `RenderTippedArrow` 将资源路径彻底变更为：
- 普通箭：`textures/entity/projectiles/arrow.png`
- 药水箭：`textures/entity/projectiles/tipped_arrow.png`
- 光灵箭：`textures/entity/projectiles/spectral_arrow.png`

#### 源码实证（`RenderTippedArrow.java:7–16`）：
```java
public class RenderTippedArrow extends RenderArrow<EntityTippedArrow> {
   public static final ResourceLocation RES_ARROW = new ResourceLocation("textures/entity/projectiles/arrow.png");
   public static final ResourceLocation RES_TIPPED_ARROW = new ResourceLocation("textures/entity/projectiles/tipped_arrow.png");
   // ...
}
```
**破坏性后果**：任何 format 1 旧资源包若定制了 `textures/entity/arrow.png`，在 1.9 客户端中将因路径不匹配导致射出的箭矢完全丢失材质，变为惨白模型。

### 2. 末影龙首与盾牌花纹
- 新增可佩戴的末影龙首方块实体（`TileEntityDragonHead`），贴图复用 `textures/entity/enderdragon/dragon.png`；
- 新增盾牌基础纹理 `textures/entity/shield_base.png` 与无花纹底板 `shield_base_nopattern.png`，支持通过旗帜图层（`BannerPattern`）动态合成染色。

---

## 二、 GUI / HUD 贴图与布局重大改动

### 1. Boss 血条独立化与分段样式（`bars.png`）
在 1.8.9 中，凋灵和末影龙的 Boss 血条挤在 `textures/gui/icons.png` 的 `y = 74..84` 区域，仅支持单一的深紫色血条。

在 1.9 中，Mojang 创建了专职的 `GuiBossOverlay.java`，并将全部血条贴图独立拆分至全新的 **`textures/gui/bars.png`**（256×256 规格）。

#### 渲染 UV 布局数学公式实证（`GuiBossOverlay.java:46–58`）：
```java
private void render(int i, int j, BossInfo bossInfo) {
   // 1. 底槽：Y 轴偏移 = 颜色序数 * 10
   this.drawTexturedModalRect(i, j, 0, bossInfo.getColor().ordinal() * 5 * 2, 182, 5);
   // 2. 分段覆盖层底槽：从 y = 80 起算
   if (bossInfo.getOverlay() != Overlay.PROGRESS) {
      this.drawTexturedModalRect(i, j, 0, 80 + (bossInfo.getOverlay().ordinal() - 1) * 5 * 2, 182, 5);
   }
   // 3. 填充血量：各对应 Y 轴 + 5
   int k = (int)(bossInfo.getPercent() * 183.0F);
   if (k > 0) {
      this.drawTexturedModalRect(i, j, 0, bossInfo.getColor().ordinal() * 5 * 2 + 5, k, 5);
      if (bossInfo.getOverlay() != Overlay.PROGRESS) {
         this.drawTexturedModalRect(i, j, 0, 80 + (bossInfo.getOverlay().ordinal() - 1) * 5 * 2 + 5, k, 5);
      }
   }
}
```
- 血条固定宽度 182，高度 5；
- 支持 7 种颜色（Pink, Blue, Red, Green, Yellow, Purple, White）；
- 支持 5 种分段样式（Progress, 6 Notches, 10 Notches, 12 Notches, 20 Notches）。

### 2. HUD 双持副手框与攻击冷却指示器
- **副手槽位**：`GuiIngame.renderHotbar` 在快捷栏两侧动态绘制副手装备框，根据主手选择（`primaryHand` 为左或右）分别偏移至快捷栏最左侧（`x - 91 - 26`）或最右侧（`x + 91 + 10`），贴图截取自 `textures/gui/widgets.png`；
- **攻击冷却指示器**：`GuiIngame.renderAttackIndicator` 根据游戏设置 `attackIndicator`，在准星正下方（Crosshair 模式）或快捷栏右侧（Hotbar 模式）绘制剑形冷却计量表，贴图来源于 `textures/gui/icons.png`；
- **状态效果右上角悬浮**：`GuiIngame.renderPotionEffects` 将当前身上生效的状态效果直接在游戏画面右上角绘制小图标，素材截取自 `textures/gui/container/inventory.png`。

---

## 三、 新增实体、方块与粒子清单

1. **新增实体与渲染层**：
   - 鞘翅：`LayerElytra.java`（绑定 `textures/entity/elytra.png`，当玩家拥有披风且开启时优先绑定披风材质）；
   - 潜影贝：`RenderShulker.java`（贴图位于 `textures/entity/shulker/`）；
   - 潜影贝飞弹：`RenderShulkerBullet.java`（`textures/entity/shulker/spark.png`）；
2. **新增粒子注册（`EffectRenderer.java:115–122`）**：
   - `DRAGON_BREATH`（龙息粉紫烟雾粒子）
   - `END_ROD`（末地烛白光粒子）
   - `DAMAGE_INDICATOR`（心碎伤害指示器）
   - `SWEEP_ATTACK`（横扫攻击剑气弧线）

---

## 四、 1.8.9 → 1.9 声音系统底层重构与 `sounds.json` 规范变革

这是本次版本对比范围扩大后挖掘出的**最具系统性、破坏性最强的底层变更**。

### 1. `SoundCategory` 移入通用模块并扩充至 10 类
在 1.8.9 中，`SoundCategory` 仅存在于客户端 `net.minecraft.client.audio` 下，且只有 9 个类别。
在 1.9 中，音频分类被正式提升为服务端与网络协议通用的基础枚举 `net.minecraft.util.SoundCategory`，并扩充至完整的 10 个独立声道：
`MASTER`, `MUSIC`, `RECORDS`, `WEATHER`, `BLOCKS`, `HOSTILE`, `NEUTRAL`, `PLAYERS`, `AMBIENT`, **`VOICE`（新增语音分类）**。

### 2. `sounds.json` 的 Schema 结构重大变革
比对 1.9 的反序列化实现（`SoundListSerializer.java:13–25`）：
```java
public SoundList deserialize(JsonElement jsonElement, ...) throws JsonParseException {
   JsonObject jsonObject = JsonUtils.getJsonObject(jsonElement, "entry");
   boolean bl = JsonUtils.getBoolean(jsonObject, "replace", false);
   String string = JsonUtils.getString(jsonObject, "subtitle", null); // 新增可选 subtitle 键！
   List<Sound> list = this.deserializeSounds(jsonObject);
   return new SoundList(list, bl, string);
   // 注意：彻底删除了 1.8.9 中对 "category" 的解析与校验！
}
```

#### 规范剧变：
1. **删除 `"category"` 字段**：1.8.9 中每个音效事件条目都必须声明 `"category": "player"`；在 1.9 中，**原版彻底移除了该字段的解析**！音效所属的声道改为由代码中的 `SoundEvent` 注册与播放时显式传入，JSON 中不再定义；
2. **新增 `"subtitle"` 字段**：允许资源包为每个声音事件指定一个本地化翻译键（如 `"subtitle": "subtitles.entity.zombie.ambient"`），为无障碍字幕提供文案；
3. **音效事件名称全面现代化重命名**：
   原版彻底抛弃了 1.8 的古旧点分命名（如 `mob.zombie.say`、`gui.button.press`、`game.player.die`、`step.stone`），全面迁移为结构清晰的命名空间命名（`entity.zombie.ambient`、`ui.button.click`、`entity.player.death`、`block.stone.step` 等）。旧键名在 1.9 客户端中完全无法匹配到原版的 `SoundEvent` 注册表。

### 3. `GuiSubtitleOverlay.java`：1.9 全新无障碍字幕系统
1.9 新增了屏幕右下角的声音字幕指示器（在无障碍设置中开启）。它实现 `ISoundEventListener` 接口，在任何声音播放时拦截 `SoundEvent`，读取 `sounds.json` 中声明的 `subtitle` 翻译键并在右下角渲染动态字幕与方位指示箭头。

---

## 五、 ViaResourcePack `case 2` 的工程实现闭环

在 [ClassicPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 中，模组对上述破坏性变更给出了工业级闭环：

1. **箭纹理搬迁（`upgradeArrowTextures`）**：
   - 自动检测并将 `textures/entity/arrow.png` 搬迁至 `textures/entity/projectiles/arrow.png`，若新文件已存在则安全保留；
2. **Boss 血条切片（`ClassicBossBarUpgrade`）**：
   - 自动读取旧包中的 `textures/gui/icons.png`，精确在 `y = 74..84` 裁切背景槽与填充条；
   - 按照 1.9 `GuiBossOverlay` 的渲染布局算法，合成 7 种颜色与 5 种分段样式，写出为标准的 256×256 `textures/gui/bars.png`，支持高清纹理自适应缩放；
3. **音效事件现代化迁移（`ClassicSoundUpgrades.migrateEvents`）**：
   - 依据 [format-2-sound-events.tsv](../../../core/src/main/resources/viarp/migrations/classic/format-2-sound-events.tsv) 自动改写旧版 `sounds.json` 中的音效事件键名；
   - 自动保留旧名映射，杜绝跨资源包引用断裂；
4. **1.6 早期音频池迁移（`ClassicSoundUpgrades.migrateLegacyFiles`）**：
   - 依据 [format-2-sound-files.tsv](../../../core/src/main/resources/viarp/migrations/classic/format-2-sound-files.tsv)，将遗留的 `sound/`、`records/`、`music/` 物理移动至 `sounds/` 目录下。
