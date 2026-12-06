# 实体贴图与全景图

## 1. 僵尸鹦鹉螺：贴图路径从代码常量改为数据注册表

72.0 的 `NautilusRenderer` 用 `Type` 枚举区分普通/僵尸鹦鹉螺，僵尸贴图是硬编码常量 `textures/entity/nautilus/zombie_nautilus.png`。73.0：

- 删除 `NautilusRenderer.Type` 枚举与上面那个常量（补丁的字符串字面量差分里，它是唯一被移除的资源路径）；
- 新增 `renderer/entity/ZombieNautilusRenderer.java`：`getTextureLocation` 返回 `variant.modelAndTexture().asset().texturePath()`，为 `null` 时退回 `MissingTextureAtlasSprite.getLocation()`；
- `ModelType` 为 `NORMAL`/`WARM` 时分别用 `NautilusModel` 与新文件 `ZombieNautilusCoralModel`；
- `ModelLayers.ZOMBIE_NAUTILUS_CORAL = register("zombie_nautilus_coral")`，`LayerDefinitions` 注册 `ZombieNautilusCoralModel.createBodyLayer()`；
- `EntityRenderers` 改为 `register(EntityType.NAUTILUS, NautilusRenderer::new)` 与 `register(EntityType.ZOMBIE_NAUTILUS, ZombieNautilusRenderer::new)`。

对旧包的影响：覆盖旧路径 `textures/entity/nautilus/zombie_nautilus.png` 的包在新版静默失效（C 类）。目标路径由数据注册表 `ZombieNautilusVariant` 决定，不在资源包内，不能从包内容静态推导，因此不做自动迁移；可以在检测到旧路径时给出告警（见 README 4.2 的 P1 项）。

## 2. 主菜单全景图：只换美术

[04.md](../../research/resource-pack-versions/04.md):193-206 记录 73.0 更新了主菜单全景图（新美术，种子 `-6464260789280200050`，X=-409 Y=63 Z=-105）。补丁里 `CubeMap` 的路径 `textures/gui/title/background/panorama` 与 `PANORAMA_OVERLAY` 都没有变化，只有 `ResourceLocation` → `Identifier` 的机械改名：

- 旧包覆盖六面全景图仍然生效（原版会用自己的新美术）；
- 这是美术替换，不是定义变更，按红线 12 不迁移。

新增的 `renderer/PanoramicScreenshotParameters.java` 只有 `record PanoramicScreenshotParameters(Vector3fc forwardVector)` 一行，是截图/取景功能的内部参数，与资源包无关。

## 3. 其它实体渲染改动

- 既有实体模型没有几何改动：补丁内新增的 `LayerDefinition.create`/`texOffs` 行全部属于新文件 `ZombieNautilusCoralModel`；
- 实体贴图字面量除僵尸鹦鹉螺外全部只是 `ResourceLocation` → `Identifier` 改名（例如 `textures/entity/trident.png`、`textures/entity/enchanting_table_book.png` 原样保留）；
- 装备层类型新增鹦鹉螺相关条目（新增内容，按红线 12 不处理）。

结论：73.0 对既有实体资源包的唯一影响是僵尸鹦鹉螺贴图路径；其余为零。
