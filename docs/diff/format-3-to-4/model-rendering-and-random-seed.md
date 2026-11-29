# 模型渲染管线与随机种子传播机制

> 依据源码补丁：[17w47b@feather..17w48a@feather.patch](../../../refer/diff/17w47b@feather..17w48a@feather.patch)
> 核心涉及文件：
> - 烘焙模型接口与实现：
>   - `net/minecraft/client/render/model/block/BakedModel.java`（补丁行号 `787–802`）
>   - `net/minecraft/client/render/model/block/BasicBakedModel.java`（补丁行号 `803–855`）
>   - `net/minecraft/client/render/model/block/MultiPartBakedModel.java`（补丁行号 `876–896`）
>   - `net/minecraft/client/render/model/block/WeightedBakedModel.java`（补丁行号 `897–917`）
>   - `net/minecraft/client/resource/model/EmptyBakedModel.java`（补丁行号 `1231–1246`）
> - 模型渲染器与调度：
>   - `net/minecraft/client/render/block/BlockModelRenderer.java`（补丁行号 `711–766`）
>   - `net/minecraft/client/render/block/BlockRenderDispatcher.java`（补丁行号 `767–786`）
>   - `net/minecraft/client/render/entity/ItemRenderer.java`（补丁行号 `770–786`）
> - 模型与图集诊断：
>   - `net/minecraft/client/render/model/block/ModelBakery.java`（补丁行号 `856–875`）
>   - `net/minecraft/client/render/texture/TextureAtlas.java`（补丁行号 `1200–1215`）

---

## 一、 `BakedModel.getQuads` 接口重大升级：`randomSeed` 参数引入

在 1.12.2（格式 3）及更早版本中，模型烘焙面（`BakedQuad`）的获取方法签名仅接收三项参数：
```java
List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction direction, Random random);
```

这种设计存在严重的随机稳定性隐患：由于每个方块在分块网格（Chunk Mesh）构建时共享渲染器传入的同一个 `Random` 实例，当模型包含权重多变体（`WeightedBakedModel`）或随机旋转时，渲染执行顺序的微小改变就会导致方块变体在不同帧、不同视距或重新分块时发生随机跳变（Texture Frying / Z-Flicker）。

在快照 `17w48a` 中，Mojang 对整个渲染层实施了确定性随机重构，在接口中显式增加了 64 位整型种子参数 `long randomSeed`：

```java
// BakedModel.java:18-22，补丁行号 796-798
-  List<BakedQuad> getQuads(@Nullable BlockState blockState, @Nullable Direction direction, Random random);
+  List<BakedQuad> getQuads(@Nullable BlockState blockState, @Nullable Direction direction, Random random, long randomSeed);
```

---

## 二、 方块世界坐标哈希注入机制（`BlockModelRenderer`）

为了保证同一个世界坐标处的方块变体具有恒定不变的渲染表现，`BlockModelRenderer` 在平滑光照（Ambient Occlusion）与平面光照渲染路径中，全量引入了空间哈希种子注入：

```java
// BlockModelRenderer.java:55–65，平滑光照路径
   public boolean tesselateWithAmbientOcclusion(...) {
      // ...
      BlockModelRenderer.AmbientOcclusionFace ambientOcclusionFace = new BlockModelRenderer.AmbientOcclusionFace();
+     long l = MathHelper.hashCode(blockPos); // 基于方块三维坐标产生唯一确定性 64 位哈希

      for (Direction direction : Direction.values()) {
-        List<BakedQuad> list = bakedModel.getQuads(blockState, direction, random);
+        List<BakedQuad> list = bakedModel.getQuads(blockState, direction, random, l);
         // ...
      }

-     List<BakedQuad> list2 = bakedModel.getQuads(blockState, null, random);
+     List<BakedQuad> list2 = bakedModel.getQuads(blockState, null, random, l);
      // ...
   }
```

#### 架构优势：
1. **渲染确定性**：无论该方块是在主视锥裁剪内、异步分块线程中、还是阴影通道中渲染，其传入的 `randomSeed` 恒等于其世界坐标的空间哈希，变体选择绝对恒定；
2. **多线程安全**：不再依赖全局可变的 `Random` 内部线性同余生成器（LCG）状态，避免多线程异步区块构建时的并发竞态污染。

---

## 三、 多变体与权重模型的种子消费架构

接口变动直接影响了全部烘焙模型的实现子类：

