# 鞍具装备层与纹理（format 47 → 48）

> 依据 `refer/diff/47-48.patch` 中鞍具相关文件与两个客户端 JAR 的资产差分，行号为补丁行号。总体结论见 [README.md](README.md)，模型侧的拆分见 [entity-models-and-layers.md](entity-models-and-layers.md)，逐像素取证见 [mount-texture-evidence.md](../../research/mount-texture-evidence.md)。

## 1 机制：从实体图层到装备图层

- 47：`SaddleLayer`（:2648-2690，删除）直接接收鞍具模型与硬编码纹理，用 `RenderType.entityCutoutNoCull(textureLocation)` 绘制；渲染状态通过 `SaddleableRenderState`（:2924，删除）暴露 `isSaddled()`。猪、炽足兽的鞍图是独立文件 `textures/entity/{pig/pig_saddle,strider/strider_saddle}.png`；马、驴、骡、骷髅马、僵尸马、骆驼的鞍具部件长在体表模型里，纹理由体表合图承载。
- 48：新增 `SimpleEquipmentLayer`（:2691-2755）。`render` 从 `itemGetter` 取 `ItemStack`，读 `DataComponents.EQUIPPABLE`；只有 `equippable != null && !equippable.assetId().isEmpty()` 时才按 `isBaby` 选成年/幼体模型，`setupAnim` 后调用 `equipmentRenderer.renderLayers(this.layer, equippable.assetId().get(), entityModel, itemStack, …)`。纹理不再由图层写死，而由物品的装备 asset 决定。
- 渲染状态的 `boolean isSaddled` 改为 `ItemStack saddle = ItemStack.EMPTY`（`CamelRenderState`、`EquineRenderState`、`PigRenderState`、`StriderRenderState`，:2874-2965），在 `extractRenderState` 中由 `state.saddle = entity.getItemBySlot(EquipmentSlot.SADDLE).copy()` 填充。`SaddleableRenderState` 接口删除。
- `HorseArmorLayer`（:2602-2647，删除）同样被 `SimpleEquipmentLayer`（`LayerType.HORSE_BODY`）取代。

## 2 LayerType 与装备 asset

`EquipmentClientInfo.LayerType`（:3155-3174）新增 8 个枚举常量，序列化名就是纹理目录名：

| 枚举 | 序列化名 |
|---|---|
| `PIG_SADDLE` | `pig_saddle` |
| `STRIDER_SADDLE` | `strider_saddle` |
| `CAMEL_SADDLE` | `camel_saddle` |
| `HORSE_SADDLE` | `horse_saddle` |
| `DONKEY_SADDLE` | `donkey_saddle` |
| `MULE_SADDLE` | `mule_saddle` |
| `ZOMBIE_HORSE_SADDLE` | `zombie_horse_saddle` |
| `SKELETON_HORSE_SADDLE` | `skeleton_horse_saddle` |

- 原版 `EquipmentAssetProvider`（:72-93）把 `EquipmentAssets.SADDLE` 依次挂上这 8 个层，每层的 `Layer` 都是 `new Layer(ResourceLocation.withDefaultNamespace("saddle"))`。因此 `assets/minecraft/equipment/saddle.json` 是 8 个键、每个键一个 `{"texture":"minecraft:saddle"}` 层。
- 纹理路径约定：`assets/minecraft/textures/entity/equipment/<层的序列化名>/<纹理 id 的路径>.png`，例如 `.../pig_saddle/saddle.png`、`.../horse_saddle/saddle.png`。

## 3 原版资产差分（快照）

| 资产 | 47（25w02a） | 48（25w03a） | 说明 |
|---|---|---|---|
| 猪鞍图 | `textures/entity/pig/pig_saddle.png`，64×32，sha1 `a25cb41f…` | `textures/entity/equipment/pig_saddle/saddle.png`，64×64，sha1 `f98d6511…` | 扩画布：130 个非透明像素的坐标与 RGBA 全同，包围盒 x 28–63、y 19–29；旧图第 30–31 行全透明 |
| 炽足兽鞍图 | `textures/entity/strider/strider_saddle.png`，64×128 | `textures/entity/equipment/strider_saddle/saddle.png`，64×128 | sha1 前后相同 `fa6bb526…`，纯移动 |
| 其余 6 张鞍图 | 无独立文件（鞍具像素在体表合图里） | `.../{camel,donkey,horse,mule,skeleton_horse,zombie_horse}_saddle/saddle.png` | 原版新增，内容从体表合图抽出 |
| 装备 asset | 不存在 | `equipment/saddle.json`，8 层都指向 `minecraft:saddle` | 新增 |
| 体表纹理 | 12 张旧图带鞍具/填充像素 | `camel/camel.png` 与 11 张 `horse/*.png` 被重绘 | 路径与体表 UV 不变，鞍具像素被移走 |

