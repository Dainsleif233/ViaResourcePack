# 粒子、实体与内部重构

## 1. 粒子类型：移除 `item_snowball`、新增 `freezing`

官方说明（`docs/research/resource-pack-versions/06.md`:41-45）：新增 `minecraft:freezing` 粒子（被冰冻影响的实体发出，简单粒子），移除 `minecraft:item_snowball` 粒子类型。

补丁证据（`net/minecraft/client/particle/ParticleResources.java`，补丁 :10349 / :10357）：

```diff
-      this.register(ParticleTypes.ITEM_SNOWBALL, new SnowballProvider());
+      this.register(ParticleTypes.FREEZING, net.minecraft.client.particle.FreezingParticle.Provider::new);
```

同时删掉 `import net.minecraft.client.particle.BreakingItemParticle.SnowballProvider;`。`ParticleTypes` 常量本身在 `net/minecraft/core/particles`（共享代码），不在纯客户端的补丁里。

**资源包侧语义**：`assets/minecraft/particles/<类型>.json` 是该粒子类型的描述（贴图集合）。类型不存在后，同 id 的 JSON 没有任何消费者——包里有 `assets/minecraft/particles/item_snowball.json` 就应当删除。原版从未提供过这个文件，JAR 差分也证实没有 `item_snowball` 资产被删。

`particles/freezing.json`、`particle/freezing_0..5.png`、`mob_effect/freezing.png` 是新增内容，按红线 12 不补齐。

## 2. 新内容清单（红线 12，全部不处理）

- **方块 icicle / ice_crystal**：13 个方块模型、7 个方块贴图、`ModelTemplates.ICICLE` / `ICICLE_BASE`、2 个 blockstate、4 个 item 入口。
- **物品 ice_ball、frostbite_spawn_egg**：物品模型与贴图各 4 个。
- **生物 frostbite**：`FrostbiteModel`、`BabyFrostbiteModel`、`FrostbiteRenderer`、`FrostbiteOuterLayer`；贴图 `frostbite.png`、`frostbite_baby.png`、`frostbite_outer_layer.png`。
- **语言键**：`entity.minecraft.frostbite`、`block.minecraft.icicle`、`block.minecraft.ice_crystal`、`biome.minecraft.ice_caves`、`effect.minecraft.freezing`、`item.minecraft.ice_ball`、`subtitles.entity.frostbite.*` 等。

## 3. 既有实体模型：画布无变化

- `LayerDefinitions` 只新增 frostbite 条目：`FROSTBITE`、`FROSTBITE_BABY`、`FROSTBITE_ARMOR`、`FROSTBITE_BABY_ARMOR`、`FROSTBITE_OUTER_LAYER`（`ModelLayers` 同步新增 `register("frostbite")` 等）。
- `DrownedModel.createBodyLayer(...)` 改用共享的 `HumanoidModel.createBodyLayerWithCustomLeftArmsAndLegs(...)`，实现末尾仍是 `LayerDefinition.create(mesh, 64, 64)`。
- ⇒ 没有既有实体贴图需要扩画布或改 UV；新生物贴图属于新增内容。

## 4. 贴图管线内部重构（不改变资源契约）

- 删除 8 个类：`AbstractTexture`、`CubeMapTexture`、`Dumpable`、`DynamicTexture`、`MipmappedTexture`、`ReloadableTexture`、`SimpleTexture`、`TickableTexture`。
- 新增 `TextureResources` 承载 `GpuTexture` / `GpuTextureView` / `GpuSampler`（`renderer/texture/TextureResources.java`）。
- `AtlasManager`（`resources/model/sprite/AtlasManager.java`）：`new TextureAtlas(textureManager, info.textureId)`；新增 `tick()`（对每个图集调用 `cycleAnimationFrames()`）与 `dumpAllSprites(Path)`。
- `PalettedTextureManager`：`AtlasTexture` / `OverflowTexture` 不再继承贴图基类，改用 `TextureResources`；`Slot` 记录 `TextureResources`。
- `ItemTransform.fromJson`：`Mth.clamp` → `Math.clamp`（数值范围仍是 ±5 平移、±4 缩放）。

这些都是实现层重构：资源路径、JSON 字段与图集定义都没有变化。
