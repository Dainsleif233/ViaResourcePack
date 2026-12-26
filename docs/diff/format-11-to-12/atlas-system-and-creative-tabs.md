# 数据驱动图集配置与创造模式界面调整（Format 11 → 12）

在 Format 12（22w45a）中，Minecraft 图形引擎迎来了一项重大的数据驱动改革：**图集配置文件（Atlas Configuration JSON）**正式引入。与此同时，创造模式标签页的几何尺寸也进行了关键微调。

---

## 1. 数据驱动图集配置（Atlas JSON）机制

### 1.1 引入背景与机制变化
在 Format 11（22w42a）及之前，哪些目录下的 PNG 会被拼接进哪个图集完全由客户端 Java 代码硬编码（如 `ModelManager.VANILLA_ATLASES`）。
从 Format 12 起，图集拼接规则正式开放为数据驱动的 JSON 配置文件，位于 `assets/<namespace>/atlases/*.json`。
- **默认方块图集**（`assets/minecraft/atlases/blocks.json`）默认包含：
  - 目录源：`textures/block/`、`textures/item/`、`textures/entity/conduit/`；
  - 单图源：`textures/entity/bell/bell_body.png`、`textures/entity/enchanting_table_book.png`。
- **破坏性影响**：
  若旧资源包中的自定义方块或物品模型（JSON 模型）引用了非上述默认目录的纹理（例如 `example:custom/stone` 或自定义路径贴图），在 Format 12+ 将因未被纳入 `blocks` 图集而无法渲染，直接呈现为紫黑丢失材质！

### 1.2 ViaResourcePack 自动化升包实现（upgradeAtlas）
ViaResourcePack 在 [ClassicPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 中设计了精密的安全图集升包算法：

```java
private static void upgradeAtlas(UpgradeWorkspace workspace) throws IOException {
    List<String> files = workspace.files();
    Set<String> existing = new HashSet<String>(files);
    Set<String> candidates = new LinkedHashSet<String>();
    for (String file : files) {
        if (!ClassicAssetRewriter.isAsset(file, "/models/", ".json")) {
            continue;
        }
        Map<String, Object> model = workspace.readObject(file, "格式 12");
        if (model == null) {
            continue;
        }
        // 只捕获模型中真实存在于包内、且不在原版默认目录的纹理
        UnaryOperator<String> capture = id -> {
            ResourceId parsed = ResourceId.parse(id);
            if (parsed != null && id.equals(UpgradeWorkspace.fold(id))
                    && (!"minecraft".equals(parsed.namespace) || !"missingno".equals(parsed.path))
                    && existing.contains("assets/" + parsed.namespace + "/textures/" + parsed.path + ".png")
                    && !defaultBlockAtlas(parsed.path)) {
                candidates.add(parsed.namespace + ":" + parsed.path);
            }
            return id;
        };
        ClassicAssetRewriter.rewriteModel(model, id -> id, capture);
    }
    if (!candidates.isEmpty()) {
        if (workspace.hasFile(BLOCK_ATLAS) || hasPackFilter(workspace, 12)) {
            workspace.warnFormat(12, BLOCK_ATLAS,
                    "保留现有图集或过滤器；请检查这些包内模型纹理是否已纳入方块图集：" + summarize(candidates));
        } else {
            List<Object> sources = new ArrayList<Object>();
            for (String id : candidates) {
                Map<String, Object> single = new LinkedHashMap<String, Object>();
                single.put("type", "single");
                single.put("resource", id);
                sources.add(single);
            }
            Map<String, Object> atlas = new LinkedHashMap<String, Object>();
            atlas.put("sources", sources);
            workspace.writeText(BLOCK_ATLAS, Json.write(atlas));
        }
    }
}
```

> [!TIP]
> **设计遵循**：
> 1. 不把整包 PNG 盲目填入图集，避免破坏 GPU 内存与引发溢出崩溃；
> 2. 只有模型实际引用的外部纹理才会补充 `{"type":"single","resource":"..."}`；
> 3. 若旧包已自定义了 `BLOCK_ATLAS` 或定义了 pack filter，则不粗暴覆盖，改为发出审查建议。

---

## 2. 创造模式物品栏标签页尺寸调整（TAB_WIDTH）

### 2.1 源码差异事实
在 `CreativeModeInventoryScreen.java` 中，Mojang 微调了标签页的像素宽度：
```diff
--- a/net/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen.java
+++ b/net/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen.java
-   private static final int TAB_WIDTH = 28;
+   private static final int TAB_WIDTH = 26;
```
同时，选中标签页不再使用整数 ID，改为直接持有 `CreativeModeTab` 对象引用（`selectedTab = CreativeModeTabs.getDefaultTab()`）。

### 2.2 破坏性错位表现与自动化重排（ClassicCreativeTabsUpgrade）
- **破坏性错位分析**：
  若旧版 28px 标签页直接在 1.19.3 中读取，由于列步长从 28px 变为 26px，第 0 列仅被裁切右侧 2px，但从第 1 列起将产生 2px、4px...至第 6 列高达 12px 的严重向左累计偏移，各标签互相重叠吞噬；
- **ViaResourcePack 自动化重排实现**：
  在 `ClassicPackUpgrades.java` 格式 12 节点中新增调用 `ClassicCreativeTabsUpgrade.apply(workspace)`：
  1. **布局精准识别**：新版 26px 布局下 7 列标签页止于 x=181，而在旧版 28px 布局下第 6 列跨越 [168..195]。算法采样探测 `[186*s..192*s]` 区域是否存在实体像素，精准判断是否为旧版 28px 布局，杜绝二次重复切图；
  2. **对称 3-Slice 重排**：每个标签页（宽 28s）以中心轴对称，跳过中心 2s 填充区域，左半部 13s（保留 0..13s）与右半部 13s（保留 15s..28s）无损保留两侧圆角与阴影外框，重新绘制于新坐标 `col * 26 * s`；
  3. **滚动条与背景继承**：右侧滚动条（232..255）与下半部分背景（y >= 128s）原样无损继承，并在写出前清理 [182..231] 冗余像素；
  4. **全倍率自适应**：以 `s = width / 256` 为倍率因子，原生兼容 32x、64x、128x 等任意高清材质包。

---

## 3. UI 控件工具提示标准化（Tooltip.java）

在 22w45a（补丁行 120-250，1220-1280）中，Mojang 大幅重构了 GUI 控件的 Tooltip 体系：
- 新增 `net.minecraft.client.gui.components.Tooltip` 类，支持富文本 `Component`、延迟展示机制（Narration）、光标跟随与无障碍朗读；
- `AbstractWidget` 基类引入 `setTooltip(@Nullable Tooltip tooltip)`，彻底废弃了各子类（`Button`、`Checkbox`、`EditBox`）零散私有的字符串 tooltip 字段；
- 该变更完全属于客户端 Java 渲染架构的内部解耦，不影响资源包既有定义。
