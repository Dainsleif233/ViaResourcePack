# 实体渲染器架构拆分与实体解耦

> 依据源码补丁：[1.10.2@feather..16w32a@feather.patch](../../../refer/diff/1.10.2@feather..16w32a@feather.patch)
> 核心涉及文件：
> - `net/minecraft/client/render/entity/ZombieRenderer.java`（补丁行号 `3225–3315`）
> - `net/minecraft/client/render/entity/HuskRenderer.java`（新增类，补丁行号 `2782–2808`）
> - `net/minecraft/client/render/entity/ZombieVillagerRenderer.java`（新增类，补丁行号 `3334–3385`）
> - `net/minecraft/client/render/entity/SkeletonRenderer.java`（补丁行号 `3042–3090`）
> - `net/minecraft/client/render/entity/WitherSkeletonRenderer.java`（新增类，补丁行号 `3177–3200`）
> - `net/minecraft/client/render/entity/StrayRenderer.java`（新增类，补丁行号 `3145–3165`）
> - `net/minecraft/client/render/entity/GuardianRenderer.java`（补丁行号 `2705–2720`）
> - `net/minecraft/client/render/entity/ElderGuardianRenderer.java`（新增类，补丁行号 `2534–2558`）
> - `net/minecraft/client/render/entity/HorseRenderer.java`（补丁行号 `2727–2775`）
> - `net/minecraft/client/render/entity/SpecialHorseRenderer.java`（新增类，补丁行号 `3102–3145`）
> - `net/minecraft/client/render/model/entity/HorseModel.java`（补丁行号 `3560–3685`）

---

## 一、 实体系统的架构性革命：从“单一类多枚举”到“独立类多态”

在 1.10.2 及更早版本中，Minecraft 的变种生物大多被硬塞在同一个基类中，依赖内部枚举、NBT 标签或整型 ID 区分：
- **僵尸**：`ZombieEntity` 内部包含普通僵尸、尸壳（Husk）、以及带有 6 种村民职业的僵尸村民；
- **骷髅**：`SkeletonEntity` 内部包含普通骷髅、凋灵骷髅、流浪者（Stray）；
- **马匹**：`HorseBaseEntity` 内部包含普通的马、驴、骡、僵尸马、骷髅马，通过 `HorseType` 枚举区分；
- **守卫者**：`GuardianEntity` 内部通过 `isElder()` 布尔方法区分普通与远古守卫者。

这种设计使得客户端渲染器极其臃肿：一个 `ZombieRenderer` 内部既要加载僵尸贴图，又要加载尸壳贴图，还要维护 6 张僵尸村民贴图与村民特有的多层盔甲渲染；`HorseRenderer` 内部更是混杂了 5 种马类的尺寸变换与贴图调度。

在 `16w32a`（1.11 首次快照）中，Mojang 对整个实体系统实施了彻底的**面向对象解耦**：
1. **实体类独立**：为每个生物变种建立独立的 Java 类（如 `HuskEntity`、`StrayEntity`、`DonkeyEntity` 等）；
2. **渲染器专职化**：每个实体类注册专属的 `EntityRenderer`，贴图路径常量由各专职渲染器独立持有；
3. **模型解耦**：移除模型对内部类型枚举（如 `HorseType`）的耦合。

---

## 二、 四大族群渲染器拆分源码实证

### 1. 僵尸族（Zombie / Husk / Zombie Villager）

#### (1) `ZombieRenderer.java` 瘦身（补丁行号 `3225–3315`）
删除了 87 行代码，原先绑定的变种贴图常量全部剥离：
```java
- private static final Identifier ZOMBIE_VILLAGER_LOCATION = new Identifier("textures/entity/zombie_villager/zombie_villager.png");
- private static final Identifier ZOMBIE_FARMER_LOCATION = new Identifier("textures/entity/zombie_villager/zombie_farmer.png");
// ... 移除全部职业僵尸村民贴图与 HUSK_LOCATION
```
同时移除了原本挂载在僵尸渲染器上的 `ZombieVillagerArmorLayer` 和对变种模型的动态切换。

#### (2) 新增 `HuskRenderer.java`（补丁行号 `2782–2808`）
独立处理尸壳渲染：
- 贴图路径：`textures/entity/zombie/husk.png`
- 特有形变：在 `applyScale` 中增加体型缩放（`1.0625F`），使得尸壳比普通僵尸稍高大。

#### (3) 新增 `ZombieVillagerRenderer.java`（补丁行号 `3334–3385`）
专职处理僵尸村民：
- 独立持有 6 张职业贴图：
  - `textures/entity/zombie_villager/zombie_villager.png`（默认）
  - `textures/entity/zombie_villager/zombie_farmer.png`（农夫）
  - `textures/entity/zombie_villager/zombie_librarian.png`（图书管理员）
  - `textures/entity/zombie_villager/zombie_priest.png`（牧师）
  - `textures/entity/zombie_villager/zombie_smith.png`（铁匠）
  - `textures/entity/zombie_villager/zombie_butcher.png`（屠夫）
