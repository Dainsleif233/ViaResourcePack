# 1 → 2：物品标签谓词（Property）与动态覆写（Overrides）

`15w31a` 用统一的数据驱动谓词机制 **Item Properties & Model Overrides** 彻底替代了 `1.8.8` 中硬编码在 `ModelBakery`、`ItemRenderer`、`ItemFrameRenderer`、`ClockSprite`、`CompassSprite` 与 `ItemInHandLayer` 里的动态物品切换逻辑。

---

## 一、核心架构与加载烘焙管线

### 1. 接口与物品注册
- `net/minecraft/item/ItemProperty.java`（`43074–43086`）：新增函数式语义接口：
  ```java
  public interface ItemProperty {
     float apply(ItemStack itemStack, World world, LivingEntity livingEntity);
  }
  ```
- `net/minecraft/item/Item.java`（`42685, 42710–42720`）：每个 `Item` 实例持有私有注册表 `Registry<Identifier, ItemProperty> properties = new MappedRegistry<>()`，提供：
  - `public final void addProperty(Identifier, ItemProperty)`
  - `public ItemProperty getProperty(Identifier)`
  - `public boolean hasProperties()`

> [!NOTE]
> 属性注册绑定在**具体 `Item` 子类实例**上，而非全局静态表。只有自身调用了 `addProperty` 或继承自 `Item()` / `setMaxDamage(i > 0)` 的物品才具备对应属性。

### 2. 模型加载与烘焙（`ModelBakery`）
- `ModelBakery.loadItemModels`（`16650–16684`）：为每个已注册物品加载基础模型后，**仅当 `item.hasProperties()` 为真时**，遍历 `blockModel.getOverrideModels()` 并通过 `loadItemModel(id.toString(), id, itemId)` 加载，写入 `this.itemModelLocations`（供 `bakeItemModels` 烘焙并注册为 `ModelIdentifier(id, "inventory")`）。
  - 注意：`item.hasProperties()` 实际上对任何调用了默认构造器 `Item()` 的物品都为真（因为 `Item()` 必然注册了 `lefthanded`）。
  - 所有 `override.model` 引用的路径解析规则同普通 `ModelIdentifier(identifier, "inventory")`，不自动补 `"item/"` 前缀（JSON 内需写 `"item/..."` 或相对 `models/` 的完整模型 ID）。
- `BakedModel` / `BasicBakedModel` / `EmptyBakedModel`（`16163`, `16185`, `18944`）：新增 `getItemOverrides()` 返回 `ItemOverrides`；`ModelBakery.bakeModel`（`16852`）与 `ModelBakery.bakeItemModels`（`16808`）把 `blockModel.getItemOverrides()` 写入烘焙产物（包括使用 `builtin/entity` 的 `EmptyBakedModel`）。

### 3. JSON 语法与运行时匹配算法（`ItemOverride` / `ItemOverrides`）
- 源码：`net/minecraft/client/resource/model/ItemOverride.java:18986–19055`、`ItemOverrides.java:19056–19094`

模型 JSON 顶层结构：
```json
{
  "parent": "item/generated",
  "textures": { "layer0": "items/bow_standby" },
  "overrides": [
    { "predicate": { "pulling": 1 }, "model": "item/bow_pulling_0" },
    { "predicate": { "pulling": 1, "pull": 0.65 }, "model": "item/bow_pulling_1" },
    { "predicate": { "pulling": 1, "pull": 0.9 }, "model": "item/bow_pulling_2" }
  ]
}
```

运行时求值规则（完全由源码 `ItemOverrides` 与 `ItemOverride.test` 确定）：
1. **逆序遍历（末行优先，Last Match Wins）**：`ItemOverrides(List<ItemOverride>)` 在构造时按 `i = list.size() - 1` 倒序存入内部列表（`ItemOverrides.java:19078–19080`），`resolve(...)` 返回首个满足 `test(...)` 的条目模型 ID，无一匹配时返回 `null`。
2. **多谓词为逻辑与（AND），单谓词采用 `>= threshold`**：
   ```java
   // ItemOverride.test(ItemStack, World, LivingEntity), 19023–19034
   for (Entry<Identifier, Float> entry : this.predicates.entrySet()) {
      ItemProperty itemProperty = item.getProperty(entry.getKey());
      if (itemProperty == null || itemProperty.apply(itemStack, world, livingEntity) < entry.getValue()) {
         return false;
      }
   }
   return true;
   ```
   - 缺失命名空间前缀时 `new Identifier(key)` 依托 `Identifier` 新行为自动解析为 `minecraft:<key>`。
   - 若物品没有注册对应 `key` 的 `ItemProperty`（`itemProperty == null`），判定为 `false`。
   - 返回模型 ID 后，`ItemRenderer.getModel`（`14615–14631`）查找 `new ModelIdentifier(identifier, "inventory")`。
   - 空 `"predicate": {}` 会导致 `for` 循环零次立即返回 `true`。

