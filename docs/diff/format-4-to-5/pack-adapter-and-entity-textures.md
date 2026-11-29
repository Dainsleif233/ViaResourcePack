# 格式 4 适配器与实体纹理像素级重排

> 依据源码补丁：[1.14.4@mojmap..1.15@mojmap.patch](../../../refer/diff/1.14.4@mojmap..1.15@mojmap.patch)（核心类：`Minecraft.java`、`PackAdapterV4.java`、`IronGolemRenderer.java`、`IronGolemCrackinessLayer.java`）。

Minecraft 1.15 将资源包格式版本由 4 提升至 **5**。为了让仅包含旧格式贴图的资源包能够在全新的图集（Sheets）和渲染架构中继续正常显示，Mojang 在客户端引入了一套比以往更为深入的**像素级运行时重排适配器（`PackAdapterV4`）**。

---

## 一、双层适配器包装架构（`createClientPackAdapter`）

在 1.14.4 及以前，客户端仅在资源包格式小于当前版本时，简单包装一个 `LegacyResourcePackAdapter`。而在 1.15 的 `Minecraft.java` 中，官方将其重构为链式多层适配结构：

```java
// net/minecraft/client/Minecraft.java (补丁行号 1730–1755)
private static UnopenedResourcePack createClientPackAdapter(
   String string, boolean bl, Supplier<Pack> supplier, Pack pack, PackMetadataSection packMetadataSection, Position position
) {
   int i = packMetadataSection.getPackFormat();
   Supplier<Pack> supplier2 = supplier;
   if (i <= 3) {
      supplier2 = adaptV3(supplier2);
   }

   if (i <= 4) {
      supplier2 = adaptV4(supplier2);
   }

   return new UnopenedResourcePack(string, bl, supplier2, pack, packMetadataSection, position);
}

private static Supplier<Pack> adaptV3(Supplier<Pack> supplier) {
   return () -> new LegacyResourcePackAdapter((Pack)supplier.get(), LegacyResourcePackAdapter.V3);
}

private static Supplier<Pack> adaptV4(Supplier<Pack> supplier) {
   return () -> new PackAdapterV4((Pack)supplier.get());
}
```

### 架构特征剖析
1. **多代向下兼容管道**：
   - 当资源包格式 `<= 3`（1.12.2 及以前）时，资源流先经过 `LegacyResourcePackAdapter.V3` 完成 1.13 扁平化映射（如 `textures/blocks` → `textures/block`），再经过 `PackAdapterV4` 完成 1.15 的像素级与图集重组；
   - 当资源包格式为 `4`（1.13 – 1.14.4）时，直接进入 `PackAdapterV4`；
   - 只有当资源包格式 `>= 5` 时，才绕过所有包装器原生直读。
2. **只读动态拦截**：
   - 原版的适配器完全工作在只读 `InputStream` 流拦截层，每次游戏启动或加载资源时，通过 `NativeImage` 在内存中动态解码 PNG、重切像素、编码并返回 `ByteArrayInputStream`。

---

## 二、`PackAdapterV4` 核心实现与拦截规则

`PackAdapterV4`（补丁行号 55274–55629）全长 350 行，实现了 `net.minecraft.server.packs.Pack` 接口，全面劫持了 `hasResource` 与 `getResource`。

### 1. 拦截清单总览

| 目标资产路径 | 拦截判定条件与动作 | 核心目的 |
| --- | --- | --- |
| `textures/entity/chest/*_left.png`, `*_right.png` | 拦截并重定向到原旧包的 `*_double.png`，调用 `fixLeftChest` / `fixRightChest` 动态切分 | 适配 1.15 将双箱拆分为独立左、右 Sprite 的图集要求 |
| `textures/entity/chest/{normal,trapped,christmas,ender}.png` | 拦截单箱材质读取，调用 `fixSingleChest` 重排像素 | 适配 1.15 单箱各面 UV 排布的镜像与平移变化 |
| `textures/entity/iron_golem/iron_golem.png` | 重定向到旧路径 `textures/entity/iron_golem.png` | 兼容铁傀儡贴图迁入二级子目录 |
| `textures/entity/conduit/{open_eye,closed_eye}.png` | 拦截并调用 `fixConduitEyeTexture` 扩大为 2x 画布 | 适配新版潮涌核心眼睛模型的 UV 坐标倍增要求 |
| `textures/entity/shield/*.png`, `textures/entity/banner/*.png` | 结合对应的 `shield_base.png` / `banner_base.png` 调用 `fixPattern` 合成 | 修复旧版图案纹理在缺失底模时的 Alpha 混合问题 |
| `textures/entity/enderdragon/dragon*.png` | 清空未映射的坐标矩形区域（置为 0） | 防止旧贴图多余杂乱像素污染或引起渲染穿崩 |
| `textures/misc/enchanted_item_glint.png` | `hasResource` 显式返回 `false` | 1.15 渲染管线全面升级，旧光效贴图被废弃，交由内置着色器生成 |
| `textures/entity/conduit/wind*.png` | `hasResource` 显式返回 `false` | 潮涌核心风环贴图在 1.15 中被废弃 |

