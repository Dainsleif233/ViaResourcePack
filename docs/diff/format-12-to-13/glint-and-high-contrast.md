# 附魔光效拆分、RenderType 分流与高对比度包（Format 12 → 13）

在 Format 13（23w07a → 1.19.4-pre1）跃迁中，Minecraft 对沿用数十个版本的附魔发光（Glint）材质进行了关键架构拆分，重构了底层 RenderType 的贴图绑定体系，并同步推出了无障碍高对比度（High Contrast）内置资源包。

---

## 1. 附魔光效（Enchantment Glint）贴图拆分与 RenderType 分流

### 1.1 源码差异事实
在 Format 12 及更早版本中，所有附魔物品（无论在物品栏、掉落物、手持还是生物穿戴的盔甲上）均共用同一张附魔光效贴图：`textures/misc/enchanted_item_glint.png`。
在 1.19.4-pre1（补丁行 5870-5900 与 5275-5320）中，该贴图被正式弃用，并按渲染管线用途拆分为两张独立纹理：

```diff
diff --git a/net/minecraft/client/renderer/entity/ItemRenderer.java b/net/minecraft/client/renderer/entity/ItemRenderer.java
--- a/net/minecraft/client/renderer/entity/ItemRenderer.java
+++ b/net/minecraft/client/renderer/entity/ItemRenderer.java
-   public static final ResourceLocation ENCHANT_GLINT_LOCATION = new ResourceLocation("textures/misc/enchanted_item_glint.png");
+   public static final ResourceLocation ENCHANTED_GLINT_ENTITY = new ResourceLocation("textures/misc/enchanted_glint_entity.png");
+   public static final ResourceLocation ENCHANTED_GLINT_ITEM = new ResourceLocation("textures/misc/enchanted_glint_item.png");
```

在 `RenderType.java` 中，7 个底层的复合渲染状态（CompositeState）根据渲染目标进行了精准分流：

```diff
diff --git a/net/minecraft/client/renderer/RenderType.java b/net/minecraft/client/renderer/RenderType.java
--- a/net/minecraft/client/renderer/RenderType.java
+++ b/net/minecraft/client/renderer/RenderType.java
@@ -328,7 +328,7 @@
       RenderType.CompositeState.builder()
          .setShaderState(RENDERTYPE_ARMOR_GLINT_SHADER)
-         .setTextureState(new TextureStateShard(ItemRenderer.ENCHANT_GLINT_LOCATION, true, false))
+         .setTextureState(new TextureStateShard(ItemRenderer.ENCHANTED_GLINT_ENTITY, true, false))
...
@@ -360,7 +360,7 @@
       RenderType.CompositeState.builder()
          .setShaderState(RENDERTYPE_GLINT_TRANSLUCENT_SHADER)
-         .setTextureState(new TextureStateShard(ItemRenderer.ENCHANT_GLINT_LOCATION, true, false))
+         .setTextureState(new TextureStateShard(ItemRenderer.ENCHANTED_GLINT_ITEM, true, false))
```

### 1.2 渲染分流对照表

| RenderType 管道 | 用途 | Format 12 及更早纹理路径 | Format 13+ 纹理路径 |
| :--- | :--- | :--- | :--- |
| `armorGlint` | 玩家/生物穿戴盔甲的发光层 | `textures/misc/enchanted_item_glint.png` | `textures/misc/enchanted_glint_entity.png` |
| `armorEntityGlint` | 实体盔甲透明发光通道 | `textures/misc/enchanted_item_glint.png` | `textures/misc/enchanted_glint_entity.png` |
| `entityGlint` | 特殊实体与盔甲架光效 | `textures/misc/enchanted_item_glint.png` | `textures/misc/enchanted_glint_entity.png` |
| `entityGlintDirect` | 实体直接光照混合通道 | `textures/misc/enchanted_item_glint.png` | `textures/misc/enchanted_glint_entity.png` |
| `glint` | 基础 3D 物品发光 | `textures/misc/enchanted_item_glint.png` | `textures/misc/enchanted_glint_item.png` |
| `glintDirect` | GUI 槽位 2D 物品直接发光 | `textures/misc/enchanted_item_glint.png` | `textures/misc/enchanted_glint_item.png` |
| `glintTranslucent` | 半透明物品（如染色玻璃、附魔药水瓶）发光 | `textures/misc/enchanted_item_glint.png` | `textures/misc/enchanted_glint_item.png` |

