# GUI 渲染状态体系与 `texture.blur` 的拆除

本文是 [format-55-to-56/README.md](README.md) 的子文档，覆盖本边界两项需要精确措辞的变化：

1. GUI 渲染从「立即绘制」改为「状态对象 + 统一提交」（`GuiRenderState` / `GuiElementRenderState` / `GuiRenderer`）；
2. `textures/**/*.png.mcmeta` 里 `texture.blur` 的消费链被拆除，以及随之删除的 4 个 title 边车。

---

## 1. 新体系的构成

### 1.1 新增的包与类

| 包 | 类 | 职责 |
| :--- | :--- | :--- |
| `gui/render/` | `GuiRenderer`（546 行） | 收集所有 `GuiElementRenderState`，按 `(layer, scissor, pipeline sortKey, z)` 排序后合批提交 |
| | `GuiRenderState` | 元素列表与图层栈的容器 |
| | `TextureSetup` | 一个 record：`(texure0, texure1, texure2)`，含 `singleTexture` / `singleTextureWithLightmap` / `doubleTexture` / `noTexture` 四个工厂 |
| | `GuiLayer` | 40 个枚举值的图层栈（`GAMEPLAY_OVERLAY`…`MOJANG_LOGO`） |
| `gui/render/state/` | `BlitRenderState`、`ColoredRectangleRenderState`、`GlyphRenderState`、`GuiElementRenderState`（接口）、`GuiItemRenderState`、`GuiRenderState`、`GuiTextRenderState`、`TextRenderState` | 每种 GUI 图元一个状态类 |
| `gui/render/state/pip/` | `GuiBannerResultRenderState`、`GuiBookModelRenderState`、`GuiEntityRenderState`、`GuiProfilerChartRenderState`、`GuiSignRenderState`、`GuiSkinRenderState`、`PictureInPictureRenderState`（接口） | 需要 3D 离屏渲染的图元状态 |
| `gui/render/pip/` | `GuiBannerResultRenderer`、`GuiBookModelRenderer`、`GuiEntityRenderer`、`GuiProfilerChartRenderer`、`GuiSignRenderer`、`GuiSkinRenderer`、`PictureInPictureRenderer`（抽象） | 对应的 7 个离屏渲染器 |
| `gui/contextualbar/` | `ContextualBarRenderer`（接口，`WIDTH=182`/`HEIGHT=5`/`MARGIN_BOTTOM=24`）、`ExperienceBarRenderer`、`JumpableVehicleBarRenderer`、`LocatorBarRenderer` | 底部上下文条（经验/跳跃/定位）抽成可切换实现 |

