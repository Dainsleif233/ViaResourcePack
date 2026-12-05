# Java 与渲染重构（148 文件）

本文件覆盖除定位条箭头之外的其余改动。全部位于 `net/minecraft/client/**`，没有改变资源文件的读取路径或 Codec（严格 JSON 见 §3，属解析器行为而非 schema）。

## 1 GUI 渲染状态：depth tree 删除，改为「提交到当前层」

- `gui/render/state/GuiRenderState`（187 行）删除了显式的深度树操作（`up`/`down`/`back`/`pushCheckpoint`/`backToCheckpoint`），元素改为提交到当前层（`submitGuiElementToCurrentLayer`）；层（layer）与层级（stratum）由渲染器在遍历时维护。
- `gui/GuiGraphics` 同步删除了 `depthTreeUp`、`depthTreeUpToTop`、`depthTreeDown`、`depthTreeBack`、`depthTreeBack(int)`、`depthTreePushCheckpoint`、`depthTreeBackToCheckpoint`；`drawString` 在 `ARGB.alpha(color) == 0` 时直接跳过；新增 `blitSprite(..., float)` 的颜色重载。
- `GuiRenderer`、`state/**`（`BlitRenderState`、`ColoredRectangleRenderState`、`GlyphRenderState`、`GuiElementRenderState`、`GuiItemRenderState`、`GuiTextRenderState`、`GuiRenderState`）与 `pip/**`（`GuiBannerResultRenderState`、`GuiBookModelRenderState`、`GuiEntityRenderState`、`GuiProfilerChartRenderState`、`GuiSignRenderState`、`GuiSkinRenderState`、`PictureInPictureRenderState`）改为记录化（record）并实现新的 `ScreenArea` 接口。
- 新增 `gui/render/state/ScreenArea.java`（9 行）：

  ```java
  public interface ScreenArea {
     @Nullable
     ScreenRectangle bounds();
  }
  ```

- 大量屏幕/控件（`AbstractButton`、`AbstractScrollArea`、`AbstractSelectionList`、`EditBox`、`MultiLineEditBox`、`ChatComponent`、`DebugScreenOverlay`、各种 `screens/**`）只是删掉配对调用；行为不变。
- 无资源格式影响。

## 2 字体

- `gui/Font`（87 行）：删除 `ALPHA_CUTOFF` 与 `adjustColor`（不再把无 alpha 的颜色强制不透明），`drawInBatch8xOutline` 简化。
- `gui/font/glyphs/BakedGlyph`：三处 `submitGuiElement` → `submitGuiElementToCurrentLayer`（§1 的同一重构）。
- `gui/font/providers/UnihexProvider`：`Definition` 的 `size_overrides` 由必填改为 `optionalFieldOf("size_overrides", List.of())`。这是**纯放宽**：旧包要么已经写了该字段，要么本来就不合法，无需迁移。

## 3 严格 JSON 解析

`net/minecraft/util/StrictJsonParser` 在 59 之前就存在；59 把更多加载器切换到它。字节码实测（`bbe.class`）：

```java
JsonReader jsonReader = new JsonReader(reader);
jsonReader.setStrictness(Strictness.STRICT);
JsonElement jsonElement = JsonParser.parseReader(jsonReader);
if (jsonReader.peek() != JsonToken.END_DOCUMENT) {
   throw new JsonSyntaxException("Did not consume the entire document.");
}
return jsonElement;
```

Gson `Strictness.STRICT` 会拒绝：注释、尾逗号、单引号字符串、未加引号的键、`NaN`/`Infinity`、UTF-8 BOM 等 lenient 写法；**不**拒绝重复键（后出现的覆盖先出现的）。此外还要求整个文档被消费完（末尾不能有多余内容）。

59 切换的加载器：

| 加载器 | 资源 | 是否属于资源包 |
|---|---|---|
| `ShaderManager` | `post_effect/*.json` | 是 |
| `SpriteSourceList` | `atlases/*.json` | 是 |
| `BlockStateModelLoader` | `blockstates/*.json` | 是 |
| `ClientItemInfoLoader` | `items/*.json` | 是 |
| `PeriodicNotificationManager` | 客户端通知 JSON | 否 |
| `AccountProfileKeyPairManager` | 玩家档案密钥 | 否 |
| `GpuWarnlistManager` | GPU 警告列表 | 否 |

对旧包的影响与是否迁移见 [README.md](README.md) §2.3、§4.2。注意 core 不能依赖 Gson（红线 11），所以任何规范化迁移只能用项目自带的宽松 `Json` 加文本特征判断。

## 4 书籍界面拆分

- `gui/screens/inventory/BookEditScreen`（751 行）大幅重写，`BookSignScreen` 作为新文件拆出（100 行，`BookSignScreen extends Screen`，负责标题/署名输入）。
- `BookViewScreen`（94 行）、`BookEditScreen` 的常量（`BACKGROUND_TEXTURE_WIDTH/HEIGHT = 256` 改为 public）等。
- 书籍纹理路径未变（`BookViewScreen.BOOK_LOCATION` 仍用于 `guiGraphics.blit(...)`），无资源迁移。

## 5 SoundManager

`sounds/SoundManager` 的 Gson 实例删除了 `Component` 的类型适配器：

```java
- private static final Gson GSON = new GsonBuilder()
-    .registerTypeHierarchyAdapter(Component.class, new SerializerAdapter(RegistryAccess.EMPTY))
-    .registerTypeAdapter(SoundEventRegistration.class, new SoundEventRegistrationSerializer())
-    .create();
+ private static final Gson GSON = new GsonBuilder().registerTypeAdapter(SoundEventRegistration.class, new SoundEventRegistrationSerializer()).create();
```

`SoundEventRegistrationSerializer` 本身未改，`sounds.json` 的读取 schema 没有已知变化；删除的适配器只影响该 Gson 实例里对 `Component` 的通用序列化。

## 6 WaypointStyleProvider

数据生成器新增 `WaypointStyleAssets.BOWTIE`（64/332、5 个精灵），对应资产差分里新增的 `waypoint_style/bowtie.json`。`WaypointStyle` 的运行期 Codec 未变，这是「新内容」，不是格式变化。

## 7 其他

- `Options`、`KeyboardHandler`、`PeriodicNotificationManager`、`server/IntegratedPlayerList`：内部调整。
- `multiplayer/AccountProfileKeyPairManager`、`ClientHandshakePacketListenerImpl`、`ClientPacketListener`：严格 JSON 读取档案密钥；方块实体数据改用 `TagValueInput` + `ScopedCollector`；记录访问器（`getReason()` → `reason()`）等。
- `renderer/GpuWarnlistManager`、`renderer/blockentity/TrialSpawnerRenderer`、`renderer/debug/LightDebugRenderer`、`gui/navigation/ScreenRectangle`：局部重构。

## 8 结论

与资源包格式有关的只有三处：定位条箭头资产（需迁移）、`unihex.size_overrides` 放宽（无需迁移）、四个加载器的严格 JSON（策略待定）。其余全部是客户端内部实现变化。
