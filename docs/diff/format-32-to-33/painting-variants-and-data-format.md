# 画变体数据驱动与 `pack_format.data` 41 → 42（Format 32 → 33）

本文档是 [README.md](README.md) 的子文档，固化 24w18a 把「画（painting）」从**内置常量表**改成**数据驱动注册表**的全部事实，并给出「为什么这条不迁移」的完整论证。证据来源：反混淆补丁 [refer/diff/32-33.patch](../../../refer/diff/32-33.patch) 的 `PaintingRenderer` / `PaintingTextureManager` 段、`1.20.6` 与 `24w18a` 两个客户端 JAR 的 `assets/minecraft/textures/painting/` 与 `data/minecraft/painting_variant/` 全量比对、本地 `26.4` 反编译源码（git `ad229544e`）。

---

## 1. 两个快照的 pack_format

| 项目 | 1.20.6（format 32） | 24w18a（format 33） |
| :--- | :--- | :--- |
| `pack_version.resource` | 32 | **33** |
| `pack_version.data` | 41 | **42** |
| `world_version` | 3839 | 3940 |
| `data/minecraft/painting_variant/*.json` | **0 个** | **50 个** |
| `data/minecraft/tags/painting_variant/placeable.json` | 26 个 values | **46** 个 values |

**`pack_format` 是双轨的**：资源包只看 `resource`，数据包看 `data`。本边界两个都变了，但**只有 data 侧发生了结构变化**——这正是要在文档里区分清楚的地方。

---

## 2. 画的变体定义：从常量到 JSON

### 2.1 1.20.6 的形态（内置常量）

1.20.6 的 `data/minecraft/` 下只有 `tags/painting_variant/placeable.json`（26 个名字，决定哪些画能通过生存获得），**没有任何逐个变体的定义文件**。每个变体的宽高、贴图名、作者/标题全部写死在 `PaintingVariant` 的静态注册里。

### 2.2 24w18a 的形态（50 个 JSON）

`data/minecraft/painting_variant/<id>.json` 共 50 个，单个内容形如：

```json
{
  "asset_id": "minecraft:backyard",
  "height": 4,
  "width": 3
}
```

| 项 | 数量 | 说明 |
| :--- | :--- | :--- |
| 变体定义文件 | 50 | 每个有自己的 `asset_id` / `width` / `height` |
| `asset_id` 与文件名一致 | **50 / 50** | 脚本逐文件校验，mismatch 为空 |
| 在 `placeable` tag 内 | 46 | 可通过生存获得 |
| **不在** tag 内 | 4 | `minecraft:earth` / `fire` / `water` / `wind`（创造/命令专属） |

`width` / `height` 的语义在 26.4 的 `PaintingVariant.DIRECT_CODEC` 里被钉死为 `ExtraCodecs.intRange(1, 16)`——单位是「**16 像素的方块数**」，不是原始像素。`backyard` 的 `height 4 / width 3` 对应 48×64 的 PNG，与资产侧实测尺寸一致（`backyard.png` 48×64、`bouquet.png` 48×48、`pond.png` 48×64）。

---

## 3. 资产侧：旧画贴图零变化

| 项目 | 1.20.6 | 24w18a |
| :--- | :--- | :--- |
| `textures/painting/` 文件数 | 31 | **51** |
| 新增 | — | **20**：`backyard`、`baroque`、`bouquet`、`cavebird`、`changing`、`cotan`、`endboss`、`fern`、`finding`、`humble`、`lowmist`、`meditative`、`orb`、`owlemons`、`passage`、`pond`、`prairie_ride`、`sunflowers`、`tides`、`unpacked` |
| 删除 | — | **0** |
| 内容变更 | — | **0**（旧 31 张逐条 CRC 相同） |
| `atlases/paintings.json` | `{"sources":[{"type":"directory","source":"painting","prefix":""}]}` | **逐字节相同** |

这一组数据是「不迁移」的第一个支点：**旧包覆写的任何一张画贴图，在新版继续被同一个路径、同一个图集规则消费**。旧 31 张（`alban`、`aztec`、`kebab`、`wasteland` 16×16；`stage`、`skull_and_roses` 32×32；`wanderer`、`graham` 16×32；`pointer` 64×64；`sunset`、`creebet` 32×16 等）一个都没动。

---

## 4. `PaintingRenderer`：像素单位重写是等价变换

