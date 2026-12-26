# 墙方块状态重构与多部分并集语法

> 依据源码补丁：[1.15.2@mojmap..1.16.2@mojmap.patch](../../../refer/diff/1.15.2@mojmap..1.16.2@mojmap.patch)（核心改动：MC-197275、`WallBlock.java` 属性变更、`blockstates/*_wall.json` 语法重构）。

在 Minecraft 1.16.2 中，为了解决长期存在的墙体连接视觉瑕疵，Mojang 对全游戏所有墙类方块（圆石墙、苔石墙、砖墙、黑石墙等）的状态机进行了破坏性重构。这是导致资源包格式由 **5 跃升为 6** 最核心的资源文件语法变更。

---

## 一、墙体视觉问题与重构背景（MC-197275）

### 1. 1.15.2 及以前的旧墙体机制
在 1.16.2 以前，所有墙体方块（`WallBlock`）只包含 6 个简单的布尔属性（`BooleanProperty`）：
- `up`: `true` / `false`（中心立柱是否存在）
- `north`: `true` / `false`（北向是否有连接）
- `east`: `true` / `false`（东向是否有连接）
- `south`: `true` / `false`（南向是否有连接）
- `west`: `true` / `false`（西向是否有连接）
- `waterlogged`: `true` / `false`（含水状态）

### 2. 旧机制的技术缺陷
- **立柱强制凸起**：当多层墙体垂直堆叠成整面高墙时，中心立柱（post）会不断重复凸出（`up=true`），侧面连接板高度只有 14 像素，导致垂直拼合的高墙之间出现空隙和凹凸不平的破绽；
- **无法与实体方块齐平**：墙体与上方完整固体方块连接时，无法向上封顶延展为光滑表面。

### 3. 1.16.2 的三态高度枚举
1.16.2 引入了 `WallSide` 枚举属性（`EnumProperty<WallSide>`），将四个方向由布尔替换为高度三态：
- `none`：无连接；
- `low`：低墙连接（高度为 14 像素，顶面有凹面，等价于旧版的 `true` 连接）；
- `tall`：高墙连接（高度为 16 像素，向上延伸至方块顶端封闭，实现无缝高墙与齐平接缝）。

特别注意：**`up`（中心立柱）依然保持为布尔值属性**，仅有四个方向属性升级为枚举。

---

## 二、方块状态 JSON 语法的破坏性冲击

旧资源包中如果自定义了任何墙体方块状态文件（`assets/minecraft/blockstates/*_wall.json`），其内部均使用旧布尔键声明。

### 1. 旧版 `multipart` 写法（1.15.2 及以前）
```json
{
  "multipart": [
    {
      "when": { "up": "true" },
      "apply": { "model": "minecraft:block/cobblestone_wall_post" }
    },
    {
      "when": { "north": "true" },
      "apply": { "model": "minecraft:block/cobblestone_wall_side", "uvlock": true }
    },
    {
      "when": { "east": "true" },
      "apply": { "model": "minecraft:block/cobblestone_wall_side", "y": 90, "uvlock": true }
    }
  ]
}
```

### 2. 1.16.2+ 原版新写法
```json
{
  "multipart": [
    {
      "when": { "up": "true" },
      "apply": { "model": "minecraft:block/cobblestone_wall_post" }
    },
    {
      "when": { "north": "low" },
      "apply": { "model": "minecraft:block/cobblestone_wall_side", "uvlock": true }
    },
    {
      "when": { "north": "tall" },
      "apply": { "model": "minecraft:block/cobblestone_wall_side_tall", "uvlock": true }
    }
  ]
}
```

### 3. 未迁移资源包的崩溃与失效现象
若旧资源包直接放入 1.16.2+ 运行：
1. 原版 `BlockModelShaper` 在烘焙方块状态时，根据当前游戏注册的方块属性遍历，要求获取包含 `north=low`、`north=tall` 的模型配置；
2. 旧 JSON 中声明的 `"north": "true"` 在新的状态定义表中**完全无法被识别**，条件匹配直接返回 `false`；
3. 墙体在游戏内将变成没有任何侧翼连接的“光秃立柱”，甚至由于匹配失败直接触发紫色黑色缺失方块网格。

---

## 三、`multipart` 与 `variants` 差异与迁移算法

由于旧资源包中旧贴图侧翼通常只有单一模型，迁移的目标是**让旧包在低墙和高墙状态下均呈现等价的侧板连接**。

### 1. `multipart` 并集语法迁移
Minecraft 的 `multipart` 的 `when` 条件中，官方允许使用管道符 `|` 声明并集条件（例如 `"north": "low|tall"`）。
因此在 `multipart` 节点中：
- `true` 智能等价迁移为：`low|tall`；
- `false` 智能等价迁移为：`none`；
- `up` 属性保持布尔值不变。

转换后的状态声明示例如下：
```json
{
  "when": { "north": "low|tall" },
  "apply": { "model": "minecraft:block/cobblestone_wall_side", "uvlock": true }
}
```
这种写法既完美兼容了 1.16.2 的方块状态机，又复用了旧包已有的侧板模型，在任何高度连接下均能正常渲染。

### 2. `variants` 笛卡尔积展开算法
部分旧资源包使用的是传统的 `variants` 字典枚举（例如 `"east=false,north=true,south=false,up=true,west=false"`）。
**致命限制**：原版 `Variant` 解析器按键名进行精确字符串切分，**`variants` 的键完全不支持 `|` 并集语法**！
如果直接在键中写入 `north=low|tall`，原版会直接抛出非法属性值异常。

**解决方案（笛卡尔积组合展开）**：
必须将含有旧布尔键的条目按属性取值进行笛卡尔积（Cartesian Product）全展开：
- 每个旧的 `true` 展开为 `low` 和 `tall` 两个分支；
- 每个旧的 `false` 展开为 `none`；
- 例如一条包含 2 个 `true` 和 2 个 `false` 的旧条件，将精确展开为 $2 	imes 2 = 4$ 条独立的 `variants` 配置项；
- 设置最大展开安全阈值（如 256 条），防止异常配置导致内存或计算溢出。

---

## 四、ViaResourcePack 项目实现对照

在 ViaResourcePack 的 [ClassicWallUpgrade.java](file:///D:/Code/jsucraft/Mods/ViaResourcePack/core/src/main/java/top/syshub/viarp/convert/classic/ClassicWallUpgrade.java) 中，该迁移规则被完整实现并在升至格式 6 时自动触发：

```java
// top/syshub/viarp/convert/classic/ClassicWallUpgrade.java
private static List<String> convert(Object raw) {
    if (raw instanceof Boolean) {
        return ((Boolean) raw).booleanValue() ? BOTH_HEIGHTS : NO_SIDE;
    }
    ...
}
```
- `handles(file)` 精准锁定 `assets/minecraft/blockstates/*_wall.json`，绝不误伤栅栏（Fence）等其它仍然使用布尔四向属性的方块；
- `migrateMultipart` 实现了高效的原位并集重写；
- `migrateVariants` 实现了安全的笛卡尔积组合展开与键名重组；
- 对已处于 `low` / `tall` 枚举状态的文件自动跳过，具有绝对的幂等性。
