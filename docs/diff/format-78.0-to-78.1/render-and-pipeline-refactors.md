# 渲染管线与实体 feature 重构

本文件记录 `refer/diff/78.0-78.1.patch` 中与资源包格式无关的 Java 改动。

## 1. 实体 feature 渲染拆成两遍

- 每个 feature renderer 的 `render(...)` 拆成 `renderSolid(...)` 与 `renderTranslucent(...)`：`ModelFeatureRenderer`、`ModelPartFeatureRenderer`、`ItemFeatureRenderer`、`BlockFeatureRenderer`、`CustomFeatureRenderer`、`FlameFeatureRenderer`、`ParticleFeatureRenderer`、`ShadowFeatureRenderer`、`NameTagFeatureRenderer`、`TextFeatureRenderer`、`LeashFeatureRenderer`。
- `FeatureRenderDispatcher` 的 `renderAllFeatures()` 改为 `renderSolidFeatures()` + `renderTranslucentFeatures()` + `clearSubmitNodes()` 的顺序组合；两遍各自遍历 `submitNodeStorage`。
- 这是渲染顺序与缓冲区管理的重构，不改变任何资源文件的路径、字段或格式。

## 2. 粒子渲染状态与目标

- `SubmitNodeCollector.ParticleGroupRenderer` 接口：`prepare(ParticleBufferCache)` → `prepare(ParticleBufferCache, boolean translucent)`，新增 `isEmpty()`，`render(...)` 去掉 `boolean isTranslucent` 参数。
- `QuadParticleRenderState`：实现 `isEmpty()`（`particleCount == 0`），`prepare` 在空状态直接返回 null，并按 translucent 参数分组准备缓冲。
- `LevelRenderer`：粒子提取从渲染阶段挪到提取阶段（`minecraft.particleEngine.extract(...)`，profiler `particles`），删除 `addParticlesPass`；粒子目标纳入 `targets.particles` 的读写追踪；`itemEntityTarget.copyDepthFrom(...)` 被删除；`terrain` 剖析段改名为 `solidTerrain`。

## 3. `RenderType` 与 `RenderPipelines`

- `RenderType` 新增 `hasBlending()`（`state.pipeline.getBlendFunction().isPresent()`）。
- `RenderPipelines` 的 `pipeline/water_mask` 增加 `.withBlend(BlendFunction.TRANSLUCENT)`。这是原版渲染管线的混合设置，资源包无法也无需改写。

## 4. 末地闪光与时钟

- `EndFlashState.tick/calculateFlashParameters/calculateIntensity` 的参数与局部变量 `gameTime` 改名为 `clockTime`，逻辑不变。
- `ClientLevel` 从 `getGameTime()` 改为 `getDefaultClockTime()` 传入。这是时钟来源的调整，不涉及资源。

## 5. 数据生成器

- `data/Main.java`（+2/−1）是数据生成入口的小改动，不影响资源包格式。

## 6. 与资源包格式的关系

以上改动没有一处触及资源加载、JSON Schema、图集、字体或着色器程序；全补丁 0 处 `Codec` 字段变更。因此本节点没有迁移点。
