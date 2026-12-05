# 鸡纹理由 1 张拆成 3 张（format 50 → 51）

> 补丁依据：`refer/diff/50-51.patch` 的 `ChickenRenderer.java`、`ChickenRenderState.java`、`ChickenModel.java`、`ColdChickenModel.java`、`ModelLayers.java` 段。
> 资产依据：25w05a / 25w06a 客户端 JAR 逐文件 sha1 + 逐像素比对。

## 1 变化是什么

| 版本 | 文件 |
|---|---|
| 25w05a | `assets/minecraft/textures/entity/chicken.png`（64×32，调色板 PNG） |
| 25w06a | `assets/minecraft/textures/entity/chicken/temperate_chicken.png`、`cold_chicken.png`、`warm_chicken.png`（均 64×32） |

旧文件在 25w06a 的资产清单里已不存在。

## 2 逐像素证据

用 PIL 转 RGBA 后比较：

| 对比 | 尺寸 | 不同像素 |
|---|---|---|
| 旧 `chicken.png` vs `temperate_chicken.png` | 64×32 vs 64×32 | **0** |
| 旧 `chicken.png` vs `cold_chicken.png` | 64×32 vs 64×32 | 664 |
| 旧 `chicken.png` vs `warm_chicken.png` | 64×32 vs 64×32 | 496 |

即旧图与新 temperate 图**逐像素完全相同**，与 cold/warm 不同。

## 3 消费链

- 25w05a：`ChickenRenderer.CHICKEN_LOCATION = textures/entity/chicken.png`（补丁 :1493 删除），`getTextureLocation` 直接返回它（补丁 :1525 删除）。常量池里只有 `gvi.class`（ChickenRenderer）引用该字符串。
- 25w06a：`getTextureLocation` 返回 `chickenRenderState.variant.modelAndTexture().asset().texturePath()`；变体由数据包 `data/minecraft/chicken_variant/{temperate,cold,warm}.json` 定义，默认 temperate。全 JAR 的 class/json 常量池 0 处引用旧路径。
- 渲染器为每种 `ModelType` 烘焙成年/幼模型对：NORMAL 用 `ChickenModel`，COLD 用新增的 `ColdChickenModel`；warm 变体复用普通模型，只换贴图。

## 4 迁移判定（红线 12–14）

- **挪**：旧图等价于 temperate 贴图，应移动到 `assets/minecraft/textures/entity/chicken/temperate_chicken.png`。目标已存在说明作者提前适配，直接删旧图（红线 13「挪」），不得覆盖。
- **增**：cold/warm 是 25w06a 新引入的变体贴图，旧包里没有对应内容，不创建（红线 12）。
- 旧图若不处理，会成为无消费者的死文件；它不会导致加载失败，但作者的鸡贴图会完全失效。

## 5 命名注意

正确路径是 `textures/entity/chicken/temperate_chicken.png`（形容词在前）。`docs/research/migration-gaps.md` 旧的 51 行曾写作 `entity/chicken/chicken_temperate.png`，本次已更正。

## 6 项目落地（已实现）

- `IntermediatePackUpgrades` 的 `case 51` 调用 `moveTexturePairs(workspace, 51, new String[][] { { "entity/chicken", "entity/chicken/temperate_chicken" } }, true)`：目标空闲时把 PNG 与 `.mcmeta` 成对挪到新路径；目标（含边车）已被作者占用则删旧图并告警，不覆盖。
- 只处理 `assets/minecraft` 命名空间；自定义命名空间的鸡贴图原样保留（它仍走自己的模型/渲染路径，不属于原版内容变化）。
- cold/warm 贴图不创建（红线 12）。
- 测试：`IntermediateFormat51UpgradeTest` 的 `movesChickenTextureToTheTemperateVariant`、`removesChickenTextureWhenTheTemperateVariantAlreadyExists`、`leavesCustomNamespaceChickenTextureAlone`。