### 1. 权重模型无锁快速分派（`WeightedBakedModel.java`，补丁行号 `907–913`）
在旧版中，权重选择需要调用 `random.nextInt(totalWeight)`；而在 `17w48a` 中，直接利用传入的高熵空间种子进行位移取模，彻底消除了伪随机数生成器的调用开销：
```java
// WeightedBakedModel.java:23–27
public List<BakedQuad> getQuads(@Nullable BlockState blockState, @Nullable Direction direction, Random random, long randomSeed) {
   return ((WeightedBakedModel.ModelEntry)WeightedPicker.getAt(
       this.models, 
       Math.abs((int)randomSeed >> 16) % this.totalWeight // 直接消费 randomSeed 高 16 位！
   )).model.getQuads(blockState, direction, random, randomSeed);
}
```

### 2. 复合多部分模型级联传播（`MultiPartBakedModel.java`，补丁行号 `886–892`）
`MultiPartBakedModel` 遍历所有通过谓词测试（`predicate.test(blockState)`）的子模型时，将 `randomSeed` 原样向下透传：
```java
// MultiPartBakedModel.java:41–48
for (MultiPartBakedModel.Entry entry : this.selectors) {
   if (entry.predicate.test(blockState)) {
      list.addAll(entry.model.getQuads(blockState, direction, random, randomSeed));
   }
}
```

---

## 四、 物品渲染与破坏开采遮罩特化

### 1. 物品渲染固定常数种子（`ItemRenderer.java`，补丁行号 `776–784`）
由于手持物品或掉落物不具备固定的世界坐标方块，物品渲染管线统一注入固定常数种子 `42L`：
```java
// ItemRenderer.java:79–86
Tesselator tesselator = Tesselator.getInstance();
BufferBuilder bufferBuilder = tesselator.getBuffer();
bufferBuilder.begin(7, DefaultVertexFormat.BLOCK_NORMALS);
+ long l = 42L;
Random random = new Random(42L);

for (Direction direction : Direction.values()) {
-  this.renderQuads(bufferBuilder, bakedModel.getQuads(null, direction, random), i, itemStack);
+  this.renderQuads(bufferBuilder, bakedModel.getQuads(null, direction, random, 42L), i, itemStack);
}
```
这一设计确保了相同物品在物品栏、快捷栏以及手持视角下的模型状态完全一致，不会因为掉落物物理旋转而产生纹理跳变。

### 2. 开采破坏进度动画重构（`BlockRenderDispatcher.java` 与 `BasicBakedModel.Builder`）
在玩家挖掘方块展示开采破坏裂纹（0–9 阶段纹理）时，破坏遮罩 Quad 的构建器同步接收方块空间种子：
```java
// BlockRenderDispatcher.java:38–45
public void renderMiningProgress(...) {
   if (blockState.getRenderType() == RenderType.MODEL) {
      BakedModel bakedModel = this.modelShaper.getModel(blockState);
+     long l = MathHelper.hashCode(blockPos);
+     this.random.setSeed(l);
+     BakedModel bakedModel2 = new Builder(blockState, bakedModel, textureAtlasSprite, this.random, l).build();
      // ...
   }
}
```
在 `BasicBakedModel.Builder` 内部，通过该种子获取当前方块实际生效的 Quad 几何形态，使得裂纹能够精确贴合带随机变体的方块表面，彻底杜绝了旧版裂纹悬空与朝向不匹配的 Bug。

---

## 五、 模型与图集解析异常日志参数化重构

在 `17w48a` 中，Mojang 对模型加载中心 `ModelBakery` 与图集中心 `TextureAtlas` 的异常输出进行了规范化治理：

```java
// ModelBakery.java:232，补丁行号 862
- LOGGER.error("Encountered an exception when loading model definition of model " + identifier2, iOException);
+ LOGGER.error("Encountered an exception when loading model definition of model {} : {}", identifier2, iOException);

// ModelBakery.java:360，补丁行号 871
- LOGGER.warn("Unable to load item model: '{}' for item: '{}'", identifier, identifier2, exception);
+ LOGGER.warn("Unable to load item model: '{}' for item: '{}': {}", identifier, identifier2, exception);

// TextureAtlas.java:85，补丁行号 1205
- LOGGER.error("Unable to parse metadata from {}", identifier2, runtimeException);
+ LOGGER.error("Unable to parse metadata from {} : {}", identifier2, runtimeException);
```

#### 意义：
- 由早期的字符串拼接（`+ identifier2`）转为带类型参数的 slf4j 风格占位符 `{}`；
- 避免了在解析百万字节的密集模型 JSON 发生语法错误时频繁产生字符串中间对象垃圾；
- 保证了在模型定义或 `.mcmeta` 元数据损坏时，错误堆栈能够被异常捕获器完整结构化保留。
