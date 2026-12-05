# 新方块与新粒子：BUSH、FIREFLY_BUSH、FIREFLY

> 对应补丁：`BlockColors`（patch:1-13）、`BlockModelGenerators`（:14-34）、`ItemBlockRenderTypes`（:1058-1076）、`FireflyParticle`（:804-877，新文件 69 行）、`ParticleEngine`（:878-896）。
> 结论：全部是**新增内容**。按红线 12「增：不处理」，旧包不需要迁移，也不需要补文件；原版默认资源兜底。

## 1. 方块

| 方块 | 颜色 | 模型/物品模型 | 渲染层 |
| --- | --- | --- | --- |
| `BUSH` | 草色 tint（`BlockColors` 把 `Blocks.BUSH` 加进草色组，与 `GRASS_BLOCK`/`FERN`/`SHORT_GRASS`/`POTTED_FERN` 同组，patch:4-13） | `createCrossBlock(..., PlantType.TINTED)` + `createItemWithGrassTint`（patch:26-34） | cutout（`ItemBlockRenderTypes` 与 `FERN`/`SHORT_GRASS` 同组） |
| `FIREFLY_BUSH` | 不 tint（`EMISSIVE_NOT_TINTED`） | `createCrossBlock(..., PlantType.EMISSIVE_NOT_TINTED)` + `registerSimpleFlatItemModel`（patch:17-25） | cutout |

两者都是 cross 模型（与矮草同一类），贴图与模型由原版自带；旧资源包不覆盖它们时没有任何影响。

## 2. FIREFLY 粒子

`FireflyParticle extends TextureSheetParticle`，配套 `FireflyProvider implements ParticleProvider<SimpleParticleType>`，在 `ParticleEngine` 中注册为 `this.register(ParticleTypes.FIREFLY, FireflyProvider::new)`（patch:889-896）。

| 参数 | 值 | 来源 |
| --- | --- | --- |
| 渲染类型 | `ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT` | `getRenderType()` |
| 寿命 | `nextIntBetweenInclusive(36, 180)` tick | provider |
| 摩擦 | `friction = 0.96F` | 构造函数 |
| 初始速度 | 构造时 `xd/yd/zd *= 0.8`；provider 又用随机值覆盖（x/z ∈ `0.5 - random`，y 取 `±h`） | 构造函数 + provider |
| 尺寸 | `quadSize *= 0.75F`，再 `scale(1.5F)` ⇒ 净 1.125× | 构造函数 + provider |
| 其它 | `speedUpWhenYMotionIsBlocked = true` | 构造函数 |

行为：

- `tick()`：一旦所在方块不是空气就 `remove()`（穿进方块即消失）；否则约 5% 概率（或第 1 tick）重新给一个 ±0.05 的随机速度。
- `getLightColor(float)` 不查光照，而是按寿命比例返回 0–255 的亮度：前 30% 淡入（`g / 0.3F * 255`）、50% 之后淡出（`(1 - g) / 0.5F * 255`）、中间恒 255。
- `pickSprite(this.sprite)` 从 `ParticleTypes.FIREFLY` 对应的图集精灵里取帧。

## 3. 判定

- 资源包方面没有可迁移的东西：没有既有资源被改名、移动或改变定义。
- 如果旧包整体替换了 `particles/*.json`（粒子定义）或图集配置，新粒子可能因为图集里缺 `particle/firefly` 精灵而显示为缺失贴图；这属于「作者覆盖了原版文件」的常规风险，不是本节点引入的资源格式变更，也不按红线 12 补齐。