---

## 二、客户端渲染调用方传入上下文对比

| 调用方（补丁行号） | 传入 `world` | 传入 `livingEntity` | 备注 |
| --- | --- | --- | --- |
| `ItemRenderer.renderItemInHand(ItemStack, LivingEntity, Type, boolean)`（`14637–14642`） | `livingEntity.world` | `livingEntity` | `ItemInHandRenderer` 与 `ItemInHandLayer` / `WitchItemInHandLayer` / `WornSkullLayer` 均走此入口 |
| `ItemRenderer.renderItemInHand(ItemStack, Type)`（`14608–14613`） | `null` | `null` | `ItemFrameRenderer`（`14448`）与 `ItemSpriteRenderer`（`14881`）调用此重载；`ClockItem`/`CompassItem` 通过 `itemStack.getItemFrame().world` 找回世界 |
| `ItemRenderer.renderGuiItem(LivingEntity, ItemStack, int, int)`（`14755–14761`） | `null` | `livingEntity`（若从 `renderGuiItem(ItemStack, i, j)` 进入则为 `null`） | 玩家快捷栏 (`GameGui:9247`)、容器槽位 (`InventoryMenuScreen:10046`) 传入 `player`；世界外或无主槽位传 `null` |
| `ItemEntityRenderer`（`14372`） | `itemEntity.world` | `null` | 地面掉落物只传世界、无持有生物 |

---

## 三、全部 8 个内置物品标签谓词详解

| 谓词 ID（`minecraft:`） | 注册对象（源码行号） | 返回值公式 / 精确实现 | 常见阈值与 `15w31a` 快照特性 |
| --- | --- | --- | --- |
| `lefthanded` | 全部 `Item` 构造器（`Item.java:42680–42684, 42727`） | `livingEntity != null && livingEntity.getMainArm() != Arm.RIGHT ? 1.0F : 0.0F` | 主手设为左手且被实体持有时为 `1.0F`，否则 `0.0F`（无实体情境如 GUI 无主/掉落物/展示框为 `0.0F`） |
| `damaged` | 任意 `setMaxDamage(i > 0)` 物品（`Item.java:42670–42674, 42770–42773`） | `itemStack.isDamaged() ? 1.0F : 0.0F` | 耐久有损耗为 `1.0F`（注：`Item` 字段定义在构造期间注册，因此只有 `maxDamage > 0` 的工具/武器/护甲/弓/钓竿等可用） |
| `damage` | 同上（`Item.java:42675–42679, 42770–42773`） | `MathHelper.clamp((float)itemStack.getDamage() / itemStack.getMaxDamage(), 0.0F, 1.0F)` | 已损耗比例 `[0.0, 1.0]`，支持在原版损坏阈值自定义贴图 |
| `pull` | `BowItem`（`BowItem.java:41064–41081`） | 若 `livingEntity == null` 返回 `0.0F`；否则取 `itemStack2 = livingEntity.getItemInUse()`，当 `itemStack2 != null && itemStack2.getItem() == Items.BOW` 时返回 **`(itemStack.getUseDuration() - livingEntity.getItemInUseDuration()) / 20.0F`**，否则 `0.0F` | **`15w31a` 源码细节**：未加 `[0, 1]` 截断，满蓄或超过 20 tick 后可大于 `1.0F`；且判等只比较 `getItem() == Items.BOW`，不比较栈引用 `== itemStack` |
| `pulling` | `BowItem`（`BowItem.java:41085–41089`） | `livingEntity != null && livingEntity.isUsingItem() && livingEntity.getItemInUse() == itemStack ? 1.0F : 0.0F` | 此处严格要求当前正在使用的栈就是本渲染栈 `== itemStack`（支持双持时另一只手另一把弓不误触发拉弓模型） |
| `cast` | `FishingRodItem`（`FishingRodItem.java:42264–42268`） | `livingEntity instanceof PlayerEntity && ((PlayerEntity)livingEntity).fishingBobber == null ? 0.0F : 1.0F` | **⚠️ `15w31a` 已知逻辑反转陷阱**：当 `livingEntity == null`（掉落物、物品展示框、`renderGuiItem` 无实体版本）或非玩家生物持有时，`livingEntity instanceof PlayerEntity` 为 `false`，表达式短路后 **返回 `1.0F`（抛竿态）而非 `0.0F`**！仅当玩家手里拿着钓竿且浮漂为空时才返回 `0.0F` |
| `time` | `ClockItem`（`ClockItem.java:41425–41464`） | 见下节「钟表与指南针迁移」 | `[0.0, 1.0)` 归一化一天时间，带平滑摆动阻尼 |
| `angle` | `CompassItem`（`CompassItem.java:41484–41540`） | 见下节「钟表与指南针迁移」 | `[0.0, 1.0)` 归一化指针偏角 |