---

## 三、箱子贴图（Chest Textures）拆分与像素重排算法

在 1.15 之前，所有双箱均共用一张宽 128、高 64 的大贴图（例如 `normal_double.png`），而单箱使用 64x64 贴图。
1.15 将箱子作为 Sprite 整合进 `textures/atlas/chest.png` 图集（详见下一分卷），要求每个箱子半边必须拥有独立的 Sprite：
- `normal_left.png`（64x64）
- `normal_right.png`（64x64）

原版通过基础切片函数 `copyRect` 进行像素拷贝：
```java
private static void copyRect(
   NativeImage src, NativeImage dest,
   int srcX, int srcY, int destX, int destY,
   int width, int height, int scale,
   boolean flipX, boolean flipY
) {
   height *= scale;
   width *= scale;
   destX *= scale;
   destY *= scale;
   srcX *= scale;
   srcY *= scale;

   for (int p = 0; p < height; p++) {
      for (int q = 0; q < width; q++) {
         dest.setPixelRGBA(
            destX + q,
            destY + p,
            src.getPixelRGBA(srcX + (flipX ? width - 1 - q : q), srcY + (flipY ? height - 1 - p : p))
         );
      }
   }
}
```

### 1. 左半双箱（`fixLeftChest`）像素重映射表
原图尺寸：128x64，目标图尺寸：64x64（`scale = j / 64`）：

| 面描述 | 源矩形 (srcX, srcY, w, h) | 目标矩形 (destX, destY) | 翻转 (flipX, flipY) |
| --- | --- | --- | --- |
| 顶盖顶面 | (29, 0, 15, 14) | (29, 0) | (false, true) |
| 顶盖底面 | (59, 0, 15, 14) | (14, 0) | (false, true) |
| 顶盖右侧面 | (29, 14, 15, 5) | (43, 14) | (true, true) |
| 顶盖正面 | (44, 14, 14, 5) | (29, 14) | (true, true) |
| 顶盖背面 | (58, 14, 15, 5) | (14, 14) | (true, true) |
| 箱体顶面 | (29, 19, 15, 14) | (29, 19) | (false, true) |
| 箱体底面 | (59, 19, 15, 14) | (14, 19) | (false, true) |
| 箱体右侧面 | (29, 33, 15, 10) | (43, 33) | (true, true) |
| 箱体正面 | (44, 33, 14, 10) | (29, 33) | (true, true) |
| 箱体背面 | (58, 33, 15, 10) | (14, 33) | (true, true) |
| 锁扣顶面 | (2, 0, 1, 1) | (2, 0) | (false, true) |
| 锁扣底面 | (4, 0, 1, 1) | (1, 0) | (false, true) |
| 锁扣右侧面 | (2, 1, 1, 4) | (3, 1) | (true, true) |
| 锁扣正面 | (3, 1, 1, 4) | (2, 1) | (true, true) |
| 锁扣背面 | (4, 1, 1, 4) | (1, 1) | (true, true) |

### 2. 右半双箱（`fixRightChest`）像素重映射表
原图尺寸：128x64，目标图尺寸：64x64：

| 面描述 | 源矩形 (srcX, srcY, w, h) | 目标矩形 (destX, destY) | 翻转 (flipX, flipY) |
| --- | --- | --- | --- |
| 顶盖顶面 | (14, 0, 15, 14) | (29, 0) | (false, true) |
| 顶盖底面 | (44, 0, 15, 14) | (14, 0) | (false, true) |
| 顶盖左侧面 | (0, 14, 14, 5) | (0, 14) | (true, true) |
| 顶盖正面 | (14, 14, 15, 5) | (43, 14) | (true, true) |
| 顶盖背面 | (73, 14, 14, 5) | (14, 14) | (true, true) |
| 箱体顶面 | (14, 19, 15, 14) | (29, 19) | (false, true) |
| 箱体底面 | (44, 19, 14, 19) | (14, 19) | (false, true) |
| 箱体左侧面 | (0, 33, 14, 10) | (0, 33) | (true, true) |
| 箱体正面 | (14, 33, 15, 10) | (43, 33) | (true, true) |
| 箱体背面 | (73, 33, 14, 10) | (14, 33) | (true, true) |
| 锁扣顶面 | (1, 0, 1, 1) | (2, 0) | (false, true) |
| 锁扣底面 | (3, 0, 1, 1) | (1, 0) | (false, true) |
| 锁扣左侧面 | (0, 1, 1, 4) | (0, 1) | (true, true) |
| 锁扣正面 | (1, 1, 1, 4) | (3, 1) | (true, true) |
| 锁扣背面 | (5, 1, 1, 4) | (1, 1) | (true, true) |

