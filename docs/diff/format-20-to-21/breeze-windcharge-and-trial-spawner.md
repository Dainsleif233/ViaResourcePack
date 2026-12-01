# Format 20 → 21：旋风人、风弹、试炼刷怪笼与着色器/粒子增量

本文档对照 [`refer/diff/20-21.patch`](../../../refer/diff/20-21.patch) 梳理 23w45a 引入的全部 1.21 实验性实体、方块实体、粒子与渲染管线新增内容（共 28 个新增/修改类文件），并核对本地 `1.20.2` 与 `1.20.3` 客户端 JAR 的资源增量情况。

---

## 1. 旋风人（`Breeze`）与风弹（`WindCharge`）模型与渲染器

| 类与补丁位置 | 变更性质 | 核心内容与资产读取点 |
| :--- | :--- | :--- |
| `BreezeAnimation.java` (`L12-258`) | 新增（242 行） | 定义 `SHOOT`（`1.125F`）、`JUMP`（`1.125F`）、`SLIDE`（`1.0F`）三组关键帧动画，作用于 `head` / `body` / `rods` / `wind_body` / `wind_bottom` / `wind_mid` / `wind_top` |
| `BreezeModel.java` (`L444-609`) | 新增 | 继承 `HierarchicalModel<Breeze>`（`RenderType::entityTranslucent`），提供 `createBodyLayer()`（`32×32`）、`createEyesLayer()`（`32×32`）、`createWindBodyLayer()`（`128×128`）三套贴图坐标系定义，在 `setupAnim` 驱动旋转与三段动画 |
| `WindChargeModel.java` (`L610-674`) | 新增 | 继承 `HierarchicalModel<WindCharge>`，包含 `bone / projectile / wind (+cube_r1, cube_r2) / wind_charge`，`64×64` UV 布局 |
| `PartNames.java` (`L733-746`) | 修改 | 新增 `WIND_BODY`、`WIND_TOP`、`WIND_MID`、`WIND_BOTTOM`、`RODS` 5 个骨骼常量 |
| `ModelLayers.java` (`L712-732`) | 修改 | 新增 `BREEZE`、`BREEZE_WIND`（`"wind"`）、`BREEZE_EYES`（`"eyes"`）、`WIND_CHARGE` 4 个图层位置 |
| `LayerDefinitions.java` (`L675-711`) | 修改 | 为上述 4 个图层注册对应的 `LayerDefinition` |
| `BreezeRenderer.java` (`L1586-1614`) | 新增 | 读取 `textures/entity/breeze/breeze.png` 与 `textures/entity/breeze/breeze_wind.png`，挂载 `BreezeWindLayer` 与 `BreezeEyesLayer` |
| `BreezeEyesLayer.java` (`L1677-1717`) | 新增 | 使用 `ModelLayers.BREEZE_EYES` 与 `RenderType.breezeEyes(TEXTURE_LOCATION)` 绘制眼睛自发光层 |
| `BreezeWindLayer.java` (`L1718-1777`) | 新增 | 使用 `ModelLayers.BREEZE_WIND` 与 `RenderType.breezeWind(...)`（UV 横向滚动 `m * 0.02F`），分段单独渲染下/中/上三段风环 |
| `WindChargeRenderer.java` (`L1634-1676`) | 新增 | 读取 `textures/entity/projectiles/wind_charge.png`，以 `RenderType.breezeWind(..., xOffset % 1.0F, 0.0F)`、`alpha = 0.5F` 渲染风弹 |
| `EntityRenderers.java` (`L1615-1633`) | 修改 | 注册 `EntityType.BREEZE` 与 `EntityType.WIND_CHARGE` 渲染器 |
| `BreezeDebugRenderer.java` (`L1463-1558`) & `DebugRenderer.java` (`L1559-1585`) | 新增 / 修改 | 新增 `breezeDebugRenderer` 绘制攻击目标连线、三层半径参考圆（4/8/20）与跳跃目标方框 |

---

## 2. 着色器、渲染状态与通用漩涡层重构

- **`GameRenderer.java`**（`L1167-1203`）：
  - 新增静态字段 `rendertypeBreezeWindShader` 与 getter `getRendertypeBreezeWindShader()`；
  - 在 `reloadShaders` 中加载核心着色器 **`"rendertype_breeze_wind"`**（顶点格式 `DefaultVertexFormat.NEW_ENTITY`）。
- **`RenderStateShard.java`**（`L1275-1287`）：
  - 新增 `RENDERTYPE_BREEZE_WIND_SHADER = new RenderStateShard.ShaderStateShard(GameRenderer::getRendertypeBreezeWindShader)`。
- **`RenderType.java`**（`L1288-1345`）：
  - 内部 `EYES` 缓存从 `Function<ResourceLocation, RenderType>` 泛化为 `BiFunction<ResourceLocation, TransparencyStateShard, RenderType>`；外部 `RenderType.eyes(ResourceLocation)` 仍传 `ADDITIVE_TRANSPARENCY`，调用语义与外观不变；
  - 新增 `breezeEyes(ResourceLocation)`（复用 `ENTITY_TRANSLUCENT_EMISSIVE`）与 `breezeWind(ResourceLocation, float, float)`（绑定 `RENDERTYPE_BREEZE_WIND_SHADER`、`OffsetTexturingStateShard`、`TRANSLUCENT_TRANSPARENCY`、`NO_CULL`、`LIGHTMAP`、`NO_OVERLAY`）。