`GuiLayer` 的 40 个值（[补丁 :4632-4676](../../../refer/diff/55-56.patch#L4632-L4676)）从 `GAMEPLAY_OVERLAY`、`HUD`、`HUD_ITEM` 一直到 `SCREEN_TOOLTIP`、`LOADING_OVERLAY`、`MOJANG_LOGO`，其中 `TITLE_SCREEN_JAVA_EDITION`（`LogoRenderer` 用它包住 JAVA EDITION 小标）与 `PANORAMA` 是本次新命名。**这 40 个值是 Java 内部排序键，不是资源包可配置项。**

### 1.2 `GuiGraphics` 的契约变化

| 项目 | 1.21.5（55） | 25w15a（56） |
| :--- | :--- | :--- |
| 变换 | `private final PoseStack pose;` | `private final Matrix3x2fStack pose;` |
| 提交 | `private final BufferSource bufferSource;` | `private final GuiRenderState guiRenderState;` + `List<GuiLayer> layerStack` |
| 深度常量 | `public static final float MAX_GUI_Z = 10000.0F;` / `MIN_GUI_Z = -10000.0F;` | `private static final float START_DEPTH = 0.0F;` / `DEPTH_STEP = 0.01F;` |
| 管线句柄 | `Function<ResourceLocation, RenderType>`（如传 `RenderType::guiTextured`） | `RenderPipeline`（如传 `RenderPipelines.GUI_TEXTURED`） |
| 物品渲染 | 复用 `scratchItemStackRenderState` + `BufferSource` | 生成 `GuiItemRenderState`，由 `GuiRenderer` 统一处理 |

**对资源包的影响：无。** 所有 `blit`/`blitSprite`/`drawString` 的方法签名变化都是「换句柄类型」，作者覆写的 sprite 路径、`.mcmeta` 的 `gui.scaling`、字体 JSON 全部照旧。

### 1.3 sprite 裁剪逻辑原样保留

这是判定「GUI 重构不影响资源包」的关键证据。`GuiGraphics` 的 `blitSprite` 里，sprite 缩放判定完全没动（[补丁 :2001-2023](../../../refer/diff/55-56.patch#L2001-L2023)）：

```java
GuiSpriteScaling guiSpriteScaling = this.sprites.getSpriteScaling(textureAtlasSprite);
...
} else if (guiSpriteScaling instanceof NineSlice nineSlice) {
-   this.blitNineSlicedSprite(function, textureAtlasSprite, nineSlice, i, j, k, l, m);
+   this.blitNineSlicedSprite(renderPipeline, textureAtlasSprite, nineSlice, i, j, k, l, m);
```

`GuiSpriteScaling`、`NineSlice`、`Stretch` 的 import 与 `instanceof` 分支一一保留，只是首参由 `Function<ResourceLocation, RenderType>` 换成 `RenderPipeline`。

`atlases/gui.json` 三版（25w07a / 25w08a / 25w15a）实测内容完全一致：

```json
{ "sources": [ { "type": "minecraft:directory", "prefix": "", "source": "gui/sprites" } ] }
```

⇒ `textures/gui/sprites/**` 的 sprite ID 规则（相对路径、去 `.png`）在 56 未变。

---

## 2. `texture.blur` 的消费链拆除

### 2.1 拆除路径（自下而上）

| 层 | 1.21.5（55） | 25w15a（56） | 补丁 |
| :--- | :--- | :--- | :--- |
| 纹理对象字段 | `protected boolean defaultBlur;` | **删除** | [:11630](../../../refer/diff/55-56.patch#L11630) |
| 纹理对象方法 | `public void setFilter(TriState triState, boolean bl) { this.setFilter(triState.toBoolean(this.defaultBlur), bl); }` | **删除**；新增 `public void setUseMipmaps(boolean bl)` | [:11638-11650](../../../refer/diff/55-56.patch#L11638-L11650) |
| 资源加载 | `this.defaultBlur = bl2;`（`bl2 = textureContents.blur()`） | 删掉赋值，`doLoad(nativeImage, bl2, bl)` 不变 | [:11666-11667](../../../refer/diff/55-56.patch#L11666-L11667) |
| 渲染状态 | `TextureStateShard(ResourceLocation, TriState, boolean)`；`Entry(ResourceLocation id, boolean blur, boolean mipmap)` | `TextureStateShard(ResourceLocation, boolean)`；`Entry(ResourceLocation id, boolean mipmap)` | [:10531-10614](../../../refer/diff/55-56.patch#L10531-L10614) |
| 调用 | `abstractTexture.setFilter(entry.blur, entry.mipmap)` | `abstractTexture.setUseMipmaps(entry.mipmap)` | [:10560-10562](../../../refer/diff/55-56.patch#L10560-L10562) |
| 多纹理调用 | `abstractTexture.setFilter(triState, bl)` | 整段删除 | [:10597-10598](../../../refer/diff/55-56.patch#L10597-L10598) |
| `RenderType` 各工厂 | `new TextureStateShard(resourceLocation, TriState.FALSE, false)`（约 20 处） | `new TextureStateShard(resourceLocation, false)` | [:10614 起](../../../refer/diff/55-56.patch#L10614) |
| `TriState.DEFAULT` 调用点 | 8 处（glint ×4、gui 相关 ×4） | 全部去掉该参数 | [:10790-11029](../../../refer/diff/55-56.patch#L10790-L11029) |

### 2.2 但解析类没消失

这是**不能写成「边车失去消费者」**的决定性证据。

| 版本 | 承载 `texture` 段 metadata 的类 | 常量池关键项 |
| :--- | :--- | :--- |
| 1.21.5 | `hmn.class` | `blur;clamp`、`(Z)Ljava/lang/Boolean;`、`(Ljava/lang/Boolean;Ljava/lang/Boolean;)Lhmn;`、`BOOL`、`Record` |
| 25w15a | `hoo.class` | `blur;clamp`、`(Z)Ljava/lang/Boolean;`、`(Ljava/lang/Boolean;Ljava/lang/Boolean;)Lhoo;`、`BOOL`、`Record` |

两者是**同构的 record + Codec**：两个 `Boolean` 字段 `blur`/`clamp`，构造器 `(Boolean, Boolean)`，字段访问器返回 `Boolean`。唯一的类名差异来自混淆映射变化。

⇒ `{"texture":{"blur":true,"clamp":false}}` 在 56 **仍能被正常解析**，只是解析出来的 `blur` 值不再有 `setFilter` 这个消费点。`clamp` 仍通过 `ReloadableTexture.apply` 的 `doLoad(nativeImage, blur, clamp)` 生效，`mipmap` 走 `setUseMipmaps`。

### 2.3 处置判定

| 选项 | 后果 | 是否采纳 |
| :--- | :--- | :--- |
| 删除所有 `texture.blur` 的边车 | 会连带丢掉 `clamp` 与 `animation` 段（如果作者写在同一个文件里），且 56 本身仍解析该文件 | ✗ |
| 把 `blur` 字段从边车里删掉 | 是改写作者文件，收益为零（字段已无效果，留着也不报错） | ✗ |
| 保留原样（pass-through） | 无任何视觉差异，作者文件不被改动 | ✓ |

**本项目选择 pass-through，正确。**

---

## 3. 4 个 title 边车的删除

### 3.1 事实

| 文件 | 1.21.5 | 25w15a |
| :--- | :--- | :--- |
| `textures/gui/title/edition.png.mcmeta` | `{\n  "texture": {\n    "blur": true\n  }\n}\n` | 不存在 |
| `textures/gui/title/minceraft.png.mcmeta` | 同上 | 不存在 |
| `textures/gui/title/minecraft.png.mcmeta` | 同上 | 不存在 |
| `textures/gui/title/realms.png.mcmeta` | 同上 | 不存在 |

四份内容**完全一致**，都只有 `blur: true`。

### 3.2 PNG 本体仍在，且多数未变

| PNG | 尺寸 | 字节是否相同 | 像素是否相同 |
| :--- | :--- | :--- | :--- |
| `minecraft.png` | 1024×256 | **是** | **是** |
| `minceraft.png` | 1024×256 | **是** | **是** |
| `realms.png` | 512×256 | **是** | **是** |
| `edition.png` | 512×64 | 否 | 否（像素改动） |

⇒ 三张主 logo 图一个字节都没动，说明删除边车与 logo 美术无关。

### 3.3 对应代码改动

`LogoRenderer`（[补丁 :3249-3272](../../../refer/diff/55-56.patch#L3249-L3272)）：

```java
-import net.minecraft.client.renderer.RenderType;
+import net.minecraft.client.gui.render.GuiLayer;
+import net.minecraft.client.renderer.RenderPipelines;

-      guiGraphics.blit(RenderType::guiTextured, this.showEasterEgg ? EASTER_EGG_LOGO : MINECRAFT_LOGO, k, j, 0.0F, 0.0F, 256, 44, 256, 64, l);
+      guiGraphics.blit(RenderPipelines.GUI_TEXTURED, this.showEasterEgg ? EASTER_EGG_LOGO : MINECRAFT_LOGO, k, j, 0.0F, 0.0F, 256, 44, 256, 64, l);
       int m = i / 2 - 64;
       int n = j + 44 - 7;
-      guiGraphics.blit(RenderType::guiTextured, MINECRAFT_EDITION, m, n, 0.0F, 0.0F, 128, 14, 128, 16, l);
+      guiGraphics.pushGuiLayer(GuiLayer.TITLE_SCREEN_JAVA_EDITION);
+      guiGraphics.blit(RenderPipelines.GUI_TEXTURED, MINECRAFT_EDITION, m, n, 0.0F, 0.0F, 128, 14, 128, 16, l);
+      guiGraphics.popGuiLayer();
```

模糊不再由边车的 `texture.blur` 驱动——它变成了图层（`GuiLayer`）与管线（`RenderPipelines.GUI_TEXTURED`）的属性。

### 3.4 为什么这不等于「孤儿边车」

对比 33 节点的 `bad_omen_121.png.mcmeta`：

| 维度 | 33 节点的 `bad_omen_121` | 本边界的 4 个 title 边车 |
| :--- | :--- | :--- |
| 挂载对象（PNG） | **被删除** | **全部仍在** |
| 边车状态 | 无挂载对象的孤儿 | 挂载对象健在，只是内容无效果 |
| 删除收益 | 清理无效文件 | 无（还会丢掉可能的 `clamp`/`animation`） |
| 项目处置 | 删除 + 警告 | 保留（pass-through） |

⇒ **本项不属于「无法消费即删」**。真正该删的是「挂载对象消失」的孤儿边车；这里是「字段失去效果」，留着不产生任何加载错误或视觉差异。

---

## 4. 全库 `texture.blur` 边车现状

实测两个 JAR 里所有含 `texture.blur` 的 `.png.mcmeta`：

| 版本 | 数量 | 文件 |
| :--- | :--- | :--- |
| 1.21.5 | **10** | `gui/title/{edition,minceraft,minecraft,realms}.png.mcmeta`、`misc/{enchanted_glint_armor,enchanted_glint_item,credits_vignette,pumpkinblur,nausea,vignette}.png.mcmeta` |
| 25w15a | **6** | `misc/{enchanted_glint_armor,enchanted_glint_item,credits_vignette,pumpkinblur,nausea,vignette}.png.mcmeta` |

差异恰好是 4 个 title 边车。**其余 6 份原版自己也保留着 `blur: true`**——这是「字段仍被写入但不驱动过滤」的最直接旁证：如果 `blur` 被拒解析或被视为错误，原版不会继续在 6 份边车里保留它。

---

## 5. 结论速查

| 项 | 判定 | 依据 |
| :--- | :--- | :--- |
| GUI 渲染状态体系重构 | 资源包零影响 | `GuiSpriteScaling`/`NineSlice`/`Stretch` 判定代码保留；`atlases/gui.json` 三版一致 |
| `texture.blur` 消费点移除 | 资源包零影响（字段仍解析、无效果） | `hmn.class` 与 `hoo.class` 的 Codec 同构；原版自己仍保留 6 份 `blur:true` 边车 |
| 4 个 title 边车删除 | 无需迁移（非孤儿边车） | PNG 本体全在，其中 3 张字节未变 |
| `locator_bar` 三份新 `.mcmeta` | 新增内容，不迁移 | `gui.scaling` 是新增精灵自带的缩放元数据 |
