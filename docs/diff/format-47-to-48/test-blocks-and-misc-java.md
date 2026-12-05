# 测试方块与其余 Java（format 47 → 48）

> 依据 `refer/diff/47-48.patch» 中不属于鞍具、模型与渲染状态的文件，行号为补丁行号。这些改动不改变资源文件的读取方式，记录在此是为了说明「为什么不需要迁移」。总体结论见 [README.md](README.md)。

## 1 测试方块与测试实例方块

- `BlockModelGenerators»（:1-71）为 `test_block» 与 `test_instance_block» 生成方块状态、方块模型和物品模型；原版对应资产是新增的 `blockstates/»、`items/»、`models/block/» 与 `textures/block/test_block_{accept,fail,log,start}.png»、`test_instance_block.png»。
- `BlockEntityRenderers»（:1791-1803）：`STRUCTURE_BLOCK» 从 `StructureBlockRenderer» 改为 `BlockEntityWithBoundingBoxRenderer»，并新增 `TEST_INSTANCE_BLOCK → TestInstanceRenderer»。
- 新增 `BlockEntityWithBoundingBoxRenderer»（:1804-1942）承接带包围盒的方块实体渲染；`StructureBlockRenderer» 删除（:1943-2113）；新增 `TestInstanceRenderer»（:2114-2153）。
- 新增两个编辑界面 `TestBlockEditScreen»（:157-247）与 `TestInstanceBlockEditScreen»（:248-476）；`LocalPlayer»（:1682-1728）负责打开它们；`ClientPacketListener» 处理 `ClientboundTestInstanceBlockStatus»；`CreateWorldScreen»（:477-491）在 IDE 运行时加载 tests 数据包。
- 这些全是新方块的新内容（红线 12）：旧包没有对应文件，不需要迁移。

## 2 信标渲染器泛型化

`BeaconRenderer»（:1729-1790）的参数从 `BeaconBlockEntity» 改为 `<T extends BlockEntity & BeaconBeamOwner>»，通过接口读取光柱数据。行为不变，纯类型重构。

## 3 村民职业图层改用 Holder

`VillagerProfessionLayer»（:2768-2873）的缓存键由值类型改为 `Holder»/`ResourceKey»；`unwrapKey» 为空时回退到 `MissingTextureAtlasSprite.getLocation()»。`VillagerDataHolderRenderState»、`VillagerRenderState»、`ZombieVillagerRenderState»（:2966-3019）同步。纹理路径不变。

## 4 物品模型属性 codec

`SelectItemModelProperty»（:3086-3154）抽出 `createCasesFieldCodec» 与 `validateCases»，`SelectItemModelProperties»（:3076-3085）同步，新增 `ComponentContents»（:3020-3075）表示组件内容选择。物品模型 JSON 的既有结构不变。

## 5 热带鱼字段改名

`TropicalFishRenderState.variant» 改为 `pattern»（:2954-2965），`TropicalFishPatternLayer»（:2756-2767）与 `TropicalFishRenderer»（:2485-2512）跟进。这是内部字段名，不是资源路径。

## 6 其余

- `HorseInventoryScreen»（:145-156）：`isSaddleable()» 改为 `canUseSlot(EquipmentSlot.SADDLE)»。
- `FittingMultiLineTextWidget»（:96-144）：渲染逻辑重构，并覆写 `setMessage»。
- `LocalPlayer»（:1682-1728）：冲刺判定改为 `this.input.hasForwardImpulse() && (this.isUnderWater() || this.input.getMoveVector().length() >= 0.8)»。
- `ClientLevel»（:1606-1617）与 `ClientPacketListener»（:1618-1669）：`absMoveTo»/`moveTo» 改名为 `absSnapTo»/`snapTo»。
- `ReportEnvironment»（:1670-1681）：客户端版本串 `25w02a» → `25w03a»。

## 7 是否需要迁移

不需要。本组没有任何资源路径、字段或 `.mcmeta» 的定义变更；`test_block»/`test_instance_block» 属于新增内容，按红线 12 不处理。项目 `IntermediatePackUpgrades» 也没有为这些改动添加额外规则。