### 1.3 拆分动机与无障碍光效选项
1. **渲染表现解耦**：
   - 实体穿戴的盔甲表面面积大，旧版光效纹理直接平铺在盔甲上极易出现刺眼的高频噪点；
   - 拆分后，`enchanted_glint_entity.png` 使用更柔和稀疏的流动图案，而 `enchanted_glint_item.png` 保持密集锐利的物品光斑。
2. **无障碍调节联动（Options.java 行 613-635）**：
   - 伴随光效贴图拆分，客户端新增 `options.glintStrength`（附魔光效强度，默认值从 1.0 降低为 0.75）与 `options.glintSpeed`（附魔闪烁速度），通过 Shader uniform `setShaderGlintAlpha` 动态调控混合透明度。

### 1.4 ViaResourcePack 迁移可行性与策略设计
- **分类属性**：属于典型的 **B 类（破坏性素材定义变更）**。
- **等价性论证**：在旧版规范中，`enchanted_item_glint.png` 即为实体与物品的共同素材源。旧资源包定制该贴图时，其本意即覆盖游戏内所有的附魔光效。
- **迁移准则（红线 12 严格合规）**：
  - 当旧包存在 `assets/minecraft/textures/misc/enchanted_item_glint.png` 时：
    - 若新版 `textures/misc/enchanted_glint_entity.png` 缺失，则由旧图直接等价生成；
    - 若新版 `textures/misc/enchanted_glint_item.png` 缺失，则由旧图直接等价生成；
  - 这种一对二的等价复制完美符合「旧素材在新版中定义方式变更」的迁移职责，不属于凭空伪造增量内容。

---

## 2. 内置高对比度资源包体系与设置联动

### 2.1 源码差异事实
在 1.19.4-pre1（补丁行 6087-6110 与 94-135）中，原版客户端首次引入内置的无障碍高对比度资源包：

```diff
diff --git a/net/minecraft/client/resources/ClientPackSource.java b/net/minecraft/client/resources/ClientPackSource.java
--- a/net/minecraft/client/resources/ClientPackSource.java
+++ b/net/minecraft/client/resources/ClientPackSource.java
@@ -29,7 +29,10 @@
    private static final BuiltInMetadata BUILT_IN_METADATA = BuiltInMetadata.of(PackMetadataSection.TYPE, VERSION_METADATA_SECTION);
    private static final Component VANILLA_NAME = Component.translatable("resourcePack.vanilla.name");
-   private static final Map<String, Component> SPECIAL_PACK_NAMES = Map.of("programmer_art", Component.translatable("resourcePack.programmer_art.name"));
+   public static final String HIGH_CONTRAST_PACK = "high_contrast";
+   private static final Map<String, Component> SPECIAL_PACK_NAMES = Map.of(
+      "programmer_art", Component.translatable("resourcePack.programmer_art.name"), "high_contrast", Component.translatable("resourcePack.high_contrast.name")
+   );
```

```diff
diff --git a/net/minecraft/client/Options.java b/net/minecraft/client/Options.java
--- a/net/minecraft/client/Options.java
+++ b/net/minecraft/client/Options.java
+   private final OptionInstance<Boolean> highContrast = OptionInstance.createBoolean(
+      "options.accessibility.high_contrast", OptionInstance.cachedConstantTooltip(ACCESSIBILITY_TOOLTIP_CONTRAST_MODE), false, boolean_ -> {
+         PackRepository packRepository = Minecraft.getInstance().getResourcePackRepository();
+         boolean blx = packRepository.getSelectedIds().contains("high_contrast");
+         if (!blx && boolean_) {
+            packRepository.addPack("high_contrast");
+            this.updateResourcePacks(packRepository);
+         } else if (blx && !boolean_) {
+            packRepository.removePack("high_contrast");
+            this.updateResourcePacks(packRepository);
+         }
+      }
+   );
```

