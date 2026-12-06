# 着色器与贴图：光照贴图采样归一化

## 1. 9 个 core 着色器

| 文件 | 80.0 | 81.0 | 变化 |
| --- | --- | --- | --- |
| `shaders/core/block.vsh` | 727 | 711 | 删去 `in vec3 Normal;` |
| `shaders/core/terrain.vsh` | 795 | 779 | 删去 `in vec3 Normal;` |
| `shaders/core/entity.vsh` | 1,590 | 1,651 | `lightMapColor = texture(Sampler2, UV2 / 16)` → `vec2 texSize = textureSize(Sampler2, 0); lightMapColor = texture(Sampler2, vec2(UV2 / 16) / texSize)` |
| `shaders/core/item.vsh` | 761 | 822 | 同上（乘以 `minecraft_mix_light(...)` 的那一行） |
| `shaders/core/rendertype_leash.vsh` | 597 | 658 | 同上 |
| `shaders/core/rendertype_text.vsh` | 629 | 690 | 同上 |
| `shaders/core/rendertype_text_intensity.vsh` | 629 | 690 | 同上 |
| `shaders/core/rendertype_text_background.vsh` | 575 | 636 | 同上 |
| `shaders/core/rendertype_translucent_moving_block.vsh` | 645 | 706 | 同上 |

没有 `.fsh` 变化，也没有新增或删除着色器文件。

### 1.1 光照贴图采样

旧式把 `UV2 / 16`（整数除法后转成浮点）直接当归一化坐标用；新式先取 `textureSize(Sampler2, 0)`，再除以它，即把旧坐标按光照贴图的实际边长重新归一化。旧写法隐含了一个固定的贴图尺寸假设，新写法对任意尺寸都成立。

本补丁没有改光照贴图的生成代码或尺寸（`Lightmap`、`UiLightmap`、`LightmapRenderStateExtractor` 都不在 206 个文件里），`UV2` 的打包方式也没有变。因此对同一个客户端、同一张光照贴图：

- **旧覆写着色器的行为与 80.0 完全一致**（它用的仍是旧表达式，读的仍是同一张图）；
- 新写法只是让原版自己不再依赖那个隐含尺寸。

结论：**B 零影响**，不需要迁移。旧覆写既不会编译失败，也不会换一张图采样。

### 1.2 `Normal` 属性

80.0 的 `block.vsh` 与 `terrain.vsh` 只声明了 `in vec3 Normal;`，正文从未使用它；81.0 把声明删掉。旧覆写即使保留声明也能正常链接：未被使用的顶点属性会被链接器优化掉，即使保留也不会读取错误的数据。**B 零影响**。

## 2. 透明度预计算（`SpriteContents` / `MipmapGenerator` / `TextureAtlasSprite`）

- `SpriteContents` 构造时计算一次 `this.transparency = image.computeTransparency()`，新增 `transparency()` 与按子区域统计的 `computeTransparency(u0, v0, u1, v1)`（区域为整张图或整体不透明时直接返回缓存值）；`getUniqueFrames()` 的返回类型从 `IntStream` 改为 `IntList`。
- `MipmapGenerator.generateMipLevels(...)` 多收一个 `Transparency` 参数：`MipmapStrategy.AUTO` 的选择从「重新扫描首层像素找 alpha==0」改为 `transparency.hasTransparent() ? CUTOUT : MEAN`，`hasTransparentPixel(NativeImage)` 删除。mipmap 生成的其余算法不变。
- `TextureAtlasSprite.transparency()` 转发给 `SpriteContents`。

这些是内部实现，资源契约不变（`.mcmeta` 的 `mipmap_strategy`、`alpha_cutoff_bias` 语义不变）。同一份 `Transparency` 也被 `ChunkSectionLayer.byTransparency` 使用，见 [model-materials-and-render-layers.md](model-materials-and-render-layers.md)。

## 3. 12 张变更贴图（画布尺寸均不变，纯美术更新）

| 文件 | 尺寸 | 可见像素 | 差异像素 |
| --- | --- | --- | --- |
| `textures/block/crimson_roots_pot.png` | 16×16 | 63 → 60 | 3 |
| `textures/block/frogspawn.png` | 16×16 | 81 → 81 | 72 |
| `textures/block/pink_petals.png` | 16×16 | 103 → 103 | 0（仅重新编码） |
| `textures/block/respawn_anchor_top.png` | 16×512 | 8,192 → 8,192 | 4,608 |
| `textures/entity/cat/cat_british_shorthair_baby.png` | 32×32 | 362 → 362 | 4 |
| `textures/entity/horse/donkey_baby.png` | 64×64 | 1,472 → 1,520 | 344 |
| `textures/entity/horse/mule_baby.png` | 64×64 | 1,472 → 1,520 | 342 |
| `textures/entity/pig/pig_temperate_baby.png` | 32×32 | 676 → 676 | 106 |
| `textures/entity/turtle/turtle_baby.png` | 16×16 | 143 → 134 | 15 |
| `textures/entity/wolf/wolf_tame_baby.png` | 32×32 | 626 → 626 | 4 |
| `textures/entity/zombie_villager/type/plains.png` | 64×64 | 1,148 → 470 | 1,345 |
| `textures/item/pink_petals.png` | 16×16 | 80 → 79 | 1 |

画布与 UV 布局都没变，属于原版自己换图；包内覆写仍然有效，**不迁移**（红线 13「改」只针对定义变化，美术更新不在此列）。

## 4. 结论

本节点没有必须迁移的着色器：9 个文件的改动要么是删除未使用的输入，要么是把采样坐标除以贴图实际尺寸，而贴图尺寸在本节点没有变化。旧覆写在 81.0 下能编译、能链接、采样结果与 80.0 相同。