`equipment/` 下其余文件两端一致；`lang/en_us.json` 的 +93 键全部属于测试方块与测试命令，与本主题无关。

## 4 迁移口径（红线 12–14）

| 变更 | 红线类别 | 处置 |
|---|---|---|
| 独立鞍图改路径 | 挪 | 把 png 与同名 `.mcmeta` 移到 `entity/equipment/<层名>/saddle.png`；目标已存在说明作者提前适配，按红线 13 应删掉旧文件 |
| 体表合图里的鞍具像素 | 改 | 按鞍具模型 UV 掩膜抽到新鞍图；体表图保留，因为体表模型仍采样它 |
| `equipment/saddle.json` | 增 | 不生成，交给原版默认 asset；作者已自带时保留 |
| 原版体表重绘 | 不需要 | 旧包覆盖仍然有效 |
| 新 `LayerType`、新鞍具模型 | 增 | 不处理 |

## 5 项目实现与失败路径

- `PackFormatHistory.FORMATS` 已含 48；`IntermediatePackUpgrades.apply` 的 `case 48`（`IntermediatePackUpgrades.java:203-210`）依次调用 `migratePigSaddle`（猪鞍图）、`moveTexturePairs(..., true)`（炽足兽鞍图）与 `MountSaddleUpgrades.apply(workspace)`（合图鞍具）。
- `migratePigSaddle`（同文件 :486）/`expandPigSaddle`（:516）/`writePaddedPigSaddle`（:562）：旧 `entity/pig/pig_saddle.png` → `entity/equipment/pig_saddle/saddle.png`。目标 png 或侧车被占用 → 告警并删旧对；只有侧车 → 告警保留；正方形 → 连 `.mcmeta` 一起移动；非 2:1 → 告警保留；2:1 带侧车时读侧车：不可读 → 告警保留，含 `animation` → 告警并删旧对（红线 13），仅 `texture` 段 → 补画布后删侧车；2:1 无侧车 → 逐行复制到 width×width（内容左上、底部透明）后删旧 png；最后 `rewriteModelReferences` 改写猪模型引用。
- `moveTexturePairs`（同文件 :433-453）逐对移动 png 与 `.mcmeta`；一侧只有 png、另一侧只有侧车时抛 `Pack migration texture/sidecar collision`；`discardOnCollision=true` 时目标已占用则删除旧对并告警；移动后调用 `rewriteModelReferences`。
- `UpgradeWorkspace.moveFiles`（`UpgradeWorkspace.java:100-123`）：目标已存在（且不在本次 originals 中）或目录冲突时抛 `Pack migration path collision`。`case 48` 的炽足兽迁移现在传 `discardOnCollision=true`，新旧路径并存不再让整包转换失败。
- `MountSaddleUpgrades`（`core/src/main/java/top/syshub/viarp/convert/intermediate/MountSaddleUpgrades.java`）负责合图抽取：来源为 `camel→camel/camel`、`donkey→horse/donkey`、`mule→horse/mule`、`skeleton_horse→horse/horse_skeleton`、`zombie_horse→horse/horse_zombie`、`horse→7 张毛色`；掩膜 `CAMEL`（画布 128）与 `EQUINE`（画布 64）由鞍具模型的 `texOffs`/`addBox` 推出，公式为 `rectangle(u+d, v, 2w, d)` 加 `rectangle(u, v+d, 2(w+d), h)`；全透明像素的 RGB 归零。
- 跳过与告警（前缀 `48.0: `）：`equipment/saddle.json` 或其侧车已存在 → `kept custom saddle equipment asset; skipped vanilla saddle extraction.`；每张目标图先做 `available()` 检查；7 张马皮缺一 → `skipped horse_saddle; all seven old coat textures are needed for one shared saddle.`；尺寸或像素不一致 → `skipped horse_saddle; the old coats disagree on saddle pixels or resolution.`。
- 只抽不删：旧体表图保留（体表模型仍用它），也不合成 `equipment/saddle.json`。

## 6 是否需要迁移

需要，且只有两类：独立鞍图挪路径（猪还要补画布）、体表合图的鞍具像素抽取。项目两条都已实现并带来源校验；新装备 asset 与新层按红线 12 不处理。`IntermediateFormat48UpgradeTest` 覆盖猪补画布/冲突删旧/正方形移动/动画删除、炽足兽移动与冲突、驴体表抽鞍、作者自带 `equipment/saddle.json` 时跳过。