---

## 3. 试炼刷怪笼（`TrialSpawner`）与客户端事件/粒子

- **方块实体与渲染器**：
  - `ItemBlockRenderTypes.java`（`L1204-1214`）：`Blocks.TRIAL_SPAWNER` 登记到 `RenderType.cutout()`（与 `SPAWNER` 相同）；
  - `SpawnerRenderer.java`（`L1356-1424`）：将刷怪笼内旋转实体的渲染逻辑抽为公共静态方法 `renderEntityInSpawner(...)`（`BaseSpawner.getOrCreateDisplayEntity` 同步调整签名）；
  - `TrialSpawnerRenderer.java`（`L1425-1462`，新增）与 `BlockEntityRenderers.java`（`L1346-1355`）：注册 `BlockEntityType.TRIAL_SPAWNER` 渲染器并复用 `SpawnerRenderer.renderEntityInSpawner`；
  - `LevelRenderer.java`（`L1215-1274`）：`levelEvent` 新增 5 个世界事件：
    - `3010`：方块表面生成 `ParticleTypes.GUST_DUST`；
    - `3011`：`TrialSpawner.addSpawnParticles`；
    - `3012`：播放 `SoundEvents.TRIAL_SPAWNER_SPAWN_MOB` + 生成粒子；
    - `3013`：播放 `SoundEvents.TRIAL_SPAWNER_DETECT_PLAYER` + 探测粒子；
    - `3014`：播放 `SoundEvents.TRIAL_SPAWNER_EJECT_ITEM` + 喷出物品粒子。
- **粒子系统与声音/网络**：
  - `GustDustParticle.java`（`L807-882`，新增）：半透明水平扩散粒子，颜色从 `(0.5, 0.5, 0.5)` 线性插值到 `(1.0, 1.0, 1.0)`；
  - `GustParticle.java`（`L883-932`，新增）：`PARTICLE_SHEET_LIT` 全亮帧序列粒子；
  - `GustSeedParticle.java`（`L933-969`，新增）：7 tick 内持续生成 `ParticleTypes.GUST` 的无渲染种子粒子；
  - `HugeExplosionSeedParticle.java`（`L970-1000`，修改）：删去冗余私有 `life`/`lifeTime`，统一使用父类 `age` 与 `this.lifetime = 8`；
  - `SingleQuadParticle.java`（`L1030-1093`，修改）：抽取 `FacingCameraMode`（`LOOKAT_XYZ` / `LOOKAT_Y`）与可复用 `rotation` 四元数，保持既有粒子默认 `LOOKAT_XYZ` 行为；
  - `TrialSpawnerDetectionParticle.java`（`L1094-1166`，新增）：`PARTICLE_SHEET_OPAQUE` 粒子，覆写 `getFacingCameraMode()` 返回 `LOOKAT_Y`（仅绕 Y 轴朝向相机）；
  - `ParticleEngine.java`（`L1001-1029`，修改）：注册 `GUST`、`GUST_EMITTER`、`GUST_DUST`、`TRIAL_SPAWNER_DETECTION` 4 个新粒子提供器；
  - `ClientLevel.java`（`L747-761`，修改）：新增 `playLocalSound(Entity, SoundEvent, SoundSource, float, float)` 绑定 `EntityBoundSoundInstance`；
  - `ClientPacketListener.java`（`L762-794`，修改）：`handleExplosion` 透传 `ClientboundExplodePacket` 新增的 `blockInteraction`、`smallExplosionParticles`、`largeExplosionParticles`、`explosionSound`（使风弹爆炸可用专用粒子与声音），`handleCustomPayload` 新增 `BreezeDebugPayload` 分支。

---

## 4. 本地 `1.20.2` vs `1.20.3` JAR 新增资产核对

在本地客户端 JAR 中比对 `breeze` / `wind_charge` / `gust` / `trial_spawner` 资产，确认以下 **38** 个文件/条目在 `1.20.2` 完全不存在、均于本特性加入，属于红线 12 A 类纯增量：

- `blockstates/trial_spawner.json`，`models/block/trial_spawner*.json`（3 个），`models/item/{trial_spawner,breeze_spawn_egg}.json`（2 个）；
- `particles/{gust,gust_dust,trial_spawner_detection}.json`（3 个）；
- `shaders/core/rendertype_breeze_wind.{fsh,json,vsh}`（3 个）；
- `textures/block/trial_spawner_*.png`（6 张）、`textures/entity/breeze/{breeze,breeze_wind}.png`（2 张）、`textures/entity/projectiles/wind_charge.png`（1 张）；
- `textures/particle/gust_{0..11}.png`（12 张）、`textures/particle/trial_spawner_detection_{0..4}.png`（5 张）。

**结论**：所有新增资产与既有资源包均无路径碰撞或重命名关系，按红线 12 无需做任何迁移或补齐。
