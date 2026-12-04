# 着色器、渲染与装备层

> 覆盖 `PostPass`、`CompiledShaderProgram`、`GameRenderer`、`RenderType`、`EquipmentLayerRenderer`、`HumanoidArmorLayer`、`HorseArmorLayer`、`LlamaDecorLayer`、`WolfArmorLayer`、`WingsLayer`、`ItemProperties`、`DustParticle`。结论：**shaders 目录零增删改，无 JSON schema 变化**。

## 1. uniform 配置缓存

`CompiledShaderProgram` 新增字段 `Map<String, Uniform> uniformConfigs` 与访问器 `getUniformConfig(String)`，在解析 shader JSON 的 uniform 时把原始配置一并保存。

`parseUniformNode` 被大幅简化：旧实现手工把 `values` 展开到 `float[16]`（当 `count > 1` 但只给了一个值时复制该值），按类型选择 `setSafe(int...)` / `setSafe(float...)` / `set(float[])`；新实现只计算类型偏移并调用 `Uniform.setFromConfig`：

```java
int k = j > 1 && j <= 4 && i < 8 ? j - 1 : 0;
com.mojang.blaze3d.shaders.Uniform uniform2 = new com.mojang.blaze3d.shaders.Uniform(uniform.name(), i + k, j);
uniform2.setFromConfig(uniform);
```

**资源语义**：uniform 节点的 JSON 字段（`name`、`type`、`count`、`values`）没有变化，旧包的 `shaders/core/*.json` 仍按同一 schema 解析。

## 2. 后处理 pass 之后恢复默认值

`PostPass` 删除按 `values().size()` 分支的 `storeUniform`，改为 `uniform2.setFromConfig(uniform.values(), uniform.values().size())`；并在每个 pass 结束时调用新增的：

```java
private void restoreDefaultUniforms() {
   for (Uniform uniform : this.uniforms) {
      com.mojang.blaze3d.shaders.Uniform uniform2 = this.shader.getUniform(uniform.name());
      ShaderProgramConfig.Uniform uniform3 = this.shader.getUniformConfig(uniform.name());
      if (uniform2 != null && uniform3 != null && !uniform.values().equals(uniform3.values())) {
         uniform2.setFromConfig(uniform3);
      }
   }
}
```

旧行为下 pass 覆盖的 uniform 值会残留到下一个 pass；新行为在每个 pass 结束后把「被覆盖且与 shader 配置不同」的 uniform 恢复为配置值。这是运行期状态管理，**不涉及 `shaders/post/*.json` 的字段或路径**。

## 3. 投影与渲染目标

| 文件 | 变化 |
|---|---|
| `GameRenderer` | GUI 正交投影仍是 `setOrtho(0, w, h, 0, 1000, 21000)`，modelview 平移从 `-11000` 改为 `-10000`，并在 `GuiGraphics` 的 pose 上再 `translate(0, 0, -1000)` |
| `RenderType` | `armorEntityGlint` 去掉 `setOutputState(ITEM_ENTITY_TARGET)` |

两者都不改变资源包定义。

## 4. 装备层渲染

`EquipmentLayerRenderer.renderLayers` 删除了 `Function<ResourceLocation, RenderType>` 参数，内部固定使用 `RenderType.armorCutoutNoCull(resourceLocation3)`。五个调用方同步简化：

| 调用方 | 原来的 RenderType |
|---|---|
| `HumanoidArmorLayer` | `armorCutoutNoCull` |
| `WingsLayer` | `armorCutoutNoCull` |
| `HorseArmorLayer` | `entityCutoutNoCull` |
| `LlamaDecorLayer` | `entityCutoutNoCull` |
| `WolfArmorLayer` | `entityCutoutNoCull` |

**语义**：马、羊驼、狼装备的渲染类型被统一为 armor cutout，属渲染行为变化；装备贴图路径、图层目录（`textures/entity/equipment/**`）与 `models/equipment/*.json` 都未变化。

## 5. 物品谓词与粒子

- `ItemProperties`：`filled` 谓词原本只注册给 `Items.BUNDLE`，现在遍历 `BundleItem.getAllBundleItemColors()` 为每种颜色注册。**谓词键名仍是 `filled`**，物品模型 JSON 里的 `predicate` 写法不变。
- `DustParticle`：`dustParticleOptions.getColor()` 返回类型变为 `org.joml.Vector3f`，读取 `x()`/`y()`/`z()`；粒子定义与贴图不变。

## 6. 资源包侧结论

本组没有任何资源路径、字段或 schema 变化；`shaders/` 在 24w40a 与 1.21.2-pre1 之间逐文件相同。旧资源包无需迁移。
