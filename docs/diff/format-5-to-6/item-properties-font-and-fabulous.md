# 物品属性注册表、字体排版与极佳渲染

> 依据源码补丁：[1.15.2@mojmap..1.16.2@mojmap.patch](../../../refer/diff/1.15.2@mojmap..1.16.2@mojmap.patch)（核心类：`ItemProperties.java`、`StringSplitter.java`、`Font.java`、`GpuWarnlistManager.java`、`PiglinModel.java`）。

除了方块状态与资源包管理体系的重构外，1.15.2 至 1.16.2 期间在客户端渲染子系统中还引入了若干项对资源包模型谓词、字体排版与后处理着色器产生深远影响的技术重组。

---

## 一、物品模型属性统一注册表（`ItemProperties.java`）

在 1.15 及以前，控制物品模型根据 NBT 或状态动态切换（例如弓拉弦进度、时钟表盘指针、指南针朝向）的 `ItemPropertyFunction` 往往硬编码分散在各 `Item` 类的构造方法或静态代码块中，缺乏集中管理。
1.16.2 新增了 **`net.minecraft.client.renderer.item.ItemProperties.java`**（补丁行号 41644–41960，+315 行代码），建立了集中的模型谓词注册中心。

### 1. 通用与特定物品属性收拢
```java
public class ItemProperties {
   private static final Map<ResourceLocation, ItemPropertyFunction> GENERIC_PROPERTIES = Maps.newHashMap();
   private static final Map<Item, Map<ResourceLocation, ItemPropertyFunction>> PROPERTIES = Maps.newHashMap();

   // 通用耐久度属性
   private static final ResourceLocation DAMAGED = new ResourceLocation("damaged");
   private static final ResourceLocation DAMAGE = new ResourceLocation("damage");

   public static void register(Item item, ResourceLocation name, ItemPropertyFunction func) {
      PROPERTIES.computeIfAbsent(item, i -> Maps.newHashMap()).put(name, func);
   }
}
```

### 2. 1.16 新增与重构的核心谓词
- **磁石指南针（`lodestone_tracker`）**：
  ```java
  register(Items.COMPASS, new ResourceLocation("lodestone_tracker"), (stack, level, entity) -> {
     return CompassItem.isLodestoneCompass(stack) ? 1.0F : 0.0F;
  });
  ```
  在 1.16 引入磁石（Lodestone）后，指南针模型除了基于角度的 32 帧指向动画外，新增了判断是否绑定磁石的独立谓词；
- **时钟与下界环境**：时钟（`time`）在非主世界（如地狱维度）增加了随机晃动的计算逻辑；
- **弩与投射物**：支持烟花火箭装填状态（`firework`）以及拉弦四段进度（`pull`、`pulling`、`charged`）。

> **资源包制作启示**：所有自定义资源包中声明的 `overrides` 规则，其 `predicate` 键名必须严格与 `ItemProperties` 中注册的 `ResourceLocation` 一一对应。

---

## 二、文本排版与字体渲染引擎升级

在 1.15 中，文本换行与双向文字（如从右向左书写的阿拉伯语与希伯来语）处理逻辑散落在 `Font.java` 中，存在严重的性能损耗与文本折断错位问题。
1.16.2 引入了现代化的文本断行与排版引擎：

### 1. 新增 `StringSplitter.java`（+440 行）
- 专职负责基于字宽的折行算法（Word Wrap）、双向文字重排（Bi-directional / Bidi Text Reordering）与光标命中测试（Hit Testing）；
- 替代了旧的硬编码字符遍历，大幅提升大段文本的渲染排版帧率。

### 2. 格式化字符序列（`FormattedCharSequence`）
- 抽象出轻量级的 `FormattedCharSequence`，将富文本组件（`Component`）的样式（颜色、粗体、下划线、点击事件）在进入渲染循环前预先编译为扁平的字符流；
- `Font.draw` 系列方法全面改写为接收 `FormattedCharSequence`，避免在每帧渲染时重复解析 JSON 文本样式树。

### 3. 多行标签组件（`MultiLineLabel.java`）
- 彻底淘汰了在各 GUI 界面手工计算文本高度和垂直偏移的旧做法，界面文字绘制全面标准化。

---

## 三、Fabulous（极佳）画质与 GPU 兼容性黑名单

1.16 引入了第四档图像品质设置——**“极佳（Fabulous!）”**，旨在彻底解决 Minecraft 长期以来的半透明深度排序穿透缺陷（如水下看不清云层、手持染色玻璃遮挡水面等）。

### 1. 分层半透明后处理着色器（`transparency.json`）
补丁新增了 `assets/minecraft/shaders/post/transparency.json`：
- 在渲染管线中开辟独立的半透明色彩缓冲区与深度缓冲区；
- 通过多重渲染目标（MRT）技术，在帧末执行全屏后期合成通道，实现物理级准确的透明层级混合。

### 2. GPU 兼容性检测器（`GpuWarnlistManager.java`）
极佳画质依赖现代 OpenGL 扩展。部分老旧显卡或集成显卡（尤其是部分 Intel HD Graphics 型号）在开启此模式时会导致全屏黑屏或崩溃。
补丁新增 `GpuWarnlistManager.java`（+218 行），读取 `assets/minecraft/gpu_warnlist.json`：
- 在启动时扫描显卡供应商与驱动版本；
- 若命中黑名单，禁用“极佳”画质选项并弹出兼容性警示对话框。

---

## 四、经典实体模型演进与红线 12 判定

### 1. 僵尸猪人的历史终结
在 1.16.2 补丁中，存在十年的经典生物“僵尸猪人”相关类被彻底删除：
- `net/minecraft/client/renderer/entity/PigZombieRenderer.java`（**彻底删除**）
- 材质 `textures/entity/zombie_pigman.png` 正式被废弃，被全新的**僵尸猪灵（`ZombifiedPiglin`）**及贴图 `textures/entity/piglin/zombified_piglin.png` 取代；
- 新增猪灵模型 `PiglinModel.java` 与下界特有生物模型 `StriderModel.java`（炽足兽）、`HoglinModel.java`（疣猪兽）。

### 2. 红线 12 原则核对
> **严格定义变更准则**：
> 迁移的职责严格限定为「旧资源包中已存在的内容，在新版本中的定义方式发生变化时的等价适配」；新版本新增的特性、方块、物品、实体贴图一律不猜测、不补齐、不伪造，交由游戏原版默认资源兜底。

- 僵尸猪灵、猪灵、炽足兽等属于 1.16 下界更新全面换代的全新实体体系，其模型骨骼、动作动画与贴图布局与旧版僵尸猪人完全不具备等价映射关系；
- 旧资源包未提供新生物资产时，游戏引擎自动读取原版核心 jar 资产兜底，ViaResourcePack 严格遵循此项红线，不进行任何凭空捏造。