### 2.2 机制与联动分析
1. **独立内置包机制**：
   - 与 `programmer_art`（原版经典纹理包）并列，`high_contrast` 作为客户端内置合成包注入到 `PackRepository`；
   - 包含更高明度与清晰边缘的 UI 框线、按钮轮廓与深色背景贴图。
2. **选项与选包界面双向同步（PackSelectionModel.java 行 4375-4420）**：
   - 在选包界面激活或卸载 `high_contrast` 时，通过 `updateHighContrastOptionInstance()` 同步更新 `options.highContrast` 配置；
   - 在无障碍设置菜单中勾选该项时，直接调动 `packRepository.addPack("high_contrast")` 并触发资源重载（`this.minecraft.reloadResourcePacks()`）。
3. **红线 12 判定**：
   - 属于原版系统内置包与选项特性，外部旧资源包无需补齐或适配该包，完全不涉及转换破坏。

---

## 3. 图集配置（SpriteSources）编解码重构

### 3.1 源码差异事实
在 1.19.4-pre1（补丁行 6057-6085）中，Mojang 对 Format 12 新引入的图集 JSON 配置编解码器进行了代码精简与性能优化：

```diff
diff --git a/net/minecraft/client/renderer/texture/atlas/SpriteSources.java b/net/minecraft/client/renderer/texture/atlas/SpriteSources.java
--- a/net/minecraft/client/renderer/texture/atlas/SpriteSources.java
+++ b/net/minecraft/client/renderer/texture/atlas/SpriteSources.java
@@ -22,15 +21,13 @@
    public static Codec<SpriteSourceType> TYPE_CODEC = ResourceLocation.CODEC.flatXmap(resourceLocation -> {
       SpriteSourceType spriteSourceType = (SpriteSourceType)TYPES.get(resourceLocation);
-      return spriteSourceType != null ? DataResult.success(spriteSourceType) : DataResult.error("Unknown type " + resourceLocation);
+      return spriteSourceType != null ? DataResult.success(spriteSourceType) : DataResult.error(() -> "Unknown type " + resourceLocation);
    }, spriteSourceType -> {
       ResourceLocation resourceLocation = (ResourceLocation)TYPES.inverse().get(spriteSourceType);
-      return spriteSourceType != null ? DataResult.success(resourceLocation) : DataResult.error("Unknown type " + resourceLocation);
+      return spriteSourceType != null ? DataResult.success(resourceLocation) : DataResult.error(() -> "Unknown type " + resourceLocation);
    });
    public static Codec<SpriteSource> CODEC = TYPE_CODEC.dispatch(SpriteSource::type, SpriteSourceType::codec);
-   public static Codec<List<SpriteSource>> FILE_CODEC = RecordCodecBuilder.create(
-      instance -> instance.group(CODEC.listOf().fieldOf("sources").forGetter(list -> list)).apply(instance, list -> list)
-   );
+   public static Codec<List<SpriteSource>> FILE_CODEC = CODEC.listOf().fieldOf("sources").codec();
```

### 3.2 影响分析
- **格式兼容性**：图集 JSON 文件格式结构未发生任何改变（依然要求包含顶层 `"sources": [...]` 数组）；
- **解析开销**：将原先需要实例化 Record 构造器的 `RecordCodecBuilder` 简化为直接在 `fieldOf("sources")` 上构建的 `codec()`，错误信息通过 Lambda 惰性求值，纯属底层 DFU 编解码效率优化，对资源包 JSON 内容向后完全兼容。
