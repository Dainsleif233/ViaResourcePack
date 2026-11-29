# 关键帧骨骼动画体系与生物模型演进

> 依据源码补丁：[1.18.2@mojmap..1.19@mojmap.patch](../../../refer/diff/1.18.2@mojmap..1.19@mojmap.patch)（核心类：`KeyframeAnimations.java`、`WardenAnimation.java`、`WardenModel.java`、`FrogAnimation.java`、`FrogModel.java`、`CompassItemPropertyFunction.java`）。

Minecraft 1.19「荒野更新」在生物实体表现力上取得了质的飞跃。Mojang 彻底打破了以往仅靠在代码中通过三角函数（`sin/cos`）计算肢体摆动的原始动画模式，正式确立了专业的 **关键帧骨骼动画引擎（Keyframe Animation Framework）**。

---

## 一、全新关键帧骨骼动画框架

在 1.18.2 及以前，任何生物的肢体运动（如僵尸挥臂、马匹奔跑、铁傀儡送花）全部手工在模型的 `setupAnim` 方法中利用 `Mth.cos(limbSwing * 0.6662F) * limbSwingAmount` 进行硬编码计算。这种方式无法实现复杂的有机动作（如呼吸、咆哮、扑击）。

### 1. 动画框架架构（`net.minecraft.client.animation`）
1.19 新增了整套关键帧动画架构：
- **`AnimationDefinition`**：定义一个完整的动作序列（包含总持续时长与是否循环）；
- **`AnimationChannel`**：对应具体的变换维度（位置 `position`、旋转 `rotation`、缩放 `scale`）；
- **`Keyframe`**：记录具体时间点（秒）的目标三维向量与插值曲线（线性插值 `catmullrom` / `linear`）；
- **`KeyframeAnimations.java`**：动画运行时控制器，在每帧渲染时接收模型骨骼部件与当前时间，自动计算矩阵插值。

### 2. 监守者庞大动作集（`WardenAnimation.java`）
官方新增 `WardenAnimation.java`（+918 行代码），包含监守者所有标志性复杂动作定义：
- 破土钻出（`EMERGE`）
- 钻入地下潜藏（`DIG`）
- 嗅探（`SNIFF`）
- 咆哮（`ROAR`）
- 近战重击（`ATTACK`）与声波尖啸（`SONIC_BOOM`）

---

## 二、监守者（Warden）多层脉动与生物发光贴图

为了在完全无光的深暗之域营造出惊悚的压迫感，监守者拥有全游戏最复杂的实体贴图层级：

| 贴图路径 | 渲染层（RenderLayer） | 视觉效果 |
| --- | --- | --- |
| `textures/entity/warden/warden.png` | 实体常规基础层 | 监守者主体皮肤（角质层与骨骼） |
| `textures/entity/warden/warden_bioluminescent_layer.png` | `RenderType.entityTranslucentEmissive` | 生物发光层，不受周围环境低光照影响，常亮泛蓝光 |
| `textures/entity/warden/warden_heart.png` | 心脏专属层 | 伴随心跳音效与怒气值进行明暗缩放脉动 |
| `textures/entity/warden/warden_pulsating_spots_1.png` | 脉动触角光斑 1 | 头部触角感应振动时的发光闪烁 |
| `textures/entity/warden/warden_pulsating_spots_2.png` | 脉动触角光斑 2 | 触角光斑交替闪烁动画 |

---

## 三、运输船（Chest Boat）专属纹理路径

在 1.19 之前，船的贴图统一存放在 `textures/entity/boat/`。
1.19 引入了运输船（可以在船上放置箱子），其并不是在原船模上临时贴图拼合，而是拥有独立的命名空间和文件结构：

```
textures/entity/chest_boat/
  ├── oak.png
  ├── spruce.png
  ├── birch.png
  ├── jungle.png
  ├── acacia.png
  ├── dark_oak.png
  └── mangrove.png （红树木）
```

> **注意**：旧资源包如果不提供 `chest_boat/` 下的贴图，在合成运输船时游戏自动回退到核心 jar 内置贴图，普通船贴图不受任何影响。

---

## 四、恢复指南针（Recovery Compass）模型谓词

在 1.19 中，新增了指向玩家上次死亡地点的“恢复指南针”：
- 补丁新增 `net/minecraft/client/renderer/item/CompassItemPropertyFunction.java`（+114 行代码），将指南针算法完全面向对象化；
- 恢复指南针注册了全新的模型重载谓词（Override Predicate）：
  ```java
  ItemProperties.register(
     Items.RECOVERY_COMPASS,
     new ResourceLocation("angle"),
     new CompassItemPropertyFunction((clientLevel, itemStack, entity) -> {
        return clientLevel.dimensionType().hasCeiling() ? null : getRecoveryPosition(entity);
     })
  );
  ```
- 恢复指南针同样包含 32 帧动态旋转贴图（`item/recovery_compass_*.png`）。

---

## 五、红线 12 遵循与实现完整性

> **定义变更准则**：
> 迁移的职责严格限定为「旧资源包中已存在的内容，在新版本中的定义方式发生变化时的等价适配」；新版本新增的特性、方块、物品、实体贴图一律不猜测、不补齐、不伪造，交由游戏原版默认资源兜底。

- 监守者、悦灵、青蛙、红树木方块、运输船、恢复指南针等，全部属于 1.19 荒野更新的新增特性；
- 旧格式（格式 1 – 8）资源包在未包含此类资产时，完全由游戏引擎核心 jar 资产兜底保障；
- ViaResourcePack 恪守红线 12，在 `case 9` 升级管线中保持原样直通，绝不为旧包凭空合成虚假的现代素材。
