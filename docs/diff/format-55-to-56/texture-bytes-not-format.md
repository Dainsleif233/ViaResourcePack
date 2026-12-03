# 2608 张「变更」贴图：为什么不是格式迁移

本文是 [format-55-to-56/README.md](README.md) 的子文档，专门论证本边界最具误导性的一项：`assets/minecraft/textures/` 下 **2608 张 PNG 的文件 sha1 发生变化**，是否构成资源包格式迁移。

结论先行：**不构成。** 其中 2057 张（78.9%）解码后与旧图逐字节相同，549 张是原版美术微调，仅 2 张尺寸变化且属新增内容的配套升级。

---

## 1. 方法学

```text
输入：c_1.21.5.jar（format 55）与 c_25w15a.jar（format 56）
范围：两个 JAR 中 assets/minecraft/textures/ 前缀下的全部 .png，取同名交集

对每个同名文件：
  1) 取两个原始 bytes，相等则跳过（未变更）
  2) 不相等 → 用 PIL.Image.open(BytesIO(bytes)) 解码
  3) 比较解码后的 size（宽, 高）
  4) 尺寸相同 → 转 RGBA 后比较 tobytes()（逐像素逐通道）
```

为什么必须解码：PNG 是压缩格式，压缩级别、滤镜策略、块大小、是否写 `tEXt`/`iCCP` 等元数据都会改变字节串而不改变像素。**资源包契约是像素与尺寸，不是 PNG 字节。**

---

## 2. 全量结果

| 分类 | 数量 | 占「变更」比 | 判据 |
| :--- | :--- | :--- | :--- |
| **纯 PNG 编码重写** | **2057** | 78.9% | 字节不同，解码后 `size` 相同且 `RGBA.tobytes()` 完全相等 |
| 像素内容不同（尺寸相同） | 549 | 21.0% | `size` 相同，`RGBA.tobytes()` 不等 |
| 尺寸不同 | 2 | 0.1% | `size` 不等 |
| 合计 | **2608** | 100% | |

用代码复现的核心输出：

```text
total changed 2608 pixel-identical 2057 pixel-diff 549 dim-diff 2
dimdiff: [('assets/minecraft/textures/entity/ghast/ghast.png', (64, 32), (128, 64)),
          ('assets/minecraft/textures/entity/ghast/ghast_shooting.png', (64, 32), (128, 64))]
```

---

## 3. 第一类：2057 张纯编码重写

这三例是「字节变了、像素一模一样」的典型，用来直观感受误差来源：

| 文件 | 尺寸 | 总像素 | 差异像素 | maxdelta | 结论 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `textures/item/apple.png` | 16×16 | 256 | **0** | 0 | 纯编码重写 |
| `textures/entity/banner/base.png` | 64×64 | 4096 | **0** | 0 | 纯编码重写 |
| `textures/particle/glitter_0.png` | 8×8 | 64 | **0** | 0 | 纯编码重写 |

> `entity/banner/base.png` 有 4096 个像素且全部相同，说明这不是「小图碰巧一致」——原版对这批贴图重跑了一次导出流程（很可能换了 PNG 编码库或压缩参数），像素数据原样保留。

**为什么这足以排除「格式迁移」**：如果 56 引入了某种贴图组织的定义变更（比如强制更高分辨率、强制 RGBA 不透明、强制灰度化），那么这 2057 张不可能在变更后仍与旧图逐像素相同。近八成的「变更」内容零变化，只能是编码层面的重写。

---

## 4. 第二类：549 张像素微调

### 4.1 抽样量化

| 文件 | 尺寸 | 总像素 | 差异像素 | 比例 | maxdelta |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `textures/block/allium.png` | 16×16 | 256 | 24 | 9.4% | 253 |
| `textures/block/candle.png` | 16×16 | 256 | 234 | 91.4% | 255 |
| `textures/gui/sprites/advancements/box_obtained.png` | 200×26 | 5200 | 1210 | 23.3% | 255 |

`maxdelta` 是四通道中的最大绝对差（0–255）。253/255 说明是**明确的颜色改写**（不是量化误差）；但**差异像素的局部性**（`allium` 只动 24/256）说明是局部笔画调整，而不是整体重排或调色板替换。

### 4.2 目录分布（前 20）

| 目录 | 张数 | | 目录 | 张数 |
| :--- | :--- | :--- | :--- | :--- |
| `item` | 77 | | `gui/sprites/hud/heart` | 10 |
| `block` | 52 | | `entity/villager/profession` | 9 |
| `entity/banner` | 39 | | `gui/sprites/icon` | 9 |
| `entity/shield` | 39 | | `entity/boat` | 8 |
| `particle` | 31 | | `entity/zombie_villager/profession` | 8 |
| `gui/sprites/advancements` | 28 | | `gui/sprites/boss_bar` | 8 |
| `entity/wolf` | 25 | | | |
| `entity/shulker` | 18 | | | |
| `mob_effect` | 18 | | | |
| `entity/bed` | 16 | | | |
| `entity` | 14 | | | |
| `entity/equipment/llama_body` | 14 | | | |
| `entity/cat` | 12 | | | |
| `gui/sprites/server_list` | 11 | | | |

**关键观察：分布跨 20+ 个互不相关的子系统**（物品、方块、旗帜、盾牌、粒子、成就界面、狼、潜影箱、状态效果、床、羊驼装备、猫、服务器列表、血量心形、村民职业、图标、船、boss 血条）。

如果是格式迁移，受影响的应该是**某一类**（例如所有 `entity/**`，或所有 `gui/sprites/**`，或所有 `item/**`）。实际是「每类都有一些、每类都不是全部」，符合「美术逐个过稿」的模式，不符合「某条 schema 变了」。

