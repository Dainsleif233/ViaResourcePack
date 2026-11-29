# 实体渲染器架构拆分、新生物引入与 Shulker 贴图重构

> 依据源码补丁：[1.10.2@mcp..1.11@mcp.patch](../../../refer/diff/1.10.2@mcp..1.11@mcp.patch)
> 核心涉及文件：
> - 僵尸族：`net/minecraft/client/renderer/entity/RenderZombie.java`（`12781–12896`）、`RenderHusk.java`（新增类，`11832–11860`）、`RenderZombieVillager.java`（新增类，`12897–12947`）
> - 骷髅族：`net/minecraft/client/renderer/entity/RenderSkeleton.java`（`12497–12546`）、`RenderStray.java`（新增类，`12591–12614`）、`RenderWitherSkeleton.java`（新增类，`12732–12758`）、`layers/LayerSkeletonType.java`（**已删除**，`13293–13329`）、`layers/LayerStrayClothing.java`（新增类，`13342–13376`）
> - 守卫者族：`net/minecraft/client/renderer/entity/RenderGuardian.java`（`11720–11779`）、`RenderElderGuardian.java`（新增类，`11319–11345`）
> - 马族：`net/minecraft/client/renderer/entity/RenderHorse.java`（`11780–11831`）、`RenderAbstractHorse.java`（新增类，`11145–11191`）、`net/minecraft/client/model/ModelHorse.java`（`6427–6740`）
> - 潜影贝与潜影箱：`net/minecraft/client/renderer/entity/RenderShulker.java`（`12416–12496`）、`net/minecraft/client/renderer/tileentity/TileEntityShulkerBoxRenderer.java`（新增类，`14182–14281`）、`net/minecraft/client/model/ModelShulker.java`（`6975–7009`）
> - 1.11 新生物：`RenderEvoker.java`（`11442–11469`）、`RenderVindicator.java`（`12665–12714`）、`RenderVex.java`（`12615–12653`）、`RenderEvokerFangs.java`（`11470–11517`）、`RenderLlama.java`（`11894–11922`）、`RenderLlamaSpit.java`（`11923–11967`）、`layers/LayerLlamaDecor.java`（`13222–13272`）
> - 全局注册中心：`net/minecraft/client/renderer/entity/RenderManager.java`（`11968–12162`）

---

## 一、 实体变种面向对象解耦（变种实体拆分）

在 1.10.2 中，许多生物变种（如尸壳、流浪者、凋灵骷髅、远古守卫者、驴、骡等）在代码中与基础生物挤在同一个实体类与同一个渲染器中，通过内部枚举（`ZombieType`、`SkeletonType`、`HorseType`）或 NBT 标记在渲染循环中进行 `switch/case` 分支判定，并动态切换模型缩放比（`GlStateManager.scale`）和图层覆盖物。

在 1.11 中，Mojang 对整个实体系统进行了面向对象的模块化重构：**为每个变种建立完全独立的实体类与专职渲染器**。

### 1. 拆分前后对比表

| 基础实体 | 1.10.2 集中渲染器 | 1.11 拆分后独立实体与渲染器 | 渲染模型与缩放调整 | 对应贴图路径（1.10.2 ↔ 1.11） |
| --- | --- | --- | --- | --- |
| **僵尸** | `RenderZombie` | `EntityZombie` → `RenderZombie` | `ModelZombie`，scale `1.0F` | `textures/entity/zombie/zombie.png`（不变） |
| **尸壳** | 同上（`ZombieType.HUSK`，分支放大 `1.0625F`） | `EntityHusk` → `RenderHusk` | `ModelZombie`，`preRenderCallback` 固定缩放 `1.0625F` | `textures/entity/zombie/husk.png`（不变） |
| **僵尸村民** | 同上（`isVillager()`，分支加载 6 种职业贴图） | `EntityZombieVillager` → `RenderZombieVillager` | `ModelZombieVillager` | `textures/entity/zombie_villager/zombie_*.png`（不变） |
| **骷髅** | `RenderSkeleton` | `EntitySkeleton` → `RenderSkeleton` | `ModelSkeleton`，scale `1.0F` | `textures/entity/skeleton/skeleton.png`（不变） |
| **流浪者** | 同上（通过 `LayerSkeletonType` 额外叠加衣物贴图） | `EntityStray` → `RenderStray` | `ModelSkeleton`，挂载 `LayerStrayClothing` | 主体：`textures/entity/skeleton/stray.png`；外衣：`textures/entity/skeleton/stray_overlay.png`（不变） |
| **凋灵骷髅** | 同上（`SkeletonType.WITHER`，分支放大 `1.2F`） | `EntityWitherSkeleton` → `RenderWitherSkeleton` | `ModelSkeleton`，`preRenderCallback` 固定缩放 `1.2F` | `textures/entity/skeleton/wither_skeleton.png`（不变） |
| **守卫者** | `RenderGuardian` | `EntityGuardian` → `RenderGuardian` | `ModelGuardian`，scale `0.5F` | `textures/entity/guardian.png`（不变） |
| **远古守卫者**| 同上（`isElder()`，分支放大 `2.35F`） | `EntityElderGuardian` → `RenderElderGuardian` | `ModelGuardian`，`preRenderCallback` 固定缩放 `2.35F` | `textures/entity/guardian_elder.png`（不变） |
| **普通马** | `RenderHorse` | `EntityHorse` → `RenderHorse` | `ModelHorse`，分层纹理贴图合成 | `textures/entity/horse/...`（分层纹理缓存） |
| **驴** | 同上（`HorseType.DONKEY`，缩放 `0.87F`） | `EntityDonkey` → `RenderAbstractHorse` | `ModelHorse`，`preRenderCallback` 固定缩放 `0.87F` | `textures/entity/horse/donkey.png`（不变） |
| **骡** | 同上（`HorseType.MULE`，缩放 `0.92F`） | `EntityMule` → `RenderAbstractHorse` | `ModelHorse`，`preRenderCallback` 固定缩放 `0.92F` | `textures/entity/horse/mule.png`（不变） |
| **僵尸马** | 同上（`HorseType.ZOMBIE`） | `EntityZombieHorse` → `RenderAbstractHorse` | `ModelHorse` | `textures/entity/horse/horse_zombie.png`（不变） |
| **骷髅马** | 同上（`HorseType.SKELETON`） | `EntitySkeletonHorse` → `RenderAbstractHorse` | `ModelHorse` | `textures/entity/horse/horse_skeleton.png`（不变） |