### 3. 单箱（`fixSingleChest`）像素重排
很多开发者误以为 1.15 的单箱保持不变，**事实上单箱的 UV 面排布同样发生了不可逆变化**！
若直接使用 1.14 单箱贴图，顶盖与箱体的正侧面将完全翻转。原版通过 18 组 `copyRect` 变换，将旧版单箱重新映射为符合 1.15 模型标准的新纹理。

---

## 四、铁傀儡路径重构与破损层机制

### 1. 贴图路径迁移
- 1.14.4: `assets/minecraft/textures/entity/iron_golem.png`
- 1.15+: `assets/minecraft/textures/entity/iron_golem/iron_golem.png`

`IronGolemRenderer.java`（补丁行号 45270–45275）：
```java
- private static final ResourceLocation GOLEM_LOCATION = new ResourceLocation("textures/entity/iron_golem.png");
+ private static final ResourceLocation GOLEM_LOCATION = new ResourceLocation("textures/entity/iron_golem/iron_golem.png");

  public IronGolemRenderer(EntityRenderDispatcher entityRenderDispatcher) {
     super(entityRenderDispatcher, new IronGolemModel<>(), 0.7F);
+    this.addLayer(new IronGolemCrackinessLayer(this));
     this.addLayer(new IronGolemFlowerLayer(this));
  }
```

### 2. 新增破损状态渲染层（`IronGolemCrackinessLayer`）
1.15 引入了铁傀儡受损时的裂纹显示特性。裂纹分为三级覆盖贴图（位于同一目录下）：
- `textures/entity/iron_golem/iron_golem_crackiness_low.png`
- `textures/entity/iron_golem/iron_golem_crackiness_medium.png`
- `textures/entity/iron_golem/iron_golem_crackiness_high.png`

> **红线 12 判定**：裂纹贴图是 1.15 新增机制，旧包不含此类材质，渲染时自然回退至原版默认裂纹资源；而基础贴图 `iron_golem.png` 属于既有内容的路径变更，必须执行迁移重命名。

---

## 五、潮涌核心（Conduit）与其它纹理修正

### 1. 潮涌核心眼睛倍率调整
`ConduitRenderer` 在 1.15 中重构了网格 UV。旧贴图在 1.15 模型上会导致贴图坐标只占四分之一。
`PackAdapterV4.fixConduitEyeTexture` 强制将画布宽和高扩大为原来的 **2 倍**（`2 * i, 2 * j`），并将原图像素平铺到左上角：
```java
public static InputStream fixConduitEyeTexture(InputStream inputStream) throws IOException {
   try (NativeImage nativeImage = NativeImage.read(inputStream)) {
      int i = nativeImage.getWidth();
      int j = nativeImage.getHeight();
      try (NativeImage nativeImage2 = new NativeImage(2 * i, 2 * j, true)) {
         copyRect(nativeImage, nativeImage2, 0, 0, 0, 0, i, j, 1, false, false);
         return new ByteArrayInputStream(nativeImage2.asByteArray());
      }
   }
}
```

### 2. 末影龙贴图脏像素清理
原版发现大量自定义资源包在末影龙贴图（`textures/entity/enderdragon/dragon.png` 与 `dragon_exploding.png`）的空白区域残留杂乱无用像素，在 1.15 新光照和着色渲染下会出现反光斑点。
`PackAdapterV4` 在加载时强制将 `Y: 88*i ~ 200*i`、`X: 56*i ~ 112*i` 的矩形区域全部置零清除。

### 3. 附魔光效材质屏蔽
在 1.14 中，附魔物品表面的光晕通过 `textures/misc/enchanted_item_glint.png` 进行多重纹理贴图叠加。
在 1.15 引入 `RenderType.glint()` / `RenderType.entityGlint()` 之后，光效的纹理坐标生成和动画由着色器与混合模式直接接管，旧贴图不再被读取，因此在 `PackAdapterV4.hasResource` 中直接返回 `false`。
