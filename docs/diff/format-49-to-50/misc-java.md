# 其余纯 Java 变更

> 对应补丁：`ClientLevel`（patch:744-760）、`ClientPacketListener`（:761-791）、`ReportEnvironment`（:792-803）、`LocalPlayer`（:897-1057）、`HorseInventoryScreen`（:35-60）、`TestInstanceBlockEditScreen`（:61-80）、`OptimizeWorldScreen`（:81-117）、`ZombifiedPiglinRenderer`（:1677-1688）。
> 结论：全部只影响客户端逻辑、GUI、网络协议或调试信息，**没有资源路径、资源类型或解析规则变化**，资源包无需迁移。

## 1. LocalPlayer：疾跑判定重写

patch:897-1057。旧的零散判定被收拢成两个方法，并在 `canStartSprinting` 里加了一条水中条件：

```java
// 旧
private boolean shouldStopSprinting() { return this.hasBlindness() || this.isFallFlying() && !this.isUnderWater() || this.isPassenger() && !this.vehicleCanSprint(this.getVehicle()); }
private boolean hasEnoughImpulseToStartSprinting() { ... }
private boolean hasEnoughFoodToStartSprinting() { ... }
// 新
private boolean shouldStopRunSprinting() {
   return this.hasBlindness()
      || this.isPassenger() && !this.vehicleCanSprint(this.getVehicle())
      || !this.input.hasForwardImpulse()
      || !this.hasEnoughFoodToSprint()
      || this.horizontalCollision && !this.minorHorizontalCollision
      || this.isInWater() && !this.isUnderWater();
}
private boolean shouldStopSwimSprinting() {
   return this.hasBlindness()
      || this.isPassenger() && !this.vehicleCanSprint(this.getVehicle())
      || !this.isInWater()
      || !this.input.hasForwardImpulse() && !this.onGround() && !this.input.keyPresses.shift()
      || !this.hasEnoughFoodToSprint();
}
// canStartSprinting() 新增最后一条
&& (!this.isInWater() || this.isUnderWater());
```

`hasEnoughFoodToStartSprinting` 改名为 `hasEnoughFoodToSprint`，`hasEnoughImpulseToStartSprinting` 被删除（改为直接读 `this.input.hasForwardImpulse()`）。启动疾跑的条件判断从「按 `options.keySprint`」改为「按 `input.keyPresses.sprint()`」，并把「使用物品时重置 `sprintTriggerTime`」并入 `bl2 || this.isUsingItem() && !this.isPassenger()` 分支。

## 2. ClientPacketListener：队伍选项改为枚举

patch:761-791。网络包参数 `parameters.getNametagVisibility()` / `getCollisionRule()` 现在直接是 `Team.Visibility` / `Team.CollisionRule` 枚举，删掉了 `Visibility.byName(...)` / `CollisionRule.byName(...)` 与 null 检查：

```java
- Visibility visibility = Visibility.byName(parameters.getNametagVisibility());
- if (visibility != null) { playerTeam.setNameTagVisibility(visibility); }
- CollisionRule collisionRule = CollisionRule.byName(parameters.getCollisionRule());
- if (collisionRule != null) { playerTeam.setCollisionRule(collisionRule); }
+ playerTeam.setNameTagVisibility(parameters.getNametagVisibility());
+ playerTeam.setCollisionRule(parameters.getCollisionRule());
```

这是协议字段类型的 Java 侧表现，不影响资源包。

## 3. ClientLevel.playPlayerSound

patch:744-760。新增 `playPlayerSound(SoundEvent, SoundSource, float, float)`：玩家存在时播放 `EntityBoundSoundInstance`（绑定到本地玩家的声音实例）。新的声音事件类型，不是资源改名。

## 4. HorseInventoryScreen：鞍槽与驴的身体槽

patch:35-60。

- 鞍槽的显示条件从 `this.horse.canUseSlot(EquipmentSlot.SADDLE)` 改为 `canUseSlot(SADDLE) && this.horse.getType().is(EntityTypeTags.CAN_EQUIP_SADDLE)`。
- 身体槽从「仅 `CAN_WEAR_HORSE_ARMOR`」改为 `CAN_WEAR_HORSE_ARMOR || this.horse instanceof Llama`。

GUI 槽位显示逻辑，不涉及贴图路径（槽位贴图本身是固定的 HUD 精灵常量）。

## 5. TestInstanceBlockEditScreen：尺寸 clamp

patch:61-80，`parseSize` 由 `Math.max(1, ...)` 改为 `Mth.clamp(value, 1, 48)`。纯 GUI 输入范围。

## 6. OptimizeWorldScreen：参数改为 WorldData

patch:81-117。屏幕与 `WorldUpgrader` 的构造参数由 `LevelSettings` 改为 `WorldData`：标题改为 `Component.translatable("optimizeWorld.title", worldData.getLevelSettings().levelName())`，升级器改为 `new WorldUpgrader(levelStorageAccess, dataFixer, worldData, registryAccess, bl, false)`。世界优化流程，与资源无关。

## 7. ReportEnvironment：版本串

patch:792-803，`getClientVersion()` 追加的字符串由 `"25w04a"` 改为 `"25w05a"`。这是补丁内唯一的版本锚，只出现在崩溃/反馈报告里。

## 8. ZombifiedPiglinRenderer：外层盔甲层索引

patch:1677-1688。构造 `HumanoidArmorModel` 时最后一个参数由 `modelLayerLocation5` 改为 `modelLayerLocation6`（原来外层盔甲复用了内层）。这是渲染 bug 修复，模型层路径不变。

## 9. 判定

八项都属于「原版客户端行为」，既不是旧包既有内容的定义变更，也不是新增的资源类型；按红线 12–14 都不触发迁移，也不会让旧包加载失败。