### 2. 关键图层改动：`LayerSkeletonType` 的废弃

在 1.10.2 中：
- 流浪者的外层衣物贴图（`stray_overlay.png`）是由通用的 `LayerSkeletonType` 在 `RenderSkeleton` 内部根据实体的骨架类型动态绘制的。
在 1.11 中：
- `LayerSkeletonType.java` 被**直接彻底删除**（补丁行号 `13293–13329`）；
- 原版新建了单一职责的 `LayerStrayClothing.java`（补丁行号 `13342–13376`），仅在 `RenderStray` 构造函数中进行装配：
  ```java
  public RenderStray(RenderManager renderManager) {
     super(renderManager);
     this.addLayer(new LayerStrayClothing(this));
  }
  ```

---

## 二、 关键事实：变种贴图路径完全没有发生改变

深入对比 1.10.2 与 1.11 的贴图引用源码可知：
1. **路径本身在 1.10 引入变种时就已经是完全独立的**：
   例如，尸壳在 1.10.2 中的贴图常量就是 `textures/entity/zombie/husk.png`；流浪者在 1.10.2 中就是 `textures/entity/skeleton/stray.png`；驴与骡在 1.10.2 中就是 `textures/entity/horse/donkey.png` 与 `textures/entity/horse/mule.png`。
2. **拆分的是 Java 渲染架构，而不是磁盘资产路径**：
   拆分后，新渲染器类（如 `RenderHusk`）仅仅是将原先写在父类里的私有静态常量提取到了新类中：
   ```java
   // RenderHusk.java
   private static final ResourceLocation HUSK_ZOMBIE_TEXTURES = new ResourceLocation("textures/entity/zombie/husk.png");
   ```
   **这对资源包而言是一个极大利好：虽然原版实体架构发生了翻天覆地的重构，但资源包中所有变种生物的现有贴图路径保持 100% 相同，不需要任何路径重命名或移动操作！**

---

## 三、 潜影贝与潜影箱贴图重大重构（突破性变更）

与上述生物不同，**潜影贝（Shulker）在 1.11 发生了一次关键的贴图机制变革**：

### 1. 单张 `endergolem.png` 废弃

在 1.9 与 1.10.2 中，潜影贝仅有一种默认颜色，其渲染器中硬编码为：
```java
// 1.10.2 RenderShulker.java
private static final ResourceLocation SHULKER_ENDERGOLEM_TEXTURE = new ResourceLocation("textures/entity/shulker/endergolem.png");
```

而在 1.11 补丁中（行 `12416–12496`），原版为潜影贝增加了染色特性，并将该常量重构为一个**包含 16 种颜色的数组**：

```java
// 1.11 RenderShulker.java
public static final ResourceLocation[] SHULKER_ENDERGOLEM_TEXTURE = new ResourceLocation[]{
   new ResourceLocation("textures/entity/shulker/shulker_white.png"),
   new ResourceLocation("textures/entity/shulker/shulker_orange.png"),
   new ResourceLocation("textures/entity/shulker/shulker_magenta.png"),
   new ResourceLocation("textures/entity/shulker/shulker_light_blue.png"),
   new ResourceLocation("textures/entity/shulker/shulker_yellow.png"),
   new ResourceLocation("textures/entity/shulker/shulker_lime.png"),
   new ResourceLocation("textures/entity/shulker/shulker_pink.png"),
   new ResourceLocation("textures/entity/shulker/shulker_gray.png"),
   new ResourceLocation("textures/entity/shulker/shulker_silver.png"),
   new ResourceLocation("textures/entity/shulker/shulker_cyan.png"),
   new ResourceLocation("textures/entity/shulker/shulker_purple.png"),
   new ResourceLocation("textures/entity/shulker/shulker_blue.png"),
   new ResourceLocation("textures/entity/shulker/shulker_brown.png"),
   new ResourceLocation("textures/entity/shulker/shulker_green.png"),
   new ResourceLocation("textures/entity/shulker/shulker_red.png"),
   new ResourceLocation("textures/entity/shulker/shulker_black.png")
};

protected ResourceLocation getEntityTexture(EntityShulker entityShulker) {
   return SHULKER_ENDERGOLEM_TEXTURE[entityShulker.getColor().getMetadata()];
}
```

