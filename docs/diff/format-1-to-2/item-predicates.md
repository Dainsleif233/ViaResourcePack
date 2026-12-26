# 1 → 2：物品标签谓词（Property）与动态覆写（Overrides）

> 依据源码补丁：[1.8.9@mcp..1.9@mcp.patch](../../../refer/diff/1.8.9@mcp..1.9@mcp.patch)
> 核心涉及文件：
> - 谓词注册与烘焙：
>   - `net/minecraft/item/IItemPropertyGetter.java`（物品属性提取器接口）
>   - `net/minecraft/item/Item.java`（全局谓词注册表 `properties`）
>   - `net/minecraft/client/renderer/block/model/ItemOverrideList.java`（模型覆写列表）
>   - `net/minecraft/client/renderer/block/model/ItemOverride.java`（单条覆写规则）
>   - `net/minecraft/client/renderer/block/model/ModelBakery.java`（覆写子模型加载与烘焙）
> - 核心特化物品实现：
>   - `net/minecraft/item/ItemBow.java`（`pull`、`pulling`）
>   - `net/minecraft/item/ItemFishingRod.java`（`cast`）
>   - `net/minecraft/item/ItemCompass.java`（`angle`）
>   - `net/minecraft/item/ItemClock.java`（`time`）

---

## 一、 核心架构与覆写匹配算法（`ItemOverrideList`）

在 1.8.9 中，动态物品（如拉弓的弓、抛线的钓竿、随时间旋转的钟表、指向重生的指南针）全部依赖客户端硬编码的特殊纹理精灵（`ClockSprite` / `CompassSprite`）或特殊的类方法硬编码切换。

在 1.9 中，Mojang 引入了完全由数据驱动的物品动态模型调度管线——**Overrides 机制**。

### 1. `ItemOverrideList` 倒序构建与「末行优先」原则
比对 1.9 的构造函数源码：
```java
// ItemOverrideList.java:16–20
public ItemOverrideList(List<ItemOverride> list) {
   for (int i = list.size() - 1; i >= 0; i--) {
      this.overrides.add(list.get(i)); // 关键：倒序插入内部列表！
   }
}
```
- 运行时从前往后遍历 `this.overrides`；
- 因为构建时是**倒序**存入的，所以在实际匹配时，**在 JSON 文件中书写在最下方的覆写项具有最高优先级**；
- 这一机制允许模型作者先写宽松的低阈值项（如 `pull >= 0.0`），再写严苛的高阈值项（如 `pull >= 0.9`），无需为每条规则指定封闭的上下界区间。

### 2. `ItemOverride.matchesItemStack` 的 `>=` 判定规则
比对单条规则的匹配源码：
```java
// ItemOverride.java:32–43
boolean matchesItemStack(ItemStack itemStack, World world, EntityLivingBase entityLivingBase) {
   Item item = itemStack.getItem();

   for (Entry<ResourceLocation, Float> entry : this.mapResourceValues.entrySet()) {
      IItemPropertyGetter getter = item.getPropertyGetter((ResourceLocation)entry.getKey());
      // 关键判定：只要属性值严格小于期望阈值，直接判定不匹配！
      if (getter == null || getter.apply(itemStack, world, entityLivingBase) < (Float)entry.getValue()) {
         return false;
      }
   }

   return true; // 所有声明的谓词均满足 apply >= threshold 时命中！
}
```

---

## 二、 1.9 全套 9 个内置物品谓词详解

在 1.9 正式版中，游戏内建了 9 种基础谓词，覆盖了耐久、手持、冷却与特化动画：