- 专职挂载专用的 `ZombieVillagerArmorLayer` 盔甲层。

---

### 2. 骷髅族（Skeleton / Wither Skeleton / Stray）

#### (1) `SkeletonRenderer.java` 泛型泛化（补丁行号 `3042–3090`）
泛型由 `<SkeletonEntity>` 改为 `<AbstractSkeletonEntity>`，移除了凋灵骷髅与流浪者贴图常量：
```java
- private static final Identifier WITHER_SKELETON_LOCATION = new Identifier("textures/entity/skeleton/wither_skeleton.png");
- private static final Identifier STRAY_LOCATION = new Identifier("textures/entity/skeleton/stray.png");
```

#### (2) 新增 `WitherSkeletonRenderer.java`（补丁行号 `3177–3200`）
- 贴图路径：`textures/entity/skeleton/wither_skeleton.png`
- 特有形变：在 `applyScale` 中调用 `GlStateManager.scalef(1.2F, 1.2F, 1.2F)` 放大骨骼。

#### (3) 新增 `StrayRenderer.java`（补丁行号 `3145–3165`）
- 基础贴图：`textures/entity/skeleton/stray.png`
- 专属外层渲染：通过 `StrayOverlayLayer` 独立加载并渲染冰霜外衣层 `textures/entity/skeleton/stray_overlay.png`。

---

### 3. 马族（Horse / Donkey / Mule / Zombie Horse / Skeleton Horse）

#### (1) `HorseRenderer.java` 收窄（补丁行号 `2727–2775`）
泛型从 `HorseBaseEntity` 收窄为 `HorseEntity`，移除原本针对驴和骡的缩放：
```java
- if (horseType == HorseType.DONKEY) { g *= 0.87F; }
- else if (horseType == HorseType.MULE) { g *= 0.92F; }
```

#### (2) 新增 `SpecialHorseRenderer.java`（补丁行号 `3102–3145`）
作为基类处理所有非普通马，通过类类型映射表分发贴图：
```java
private static final Map<Class<?>, Identifier> TEXTURE_LOCATIONS = Maps.newHashMap();
static {
    TEXTURE_LOCATIONS.put(DonkeyEntity.class, new Identifier("textures/entity/horse/donkey.png"));
    TEXTURE_LOCATIONS.put(MuleEntity.class, new Identifier("textures/entity/horse/mule.png"));
    TEXTURE_LOCATIONS.put(ZombieHorseEntity.class, new Identifier("textures/entity/horse/horse_zombie.png"));
    TEXTURE_LOCATIONS.put(SkeletonHorseEntity.class, new Identifier("textures/entity/horse/horse_skeleton.png"));
}
```

#### (3) `HorseModel.java` 重构（补丁行号 `3560–3685`）
- 彻底剔除了 `net.minecraft.entity.living.mob.passive.animal.HorseType` 枚举；
- 箱子渲染条件由类型判断重构为接口状态：`horseBaseEntity instanceof ChestedHorseEntity && ((ChestedHorseEntity)horseBaseEntity).hasChest()`；
- 重构幼驹矩阵：分段将颈部、鬃毛、头部骨骼的推栈（`pushMatrix`）与尺寸缩放矩阵重置，修复了不同马匹幼驹头部与身体比例失调的渲染历史遗留缺陷。

---

### 4. 守卫者族（Guardian / Elder Guardian）

- **`GuardianRenderer.java`**（补丁行号 `2705–2720`）：删除内部的 `isElder()` 分支与远古守卫者贴图；
- **新增 `ElderGuardianRenderer.java`**（补丁行号 `2534–2558`）：
  - 贴图路径：`textures/entity/guardian_elder.png`；
  - 缩放处理：在 `applyScale` 中显式指定 `GlStateManager.scalef(2.35F, 2.35F, 2.35F)`。

---

## 三、 对资源包制作与版本迁移的启示

1. **贴图物理路径未发生迁移**：
   - 值得注意的是，上述贴图路径（例如 `textures/entity/zombie/husk.png`、`textures/entity/skeleton/stray.png`）在 1.10 就已经确定；
   - `16w32a` 的改动是**代码调用链与渲染器架构层面的解耦**，物理贴图路径未改名。
2. **为后续 1.11 实体 ID 小写化与注册表统一铺路**：
   - 此次渲染器拆分直接对应了 1.11 实体注册表中实体 ID 的独立化（如 `minecraft:husk`、`minecraft:stray`、`minecraft:elder_guardian` 从原本的父类附加 NBT 变成了独立的注册项）；
   - 这也是为什么在格式 3 推进全小写的同时，实体模型与贴图的调用链被全面规范化。