作为对照，本边界真正的**新增**资产（127 条）分布极其集中：`textures/block` 28（全在 `dried_ghast_hydration_*`）、`textures/entity` 18（全在 `happy_ghast_body/` 与 `ghast/happy_ghast*`）、`textures/gui` 7（全在 `sprites/hud/locator_bar_*`）——**新增内容有明确的功能归属，变更内容没有**，这本身就是「变更 = 重绘」而非「变更 = 迁移」的旁证。

---

## 5. 第三类：2 张尺寸变化

| 文件 | 1.21.5 | 25w15a |
| :--- | :--- | :--- |
| `textures/entity/ghast/ghast.png` | 64×32 | 128×64 |
| `textures/entity/ghast/ghast_shooting.png` | 64×32 | 128×64 |

### 5.1 不是机械放大

假设「新图 = 旧图 2× 最近邻放大」，用 `PIL.Image.resize((w*2, h*2), Image.NEAREST)` 生成再比对新图：

```text
ghast.png         (64,32) -> (128,64)  2x-nearest==new: False  diffpx 3232 / 8192
ghast_shooting.png (64,32) -> (128,64)  2x-nearest==new: False  diffpx 3291 / 8192
```

**3232/8192 ≈ 39% 的像素不同**，说明新图是**重新绘制的高分辨率稿**，不是把旧图机械放大。

### 5.2 属新增内容的配套升级

同目录新增了 `happy_ghast.png`（128×128）与 `happy_ghast_baby.png`（64×64），配合新增的 `HappyGhastModel` / `HappyGhastHarnessModel`（[补丁 :9392](../../../refer/diff/55-56.patch#L9392)、[:9445](../../../refer/diff/55-56.patch#L9445)）。`GhastModel` 本身只做了两件事（[补丁 :9334-9390](../../../refer/diff/55-56.patch#L9334-L9390)）：把 `createTentacleName(i)` 换成 `PartNames.tentacle(i)`，把触手动画抽成静态 `animateTentacles(EntityRenderState, ModelPart[])` 以便 happy ghast 复用。**补丁文本里没有出现 `LayerDefinition.create(...)` 的尺寸参数改动**——该常量在 `GhastModel.createBodyLayer()` 内，属补丁未展示的上下文，已用字节码补齐（见 §5.3）。

### 5.3 模型 UV 空间未变（字节码实证）

把两版的 `GhastModel` 类（1.21.5 `gjr.class`、25w15a `glq.class`，均由「含 `tentacle` 字符串 + `createBodyLayer` 静态方法 + `ModelPart[]` 字段」三点确认）抽出后用 `javap -p -c` 反编译 `createBodyLayer()` 的末尾：

```text
201: aload_0
202: bipush        64
204: bipush        32
206: invokestatic  #145   // Method <LayerDefinition>.a:(<MeshDefinition>;II)
209: areturn
```

**1.21.5 与 25w15a 完全相同，都是 `LayerDefinition.create(mesh, 64, 32)`。**

⇒ 恶魂贴图从 64×32 翻倍到 128×64，**但模型 UV 空间（`LayerDefinition` 的 64×32）完全没变**。这不是「模型 UV 改了、旧图要重采样」，而是「原版把美术稿提到 2× 分辨率、UV 空间保持不变」。

模型面的 UV 是**按 `LayerDefinition` 声明的纹理尺寸归一化**的（`texOffs / 64`、`texOffs / 32`），采样时用的是 `[0,1]` 归一化坐标。因此实际 PNG 是 64×32 还是 128×64，映射到的相对位置完全相同——这正是高清资源包能直接替换低清贴图的原理。

| 项 | 结论 |
| :--- | :--- |
| 是否属于「旧包定义方式变更」 | **否**（路径、模型 UV 空间、渲染器注册、贴图引用方式都没变） |
| 旧包覆写 64×32 `ghast.png` 会怎样 | **正常渲染，布局与观感一致，只是分辨率低于原版新稿** |
| 能否 / 需要自动迁移 | 不需要（不存在错位问题；升分辨率属美术增强，不是格式适配） |
| 项目处置 | 不处理（pass-through 正确） |

---

## 6. 反证：如果按 sha1 变动就迁移，会发生什么

| 假想规则 | 后果 |
| :--- | :--- |
| 「所有 sha1 变化的贴图都重新编码/重采样」 | 对 2057 张像素完全相同的图做无意义的重写，改变作者原始 PNG 的压缩参数（可能增大体积），**零收益** |
| 「所有 sha1 变化的贴图都判定为需要人工审核」 | 2608 条警告，其中 2057 条是噪音（78.9%），用户无法从中找出真正需要处理的项 |
| 「按目录批量判定（如所有 `textures/block` 变更视为同一次迁移）」 | `textures/block` 的 847 条里只有 52 条是像素变化，且这 52 条与 `textures/item` 的 77 条性质相同，按目录归类是伪相关 |

**正确的探针只有一条**：「这个路径是否还在被目标版本的代码以同样的方式读取？」——对本边界而言，2608 张图的路径全部未变、读取方式全部未变，所以全部 pass-through。

---

## 7. 结论速查

| 项 | 数值 | 处置 |
| :--- | :--- | :--- |
| `assets/minecraft/textures/` sha1 变更 | 2608 | —— |
| 其中内容零变化（纯编码） | 2057（78.9%） | 不处理 |
| 其中像素微调（尺寸同） | 549（21.0%） | 不处理（原版美术） |
| 其中尺寸变化 | 2（0.1%） | 不处理（新增内容配套，需重绘而非迁移） |
| 需要迁移的贴图定义变更 | **0** | —— |
