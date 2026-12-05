# 粒子系统重构与 SpriteSet 契约（68.0）

> 依据 `refer/diff/67.0-68.0.patch` 的 particle 包（`patch:8283-14530`）、粒子上传 render state（`patch:15230-15320`）与 `ParticleFeatureRenderer`（`patch:20530`）。行号均为补丁原文行号。
> 官方说明见 [04.md:88-96](../../research/resource-pack-versions/04.md)；本仓库没有 25w36a/25w36b 的 JAR，资产侧未能复核。

## 1. ParticleEngine 拆成 ParticleResources

`ParticleEngine` 的 hunk 头是 `@@ -1,376 +1,42 @@`（`patch:11481`）：376 行里与资源加载、provider 注册有关的部分整体搬进新文件 `ParticleResources`（`patch:12251-12637`，382 行，`new file mode`）。

| 职责 | 67.0 位置 | 68.0 位置 |
|---|---|---|
| provider 注册 | `ParticleEngine.registerProviders`（`patch:11628` 删除） | `ParticleResources.registerProviders`（`patch:12251` 起的新文件内） |
| 粒子 JSON 清单 | `PARTICLE_LISTER = FileToIdConverter.json("particles")`（`patch:11601` 删除） | 同名字段（`patch:12359`） |
| 描述加载 | `loadParticleDescription`（`patch:11834` 删除） | `loadParticleDescription`（`patch:12571`） |
| 缺贴图告警 | `LOGGER.warn("Missing particle sprites: {}", …)`（`patch:11827` 删除） | 同一行（`patch:12564`） |
| 精灵集实现 | `MutableSpriteSet`（`patch:12109-12127`） | `MutableSpriteSet`（`patch:12610-12637`） |

加载流程没有换语义：`PARTICLE_LISTER.listMatchingResources` → `fileToId` → `new ParticleDefinition(id, loadParticleDescription(id, resource))`（旧 `patch:11782-11785`，新 `patch:12519`）。

## 2. 粒子 JSON 的读取契约没变

- **位置**：`assets/<ns>/particles/<id>.json`，由 `FileToIdConverter.json("particles")` 映射，新旧相同。
- **schema**：`ParticleDescription.fromJson(GsonHelper.parse(reader)).getTextures()`，只读 `textures` 数组，新旧相同（`patch:11834` vs `patch:12571`）。
- **未注册的 id**：只打 debug `Redundant texture list for particle: {}`，不报错，新旧相同。
- **取图公式**：`get(int i, int j)` 为 `sprites.get(i * (sprites.size() - 1) / j)`，`get(RandomSource)` 为 `sprites.get(random.nextInt(size))`，旧实现（`patch:12109-12127`）与新实现（`patch:12610-12637`）逐字相同。
- **新增接口**：`SpriteSet.first()`（`SpriteSet.java`，`patch:13678-13687`），返回列表首项。

结论：多纹理列表的动画语义、缺失贴图的回退与告警都与 67.0 一致，包内 `particles/*.json` 不需要迁移。

## 3. provider 契约

旧模型是 provider 创建粒子、粒子在构造后通过 `ParticleProvider.Sprite` 取图；新模型把 `SpriteSet` 交给 provider 构造函数：

- `DripParticle` 的各类 provider，例如 `WaterHangProvider(SpriteSet)`（`patch:9240-9260`）；
- `FireworkParticles.FlashProvider`（`patch:10201-10203`）；
- `SpriteParticleRegistration<T>.create(SpriteSet)`（旧 `patch:12124-12126`，新 `ParticleResources` 内同名接口）。

同一边界里：

- `TextureSheetParticle` 被删除（`patch:14072`），基类能力并入 `SingleQuadParticle`（`patch:13130`）；
- `MobAppearanceParticle` 被删除（`patch:11222`）；
- `Particle` 基类与 `ParticleProvider` 都要重写为按 `SpriteSet` 构造（`patch:11388`、`patch:12203`）；
- `flash` 粒子改为携带 `ColorParticleOption`（`patch:10284-10286`），对应 [04.md:96](../../research/resource-pack-versions/04.md) 的 `color` 参数。

## 4. 粒子分组与上传

新增 `ParticleGroup`（`patch:12132`）、`QuadParticleGroup`（`patch:12788`）、`NoRenderParticleGroup`（`patch:11313`）、`ElderGuardianParticleGroup`（`patch:9761`）、`ItemPickupParticleGroup`（`patch:11073`），配套 renderer 侧的 `ParticleGroupRenderState`（`patch:15230`）、`ParticlesRenderState`（`patch:15243`）、`QuadParticleRenderState`（`patch:15296`）与 `ParticleFeatureRenderer`（`patch:20530`）。

粒子不再逐个提交，而是按组批量上传；[04.md:90](../../research/resource-pack-versions/04.md) 的「视野外粒子不再渲染」就是这个提交路径上的性能变化。它不读取资源内容，与资源包无关。

## 5. 迁移结论

| 项 | 判定 |
|---|---|
| `particles/*.json` 的路径、schema、取图语义 | 无变化，不需要迁移 |
| provider／分组／上传重构 | 纯内部，不影响包 |
| `power`／`color`／`flash` 参数 | `ParticleOptions` 编解码（命令／网络／数据包），不是资源包 |

风险提示：`first()` 在 `textures` 为空数组时会失败（`rebind` 不会被调用），旧实现里空列表同样会失败，所以这不是 68.0 引入的格式变化；但诊断贴图缺失时可以把它当作线索。
