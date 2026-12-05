# Java 侧重构：tint 源、手中物品、指南针、UI 与区块渲染

> 锚点均指 `refer/diff/45-46.patch`。本文件覆盖不影响资源包文件格式的 Java 改动；`Time`/`LocalTime`/`ContextDimension` 等物品模型属性见 [item-model-schema.md](item-model-schema.md)。

## 1. tint 源签名

- `ItemTintSource.calculate` 由 `(ItemStack)` 改为 `(ItemStack, @Nullable ClientLevel, @Nullable LivingEntity)`；10 个实现（`Constant`、`CustomModelDataSource`、`Dye`、`Firework`、`GrassColorSource`、`MapColor`、`Potion`、`TeamColor` 等）同步改签名，`BlockModelWrapper`（`:605-616`）传入上下文。
- 新 tint 源 `TeamColor`（`:199-236`，注册 id `team` 在 `:146`）：读取实体队伍颜色，缺省 `default`。属新增。
- 对资源包：`tints` 的 JSON 结构不变，只是新增一个可用 `type`。

## 2. 手中物品交换动画

- `ClientItem.Properties` 新增 `hand_animation_on_swap`（默认 `true`，`:641`）。
- `ItemModelResolver.shouldPlaySwapAnimation`（`:695-727`，方法在 `:723`）按物品模型的 properties 决定是否播放交换动画。
- `ItemInHandRenderer`（`:425-573`）：构造器多收一个 `ItemModelResolver`；`tick` 用 `shouldInstantlyReplaceVisibleItem`（`:456`）替代 `ItemStack.matches`；`EntityRenderDispatcher`（`:593-604`）负责传入。
- 对资源包：`items/*.json` 顶层可写 `hand_animation_on_swap: false`。属新增可选字段。

## 3. 指南针与时钟的取值语义

- `CompassAngleState`（`:780-816`）：
  - 新增 `CompassTarget.NONE`（`:795`），`get` 返回 `null`；
  - `SPAWN` 由 `CompassItem.getSpawnPosition(clientLevel)` 改为 `GlobalPos.of(clientLevel.dimension(), clientLevel.getSharedSpawnPos())`，不再依赖原版物品类；
  - `RECOVERY/LODESTONE` 不变。
- `ItemModelGenerators`（`:242-280`）：原版数据生成器把时钟/指南针写成 `select/context_dimension`（通过新助手 `ItemModelUtils.inOverworld`，`:322`）。这是原版生成自己的 JSON，不是资源包格式变化。
- 对资源包：`compass` 的 `target` 枚举多了 `none`，旧值全部保留。

## 4. UI

- `BundleMouseActions`（`:329-340`）：`onSlotClicked` 不再把 `PICKUP` 当作「取出未选中物品」的点击（只剩 `QUICK_MOVE`/`SWAP`）。
- `AbstractSliderButton`（`:341-357`）：滑条与把手的贴图选择加入 `isActive()` 判断。
- `ChatSelectionScreen`（`:381-395`）：列表条目的 `mouseClicked` 返回 `canSelect()`。
- 无资源包定义变化。

## 5. 玩家与区块渲染

- `LocalPlayer`（`:408-424`）：使用物品时只在非水下重置疾跑（旧代码在水下也重置）。
- `SectionRenderDispatcher`（`:574-592`）：删除 `hasAllNeighbors()` 与 `isCancelled` 的提前取消分支。
- 引擎行为变化，无资源包定义变化。

## 6. 数据生成与版本锚点

- `ItemModelGenerators`（`:242-280`）、`ModelProvider`（`:281-300`）、`ItemModelUtils`（`:301-328`）是原版 datagen，产出的是原版自己的 `items/*.json`，不是迁移目标。
- `ReportEnvironment`（`:396-407`）：客户端版本串 `"24w45a"` → `"1.21.4-pre1"`（`:404`），即本边界的版本锚点。