[补丁 :4584-4760](../../../refer/diff/32-33.patch#L4584-L4760) 是本次唯一涉及绘制数学的文件，三个 hunk。表面上改动量很大（+47/−51），实质是**把 16 倍缩放从 `PoseStack` 吸收进坐标**。

### 4.1 逐项对照

| 项 | 1.20.6 | 24w18a | 等价关系 |
| :--- | :--- | :--- | :--- |
| 全局缩放 | `float h = 0.0625F; poseStack.scale(0.0625F, 0.0625F, 0.0625F)` | **整段删除** | 缩放改为在坐标里直接以方块为单位表达 |
| 宽高取值 | `paintingVariant.getWidth()/getHeight()` | `paintingVariant.width()/height()` | record 访问器，值相同 |
| 边缘半宽 | `float h = 0.5F` | `float h = 0.03125F` | `0.5 × 0.0625 = 0.03125` |
| UV 步长 | `int w = i/16; double d = 1.0/w` | `double d = 1.0/i` | `i` 从「像素数」改成「方块数」，除 16 被吸收 |
| 循环 | `for (y=0; y<w; y++)` | `for (w=0; w<i; w++)` | `w = i/16` 代入，同一次数 |
| 顶点坐标 | `f + (y+1)*16` | `f + (w+1)` | 乘 16 被 `scale` 的删除抵消 |
| 光照采样 | `Mth.floor(y + (ac+ad)/2.0F/16.0F)` | `Mth.floor(y + (aa+ab)/2.0F)` | 同上，除 16 被吸收 |
| 顶点 Z | `±0.5F` | `±0.03125F` | 同上，乘 0.0625 |

### 4.2 26.4 仍是这套写法

`src/net/minecraft/client/renderer/entity/PaintingRenderer.java:103-139`（26.4）：

| 行 | 内容 |
| :--- | :--- |
| `:120` | `float edgeHalfWidth = 0.03125f;` |
| `:127-128` | `double deltaU = 1.0 / (double)width; double deltaV = 1.0 / (double)height;` |
| `:131-134` | `float x0 = offsetX + (float)(segmentX + 1); float x1 = offsetX + (float)segmentX;` |
| `:136-139` | `front.getU((float)(deltaU * (double)(width - segmentX)))` |
| `:146-154` | 顶点 Z 常量 `±0.03125f` |

说明这套单位约定在 24w18a 之后**没有回退**，是稳态设计。既然渲染语义与旧版等价，旧包贴图就无需任何 UV 重排。

---

## 5. 为什么不迁移（三条独立理由）

### 5.1 资产零变化 ⇒ 没有「旧内容定义方式变了」

红线 12 的判定基准是「旧资源包中已存在的内容，在新版本中的定义方式是否变化」。这里：

- 旧包里的画贴图 → 路径不变（`textures/painting/<name>.png`）、图集规则不变、`.mcmeta` 规则不变、渲染数学等价 ⇒ **定义方式没变**。
- 新增的 20 张画 → 属新内容，红线 12 明令不补齐。

### 5.2 `data/` 侧不在本模组职责范围

`ViaResourcePack` 只处理 **资源包**（`assets/`），探的是 `pack_version.resource`：

| 检查 | 结果 |
| :--- | :--- |
| `grep -rn '"data/' src/main/java` | **0 命中** |
| `pack/GameVersion.java:24` 注释 | 只描述 `pack_version` 的 `resource` 字段 |
| 全部迁移节点 | 操作的路径前缀一律是 `assets/` |

`data/minecraft/painting_variant/*.json` 是**数据包**内容。要让旧数据包里的 50 个变体定义继续生效，需要另立一条 data pack 迁移线（含 `pack_version.data` 探测），不属于当前工程边界。

### 5.3 即使要处理 data 侧，也没有旧内容需要搬

1.20.6 的 `data/` 里**根本没有** `painting_variant/*.json`（只有 tag）。也就是说「旧的变体定义文件」这个对象不存在——它是纯新增格式，不是改名或改结构。红线 12 的「新增不补齐」直接适用。

---

## 6. 迁移实现对比

| 项 | 是否需要动作 | 项目现状 | 结论 |
| :--- | :--- | :--- | :--- |
| `textures/painting/` 旧 31 张 | 否（路径/图集/渲染都不变） | 无 33 节点处理 | 正确（pass-through） |
| 新增 20 张画贴图 | 否（红线 12 新增不补齐） | 无 | 正确 |
| `atlases/paintings.json` | 否（逐字节相同） | 无 | 正确 |
| `data/minecraft/painting_variant/*.json` | 否（`data` 侧，且无旧文件可迁） | 不处理 `data/` | 正确（职责边界） |
| `PaintingRenderer` 单位重写 | 否（等价变换，不涉及文件） | — | 正确 |

**唯一需要留意的是 `PaintingTextureManager` 的取精灵方式**（[补丁 :4815-4833](../../../refer/diff/32-33.patch#L4815-L4833)）：

```java
// 1.20.6：用注册表 key 当精灵名
return this.getSprite(BuiltInRegistries.PAINTING_VARIANT.getKey(paintingVariant));

// 24w18a：用变体自带的 asset_id
return this.getSprite(paintingVariant.assetId());
```

对原版 50 个变体，两者结果相同（`asset_id` 与注册名一一对应，已逐文件验证 50/50）。但对**数据包自定义变体**，作者可以让 `asset_id` 指向任意精灵名（如 `"asset_id": "mypack:my_painting"`）。这不是资源包侧能改写的东西，也不影响旧资源包——旧包里没有变体定义文件，无从产生这种分叉。记录在案即可。

---

## 7. 复查要点

1. 若将来要支持 data pack，`painting_variant` 是第一个必须处理的格式：它既有 `pack_format.data` 的门槛，又有 `asset_id` 可指向任意命名空间精灵。
2. `placeable` tag 从 26 → 46 values（新增 20、删除 0），旧数据包若覆写该 tag 仍能正常加载（tag 是并集语义），不会因为少了新画的条目而出错。
3. `lang/en_us.json` 里 40 条 `painting.minecraft.<id>.{author,title}` 是配套新增，旧包覆写的语言文件不受影响（新增键本就由原版兜底）。
