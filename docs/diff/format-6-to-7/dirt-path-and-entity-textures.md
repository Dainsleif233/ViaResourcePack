# 土径全链路重构与实体贴图路径规范化

> 依据源码补丁：[1.16.5@mojmap..1.17@mojmap.patch](../../../refer/diff/1.16.5@mojmap..1.17@mojmap.patch)（核心类：`SquidRenderer.java`、`GlowSquidRenderer.java`、`DrownedModel.java`、`ClientPackSource.java`）。

在 Minecraft 1.17 中，资源包格式升为 **`7`**。本版本对若干经典方块与生物的命名体系和贴图布局进行了规范化重构，涉及方块状态、模型、贴图与语言文件的全链路更名。

---

## 一、草径到土径（Dirt Path）全链路重命名

### 1. 变更背景与动因
在 1.17 以前，使用锹右键草方块形成的小径被称为“草径（Grass Path）”，其内部 ID 为 `grass_path`。
然而在游戏设计上，小径的本质是泥土受到踩踏压实后的产物；1.17 进一步允许玩家在灰化土（Podzol）、菌丝（Mycelium）、菌岩（Nylium）等多种非草方块表面使用锹创建小径。为了让名称与逻辑统一，Mojang 将其正式更名为**“土径（Dirt Path）”**。

### 2. 4 类关联资产的破坏性更名表

| 资产类型 | 1.16.5 旧路径 / 标识符 | 1.17+ 新路径 / 标识符 | 破坏性影响 |
| --- | --- | --- | --- |
| **方块状态（BlockState）** | `assets/minecraft/blockstates/grass_path.json` | `assets/minecraft/blockstates/dirt_path.json` | 若不改名，1.17 方块加载器找不到 `dirt_path.json`，方块直接丢失状态渲染 |
| **方块模型（Block Model）** | `assets/minecraft/models/block/grass_path.json` | `assets/minecraft/models/block/dirt_path.json` | 状态文件引用的模型路径变更，旧模型文件无法被索引 |
| **顶面贴图（Texture Top）** | `assets/minecraft/textures/block/grass_path_top.png` | `assets/minecraft/textures/block/dirt_path_top.png` | 模型内部引用的纹理键失效，呈现紫黑格 |
| **侧面贴图（Texture Side）**| `assets/minecraft/textures/block/grass_path_side.png` | `assets/minecraft/textures/block/dirt_path_side.png` | 同上 |
| **语言翻译键（Language Key）**| `block.minecraft.grass_path` | `block.minecraft.dirt_path` | 若不迁移，游戏内鼠标指向方块时显示未翻译的原始翻译键 |

### 3. ViaResourcePack 迁移实现
在 [ClassicPackUpgrades.java](file:///D:/Code/jsucraft/Mods/ViaResourcePack/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 中通过 `renameDirtPath` 执行完整迁移：
- 移动贴图并重命名（`PATH_TEXTURES` 映射表）；
- 移动模型 JSON 并递归替换其中的引用；
- 移动方块状态 JSON（`grass_path.json` $ightarrow$ `dirt_path.json`）；
- 解析并重写 `lang/*.json` 中的本地化字典键。

---

## 二、鱿鱼贴图路径规范化与发光鱿鱼

### 1. 鱿鱼贴图迁入二级子目录
在 1.17 之前，普通鱿鱼的贴图放置于实体纹理根目录下：
`assets/minecraft/textures/entity/squid.png`

1.17 伴随发光鱿鱼（Glow Squid）的加入，Mojang 将鱿鱼全系实体贴图规整至专属子目录 `textures/entity/squid/`：
- `SquidRenderer.java`（补丁行号 54606–54608）：
  ```java
  - private static final ResourceLocation SQUID_LOCATION = new ResourceLocation("textures/entity/squid.png");
  + private static final ResourceLocation SQUID_LOCATION = new ResourceLocation("textures/entity/squid/squid.png");
  ```
- 新增发光鱿鱼渲染器 `GlowSquidRenderer.java`（补丁行号 52766）：
  ```java
  + private static final ResourceLocation GLOW_SQUID_LOCATION = new ResourceLocation("textures/entity/squid/glow_squid.png");
  ```

### 2. 双向兼容拷贝策略
在 1.17 正式版中，原生客户端不再对旧的 `squid.png` 路径做回退兼容。
ViaResourcePack 通过 `copyTexture` 方法，将旧包中的 `textures/entity/squid.png` **拷贝**到 `textures/entity/squid/squid.png`：
- 保留旧文件：照顾针对较旧版本客户端运行时的读取；
- 生成新文件：满足 1.17+ 客户端的准确加载；
- 伴随拷贝关联的 `.mcmeta`（若存在）。

---

## 三、溺尸（Drowned）手臂镜像 UV 历史修复

### 1. 历史 Bug 与修复证据
在 1.16.5 及以前的 `DrownedModel.java` 中，官方在构造右手与右腿时错误地指定了纹理偏移：
```java
// 1.16.5 旧代码
this.rightArm = new ModelPart(this, 32, 48);
this.rightLeg = new ModelPart(this, 16, 48);
```
这导致溺尸的模型骨骼将原本属于左臂的 UV 映射到了右手上，造成溺尸手臂贴图左右颠倒反转（该缺陷在 Minecraft 社区追踪系统记录已久）。

而在 1.17 官方将实体几何重构为 `LayerDefinition`（补丁行号 22–32）时，该问题被正式纠正：
```java
// 1.17 新代码
partDefinition.addOrReplaceChild(
   "left_arm",
   CubeListBuilder.create().texOffs(32, 48).addBox(-1.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F, cubeDeformation),
   PartPose.offset(5.0F, 2.0F, 0.0F)
);
partDefinition.addOrReplaceChild(
   "left_leg",
   CubeListBuilder.create().texOffs(16, 48).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, cubeDeformation),
   PartPose.offset(1.9F, 12.0F, 0.0F)
);
```

### 2. 对旧资源包的影响与诊断告警
- 许多为 1.13 – 1.16 制作的高清非对称溺尸贴图，故意将发光青苔或海晶石纹理反向绘制以适应旧版的 Bug；
- 在 1.17 中加载此类贴图时，手臂将再次反向错位；
- ViaResourcePack 通过 `workspace.warnFormatFile(7, ...)` 明确输出诊断警告，提醒作者手动复核贴图朝向。