- 原有的 `endergolem.png` 被从原版资源中正式删除；
- 经典的未染色/默认紫色潜影贝对应数组中的 `shulker_purple.png`（元数据 10）。

### 2. 潜影箱方块实体渲染器复用（`TileEntityShulkerBoxRenderer`）

在 1.11 新增的 `TileEntityShulkerBoxRenderer.java`（行 `14182–14281`）中，潜影箱不仅使用了潜影贝的模型（`ModelShulker`），而且**直接共享绑定了 `RenderShulker.SHULKER_ENDERGOLEM_TEXTURE` 数组中的同一批贴图**：

```java
this.bindTexture(RenderShulker.SHULKER_ENDERGOLEM_TEXTURE[tileEntityShulkerBox.getColor().getMetadata()]);
```

这意味着只要潜影贝的 16 色贴图被定制，潜影箱方块实体的外观也会随之同步改变。

### 3. ViaResourcePack 对潜影贝贴图的迁移实现

在 `ViaResourcePack` 中，格式 2→3 的升级（`case 3`）通过 `copyTexture` 提供了针对旧潜影贝贴图的迁移支持：
```java
copyTexture(workspace, 3, VANILLA + "textures/entity/shulker/endergolem.png",
        VANILLA + "textures/entity/shulker/shulker_purple.png");
```
- 当旧资源包中存在 `textures/entity/shulker/endergolem.png` 且不存在 `shulker_purple.png` 时，模组会自动将其复制为 `textures/entity/shulker/shulker_purple.png`（同步复制可选的 `.mcmeta` 侧车文件）；
- 原本的 `endergolem.png` 物理文件保持保留，确保多版本共用包在 1.9/1.10 的向后兼容性；
- 若目标紫色贴图已由创作者提供，则安全保留现有贴图不作覆盖，并向诊断日志抛出安全提示。

---

## 四、 1.11 全新生物与红线 12 判定

1.11 正式版在客户端完整注册了以下全新的生物渲染器与图层：
1. **灾厄村民（Illager）**：
   - `RenderEvoker` → `textures/entity/illager/evoker.png`
   - `RenderVindicator` → `textures/entity/illager/vindicator.png`
   - `RenderVex` → `textures/entity/illager/vex.png` 与 `textures/entity/illager/vex_charging.png`
   - `RenderEvokerFangs` → `textures/entity/illager/fangs.png`
2. **羊驼（Llama）**：
   - `RenderLlama` → `textures/entity/llama/llama_creamy.png`、`llama_white.png`、`llama_brown.png`、`llama_gray.png`
   - `RenderLlamaSpit` → `textures/entity/llama/spit.png`
   - `LayerLlamaDecor` → 16 种不同颜色的地毯装饰层 `textures/entity/llama/decor/decor_<color>.png`

**AGENTS.md 红线 12 判定**：
> 「*只迁移旧包既有内容的定义变更，不管新版本新加内容：新版本新增的特性、方块、物品、实体贴图、GUI 槽位或分段效果一律不猜测、不补齐、不伪造，交由游戏原版默认资源兜底。*」
唤魔者、卫道士、恼鬼、羊驼与潜影箱属于 1.11 全新引入的游戏机制与实体。旧资源包自然不包含这些贴图，转换器**绝不伪造或合成这些资源**，游戏加载时自动回退并渲染原版默认资源。

---

## 五、 模型与渲染器架构微调

### 1. 废弃 `getModelVersion()` 机制

在 1.10.2 中，`ModelShulker` 与 `ModelGuardian` 维护了一个版本号方法（`getModelVersion()`，返回 28 或 1），渲染器在 `doRender` 时会检查该版本号是否改变以决定是否重建主模型。
在 1.11 中，Mojang 将这一陈旧机制从 `ModelShulker`（行 `6975–7009`）、`ModelGuardian`、`RenderShulker` 与 `RenderGuardian` 中**彻底删除**。

### 2. `ModelHorse` 解耦与通用抽象

在 1.10.2 中，`ModelHorse` 强绑定了 `EntityHorse` 与 `HorseType` 枚举；
在 1.11 补丁中（行 `6427–6740`）：
- 模型基类接收抽象类 `AbstractHorse`；
- 骡/驴的箱子渲染改为检查抽象接口 `AbstractChestHorse`；
- 尾巴与腿部关节旋转计算全面改用标准弧度与常量（如 `Math.PI`），消除了旧版中散落的浮点魔数。