---

## 四、钟表/指南针动态精灵移除与 `time` / `angle` 替换对比

### 1. 移除的旧系统文件与引用
- 删除 `net/minecraft/client/render/texture/ClockSprite.java`（`17775–17830`）与 `CompassSprite.java`（`17831–17907`）。
- `TextureAtlasSprite.java`（`17908–17942`）删除静态字段 `clockPath` / `compassPath` 与 `setClockPath` / `setCompassPath`；`builtIn(Identifier)` 直接统一返回 `new TextureAtlasSprite(identifier.toString())`。
- `ModelBakery.java`（`16407–16422, 16638–16645, 16919–16948`）删除 `COMPASS_GENERATION_MARKER`、`CLASS_GENERATION_MARKER` 以及 `loadBlockModel` 中对 `"builtin/compass"` 和 `"builtin/clock"` 的识别——格式 `2` 资源包再将物品 `parent` 设为 `builtin/clock` 或 `builtin/compass` 时，模型加载器将无法将其识别为内置生成标记（只能依赖 `item/generated` + `overrides`）。
- `ItemFrameRenderer.java`（`14419–14442, 14451–14453`）删除针对 `Items.COMPASS` 临时篡改 `CompassSprite` 状态、单独 tick 更新角度后还原的特判。

### 2. 新 `ClockItem` / `CompassItem` 机制
- `ClockItem`（`41425–41464`）：
  - 当 `livingEntity == null && !itemStack.isInItemFrame()` 时直接返回 `0.0F`。
  - 优先取 `livingEntity`，否则取 `itemStack.getItemFrame()`；`world == null` 时从实体补 `entity.world`。
  - 自然维度（`world.dimension.isNatural()`）取 `world.getTimeOfDay(1.0F)`，地狱/末地等非自然维度取 `Math.random()`；每世界 tick 阻尼平滑：`e = (d - rotation) % 1.0` → `rotationStep = (rotationStep + e * 0.1) * 0.8`（注意 `15w31a` 暂未保留旧 `ClockSprite` 里 `while (e < -0.5) / while (e >= 0.5)` 最短路环绕与 `clamp`），最终返回 `MathHelper.positiveModulo((float)rotation, 1.0F)`。
- `CompassItem`（`41484–41540`）：
  - 同样要求持有生物非空或位于展示框中，否则返回 `0.0F`。
  - 自然维度下，生物取 `entity.yaw`，展示框内调用 `getRotation(ItemFrameEntity)`（`MathHelper.wrapDegrees(180 + itemFrameEntity.dir.getIdHorizontal() * 90)`）；计算指向世界出生点 `(world.getSpawnPoint())` 的方位角：`f = Math.PI - ((d % 360 - 90) * PI / 180 - atan2(spawn.z - entity.z, spawn.x - entity.x))`；非自然维度随机 `Math.random() * 2 * Math.PI`。
  - **仅当 `bl`（即手持生物存在时）才应用 `wobble`**（`e %= 2*PI`，`clamp(e, -1.0, 1.0)`，`*0.1 / *0.8`）；展示框内的指南针直接关闭摆动即时指向。最终 `positiveModulo((float)(f / (2*PI)), 1.0F)`。

---

## 五、随动清除的旧硬编码切换点

| 原版类 | `1.8.8` 旧逻辑（均已删除） | `15w31a` 替代手段 |
| --- | --- | --- |
| `ModelBakery.registerItemVariants`（`16693, 16695`） | `Items.BOW` 列表含 `bow_pulling_0..2`；`Items.FISHING_ROD` 含 `fishing_rod_cast` | 由 `loadItemModels` 通过根模型 `"overrides"` 自动发现并加载子模型 |
| `ItemRenderer.registerModels`（`14801–14805, 14815–14816`） | 将 `BOW` meta `1/2/3`、 `FISHING_ROD` meta `1` 注册进 `ItemModelMesher` | 仅注册基础 meta `0`（`"bow"` / `"fishing_rod"`），运行期由 `getModel` 经 `overrides` 转跳 |
| `ItemRenderer.renderItemInHand`（`14647–14666`） | 直接特判 `Items.FISHING_ROD && fishingBobber != null` 与 `Items.BOW && itemInUse != null` 分档切换 `ModelIdentifier` | 统一调 `getModel(itemStack, world, livingEntity)` |
| `ItemInHandLayer.doRender`（`15847–15849`） | 当 `playerEntity.fishingBobber != null` 时临时构造 `new ItemStack(Items.FISHING_ROD, 0)` | 直接渲染原 `ItemStack`，由 `cast` 谓词决定外观（顺便避免了原来抛竿时临时替换 ItemStack 弄丢原棒材质/附魔的问题） |