| 谓词标识符（`predicate`） | 适用物品 | 返回值范围与物理含义 | 典型应用模型 |
| --- | --- | --- | --- |
| `damaged` | 所有可损耗耐久物品 | `0.0F`（未受损）或 `1.0F`（耐久不满） | 武器/工具破损提示 |
| `damage` | 所有可损耗耐久物品 | `[0.0, 1.0]`：当前消耗耐久占比（`itemDamage / maxDamage`） | 材质随耐久下降阶梯式破损 |
| `lefthanded` | 所有物品 | `1.0F`（左手持有且主手非左手）或 `0.0F` | 副手特化模型展示 |
| `cooldown` | 所有物品（**1.9 新增**） | `[0.0, 1.0]`：物品冷却倒计时剩余比例（末影珍珠、紫颂果、盾牌破盾） | 冷却进度扇形遮罩动画 |
| `pulling` | `ItemBow` | `1.0F`（正在拉弓蓄力）或 `0.0F` | 切换到拉弓动作姿态 |
| `pull` | `ItemBow` | `[0.0, 1.0]`：蓄力时间比例（`(useTicks - 0) / 20.0F`） | `bow_pulling_0` / `_1` / `_2` |
| `cast` | `ItemFishingRod` | `1.0F`（已抛出鱼线）或 `0.0F` | `fishing_rod_cast.json` |
| `time` | `ItemClock` | `[0.0, 1.0]`：主世界太阳角度或地狱/末地混沌随机角度 | 钟表 64 帧旋转模型 |
| `angle` | `ItemCompass` | `[0.0, 1.0]`：指针对准重生点的正北夹角 | 指南针 32 帧旋转模型 |

---

## 三、 钟表与指南针动态精灵移除与帧模型体系

这是 1.8.9 到 1.9 最具破坏性的资源包变更之一。

### 1. 移除的硬编码系统与旧文件
- 1.8.9 客户端内嵌了 `ClockSprite` 与 `CompassSprite`，游戏在运行时逐帧计算角度并在单张贴图上重绘指针；
- 模型继承自内部伪模型 `builtin/clock` 与 `builtin/compass`，根模型 JSON 仅有贴图声明，**没有任何 `elements` 网格**；
- 在 1.9 中，**原版彻底删除了 `ClockSprite` 与 `CompassSprite`**，同时 `builtin/clock` 也不再承担帧计算职责。若直接将 1.8.9 资源包放入 1.9 客户端，钟表和指南针将永远静止在第 0 帧或变为紫黑块。

### 2. 1.9 标准规范结构
1.9 要求将动态钟表与指南针转为标准的模型 Overrides 结构：
- `clock.json`（根模型）：继承 `item/generated`，内部声明 65 项 `overrides`（`time: 0.0` 至 `time: 0.9921875`）；
- 生成 64 个子帧模型：`clock_00.json` 至 `clock_63.json`，各自绑定对应的独立切片贴图 `clock_00.png` 至 `clock_63.png`；
- `compass.json`（根模型）：内部声明 33 项 `overrides`，调度 32 个子帧模型 `compass_00.json` 至 `compass_31.json`。

---

## 四、 ViaResourcePack `case 2` 的工程实现

在 [ClassicPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 与 [ClassicClockTextures.java](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicClockTextures.java) 中，模组实现了全套自动化救济：

1. **自动补齐原版弓与钓竿 Overrides（`upgradeModels`）**：
   - 扫描包内若提供了自定义 `bow.json` 或 `fishing_rod.json` 但未包含 `overrides`，模组自动注入标准的拉弓三段变体（`pulling: 1`, `pull: 0.65`, `pull: 0.9`）与抛竿变体（`cast: 1`），使旧包武器无需重做即可获得 1.9 动态特性。
2. **钟表与指南针切片重构（`ClassicClockTextures`）**：
   - 读取旧包中 16×1024 的纵向钟表贴图条（或高清自适应规格），自动切片产出 64 张独立的 `clock_XX.png` 帧贴图；
   - 生成配套的 64 个 `clock_XX.json` 帧模型；
   - 自动重写根模型 `clock.json`，注入 65 条带有精确 `time` 浮点阈值的 `overrides`，将父级安全迁移为 `item/generated`；指南针同理切片生成 32 帧与 33 条 `angle` 规则。
