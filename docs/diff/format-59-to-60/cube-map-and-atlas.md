# 59 → 60 立方体贴图与状态效果图集合并

本文件是 [format-59-to-60](README.md) 的子文档，记录两处结构性变更：全景图从「六张独立纹理」改为单张 GPU 立方体贴图，以及 `atlases/mob_effects.json` 并入 `atlases/gui.json`。

## 1. 立方体贴图的面序问题

### 1.1 关键事实：文件名没变

`CubeMapTexture` 的骨架（[59-60.patch:3382](../../../refer/diff/59-60.patch#L3382)）：

```java
public class CubeMapTexture extends ReloadableTexture {
    private static final String[] SUFFIXES = new String[]{"_1.png", "_3.png", "_5.png", "_4.png", "_0.png", "_2.png"};
    …
}
```

`loadContents` 先 `TextureContents.load(resourceManager, resourceLocation.withSuffix(SUFFIXES[0]))` 取基准宽高 `i`、`j`，再 `new NativeImage(i, j * 6, false)`，逐块 `copyRect(nativeImage, 0, 0, 0, k * j, i, j, false, true)`。

因为 `withSuffix` 是**字符串拼接**而非替换，基准 location 是 `textures/gui/title/background/panorama`，所以六层依次读：

| 层 k | SUFFIXES[k] | 实际文件 |
| --- | --- | --- |
| 0 | `_1.png` | `panorama_1.png` |
| 1 | `_3.png` | `panorama_3.png` |
| 2 | `_5.png` | `panorama_5.png` |
| 3 | `_4.png` | `panorama_4.png` |
| 4 | `_0.png` | `panorama_0.png` |
| 5 | `_2.png` | `panorama_2.png` |

### 1.2 这个顺序不是乱序

GL 立方体贴图的六个面有固定枚举顺序：**+X, −X, +Y, −Y, +Z, −Z**（对应 `GL_TEXTURE_CUBE_MAP_POSITIVE_X` 起连续 6 个 target）。`doLoad` 用 `gpuDevice.createTexture(…, 21, TextureFormat.RGBA8, i, j, 6, 1)` 建 6 层纹理、逐层 `writeToTexture(…, k, …, 0, j * k)` 写入。于是层序与面序的映射就是：

| 层 k | GL 面 | 25w18a 时该文件代表的方位 |
| --- | --- | --- |
| 0 | +X | `panorama_1.png` |
| 1 | −X | `panorama_3.png` |
| 2 | +Y | `panorama_5.png` |
| 3 | −Y | `panorama_4.png` |
| 4 | +Z | `panorama_0.png` |
| 5 | −Z | `panorama_2.png` |

旧版（25w18a）`CubeMap` 是逐面 `bindSampler("Sampler0", …getTexture(this.sides.get(n)))` + 逐面 `drawIndexed(0, 6 * n, 6, 1)`，顶点里带 UV，每个面单独绑定一张 2D 纹理；顶点的 UV 与面序 $(n)$ 一一对应。新旧两版的**方位约定完全一致**，只是旧版用 24 个顶点 + 6 次绑定，新版用 36 个索引 + 一次采样。所以 `SUFFIXES` 的排列只是在把「按文件名数字 0..5 排列」翻译成「按 GL 面序排列」，**不改变任何一张图所代表的方位**。

### 1.3 因此：不存在文件名迁移

旧包提供的 `panorama_0.png … panorama_5.png` 在 60 仍被同一批文件名读取。**「重排 panorama_0..5 让顺序对上」是一个伪造迁移**——它会把 +Z 面放到 +X 位置，天空整体错位，而且因为不崩不报错，几乎不可能被发现。

真正需要迁移的是**尺寸契约**：`CubeMapTexture` 要求六面同尺寸，且立方体贴图要求六个面等面积 ⇒ 必须正方形。任一不符直接抛：

```
IOException("Image dimensions of cubemap '" + resourceLocation + "' sides do not match: part 0 is " + i + "x" + j + ", but part " + k + " …")
```

这正是项目 [PanoramaCubeMapUpgrade](../../../src/main/java/top/syshub/viarp/convert/intermediate/PanoramaCubeMapUpgrade.java) 的唯一职责，见主文档 §4.1。

### 1.4 渲染链路的其它变化（无资源包面）

| 项目 | 25w18a | 25w19a |
| --- | --- | --- |
| 顶点格式 | `DefaultVertexFormat.POSITION_TEX`，24 顶点带 UV | `DefaultVertexFormat.POSITION`，24 顶点纯位置 |
| 绘制 | 4 个抖动 pass × 6 次 `drawIndexed(0, 6*n, 6, 1)` | 单次 `drawIndexed(0, 0, 36, 1)` |
| 采样 | 逐面 `bindSampler("Sampler0", 单面纹理)` | 一次 `bindSampler("Sampler0", 立方体贴图 view)` |
| 顶点着色器 | `core/position_tex` | `core/panorama`（新增） |
| 片元采样器 | `uniform sampler2D Sampler0; in vec2 texCoord0;` | `uniform samplerCube Sampler0; in vec3 texCoord0;` |
| 纹理注册 | `for (ResourceLocation r : sides) registerForNextReload(r)` | `register(location, new CubeMapTexture(location))` |
| 存放位置 | `Screen.CUBE_MAP`（静态） | `GameRenderer.cubeMap` 与 `.panorama` 实例字段 |

## 2. mob_effect 图集合并

### 2.1 差分的两面

| 版本 | `atlases/mob_effects.json` | `atlases/gui.json` |
| --- | --- | --- |
| 25w18a | 存在，`{"sources":[{"type":"minecraft:directory","prefix":"","source":"mob_effect"}]}` | 单源：`DirectoryLister("gui/sprites", "")` |
| 25w19a | **删除** | 双源：`List.of(new DirectoryLister("gui/sprites", ""), new DirectoryLister("mob_effect", "mob_effect/"))` |

Java 侧配套删除：`AtlasIds.MOB_EFFECTS` 常量、`MobEffectTextureManager` 整文件、`Minecraft.getMobEffectTextures()`；取图改走 `Gui.java` 的 `.map(resourceLocation -> resourceLocation.withPrefix("mob_effect/"))`。

### 2.2 包内情形的四种分支

| 包内含 | 正确处置 | 项目现状 |
| --- | --- | --- |
| 只有 `mob_effects.json` | 把它按 `mob_effect/` 前缀转成源，追加进 gui.json | **已实现**（目标不存在时生成） |
| 只有 `gui.json` | 不需要动 | 不动 |
| 两者都有 | 需人工判断 gui.json 是否已含 `mob_effect` 源 | **保留双方 + 警告**（部分） |
| 都没有 | 不需要动 | 不动 |

第三种情形之所以保守，是因为「重复源是否有害」没有定论。若将来补齐，判据可以是「扫 gui.json 的 sources 里是否已有 `source == "mob_effect"` 的 directory 源」——已有就不插，没有才插。

### 2.3 前缀插入的两种源类型

项目的 `migrateMobEffectsSource` 处理方式（[IntermediatePackUpgrades.java:601-628](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L601-L628)）：

| 源类型 | 改造 |
| --- | --- |
| `directory` / `minecraft:directory` | `prefix → "mob_effect/" + prefix`（旧 prefix 常为空串，结果即 `mob_effect/`） |
| `single` / `minecraft:single` | 在**命名空间分隔符之后**插入 `mob_effect/`：`ns:path → ns:mob_effect/path`（保留 namespace，不写死 `minecraft:`） |
| 其它 | 返回 null ⇒ 整体放弃并保留原文件 |

第二种保留 namespace 的做法很重要：旧包的 `single` 源可能指向自定义命名空间的纹理，若写死 `minecraft:mob_effect/` 就会指向不存在的图。

## 3. 观察项

1. **顺序常量的判定要看消费端怎么用**：`SUFFIXES` 读起来像随机排列，但它是 GL 面序的翻译表。判断方法不是「这个数组排得对不对」，而是「第 k 层被写到哪个 GL target」——`copyRect(…, k*j, …)` 与 `writeToTexture(…, k, …)` 里的 `k` 就是 GL 层号。
2. **「文件被删除」要追到内容去向**：`mob_effects.json` 没了，源被搬进 `gui.json`。判定 C 类时必须区分「移除」与「合并」——前者删了就没，后者删了要重建。
3. **尺寸契约比路径契约更隐蔽**：全景的文件名一字未变，变的是「六面必须同尺寸正方形」。这类变更不会出现在路径差分里，只能从消费者代码读出来（`copyRect` 的基准宽高 + 抛错分支）。
