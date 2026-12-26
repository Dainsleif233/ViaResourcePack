# 着色器与渲染重构

> 依据 `refer/diff/69.0-70.0.patch` 与 `build/stage/vrp70/` 下 1.21.10 / 25w41a 两份客户端 JAR 的比对；格式号见 [README.md](README.md)。

## 1. LineWidth：uniform 块成员 → 顶点属性

### 1.1 69.0

`shaders/include/dynamictransforms.glsl`：

```glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
    float LineWidth;
};
```

`shaders/core/rendertype_lines.vsh` 通过 `#moj_import` 使用 `LineWidth` 计算屏幕方向的线宽偏移（`vec2 lineOffset = vec2(-lineScreenDirection.y, lineScreenDirection.x) * LineWidth / ScreenSize;`）。Java 侧 `DynamicTransforms.Transform` 记录含 `lineWidth` 字段，每帧写入 UBO。

### 1.2 70.0

- include 的 `DynamicTransforms` 块删掉 `float LineWidth;`。
- `rendertype_lines.vsh` 自己声明 `in float LineWidth;`。
- 新增 `debug_point.vsh`：`in float LineWidth;` 与 `gl_PointSize = LineWidth;`。
- Java 侧 `Transform` 去掉 `lineWidth`；新增 `DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH`（`Mode.LINES`）与 `POSITION_COLOR_LINE_WIDTH`（`Mode.POINTS`），并给 `VertexConsumer` 增加 `setLineWidth`。
- 启动期着色器 `gui.vsh/fsh`、`position_tex_color.vsh/fsh` 因为不能在启动期 `#moj_import`，各自内联了一份 UBO 拷贝，末尾的 `float LineWidth;` 也一并删除（它们从不使用该成员）。

### 1.3 覆写组合矩阵

| 包覆写 | 新版原版 | 结果 |
|---|---|---|
| 旧 `dynamictransforms.glsl` | 新 `rendertype_lines.vsh`（`in float LineWidth`） | 重复声明 → 编译失败 |
| 旧 `rendertype_lines.vsh`（依赖 include） | 新 include（无成员） | 未声明标识符 → 编译失败 |
| 旧 include + 旧 lines vsh | 两者都是旧 | 可编译，但引擎不再设置该 uniform，线宽恒 0 |
| 旧 `gui.vsh/fsh`、`position_tex_color.*` | 引擎 UBO 少一个成员 | 可编译；多出的未使用成员无害 |
| 作者自定义 vsh 依赖旧 include 的 `LineWidth` | 新 include | 未声明 → 编译失败 |

### 1.4 后果

`ShaderManager` 在资源重载时预编译所有静态管线，任何一个无效就清空管线缓存并抛 `RuntimeException("Failed to load required shader programs:\n" + ...)`（`b8d5db91c` 源码 :190）。`rendertype_lines` 是静态管线之一，所以上述两种覆写会让整个资源包加载失败。

### 1.5 项目落地（已实现）

1. `assets/*/shaders/include/dynamictransforms.glsl` 含 `float LineWidth;` → 删除该行（只删这一行，保留其余块成员），告警。
2. `assets/minecraft/shaders/core/rendertype_lines.vsh` 引用 `LineWidth` 且没有任何声明 → 在 `void main` 前插入 `in float LineWidth;`，告警。
3. 两条规则按 1 → 2 顺序执行；同时覆写时最终可编译。
4. 已声明（`in float LineWidth` 或自有 uniform 块内）的文件不重复插入。

风险：作者把 `LineWidth` 写进自有 uniform 块时，插入属性会重复声明；规则必须先检测。更保守的备选是删除旧 `rendertype_lines.vsh` 覆写并按红线 13 告警。

- 实现：[Shader70Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader70Upgrades.java)；只处理原版命名空间，已声明不插入，注释不算引用；测试见 [ModernFormat70UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat70UpgradeTest.java) 的 8 个着色器用例。

## 2. 云片元 alpha

`shaders/core/rendertype_clouds.vsh` 各面颜色 alpha 由 0.8 改为 1.0。作者覆写旧版会保留 0.8，云略透明；属 B 类视觉差异，不阻断加载，不迁移。

## 3. 其余渲染重构

### 3.1 方块模型旋转：数学等价

`BlockElementRotation` 新增缓存的 `transform` 矩阵（`rotation(...).scale(...)`），`FaceBakery` 改为一次 `matrix.transformPosition`；旧实现是先旋转再乘缩放向量。

- 缩放向量只在垂直于旋转轴的平面内各向同性（`h`），沿轴方向为 1，因此它与绕该轴的任意旋转可交换 ⇒ `R·S = S·R`，新旧结果相同。
- `BlockElementRotation` 的 JSON 字段（`origin`、`axis`、`angle`、`rescale`）不变，作者模型无需迁移。

### 3.2 纹理与图集管线

- `MipmapGenerator`、`TextureSetup`/`GpuSampler`、`TextureAtlas`（sampler 改为 `getClampToEdge(NEAREST)`）、`FontTexture`、`AtlasManager`、`ReloadableTexture`：内部 GPU 实现调整，输入仍是 PNG + 边车。
- `SpriteResourceLoader` 现在也读取 `TextureMetadataSection`（用于 `darkened_cutout_mipmap`），解析失败仍然是记录错误而不是抛出。
- `CubeMapTexture`、`OverlayTexture`、`DynamicTexture`：内部签名调整。

### 3.3 其他

- `Variant` 改用 `OctahedralGroup.fromXYAngles`；blockstate 变体的 JSON schema 不变。
- `Options`/`GraphicsPreset` 重构，删除 `GraphicsStatus`；`ResettableOptionWidget` 是新控件。
- 命中框调试渲染改为 gizmo（新增 `DrawableGizmoPrimitives`、删除 `HitboxesRenderState` 等）。
- `HumanoidModel`、`AnimationUtils`、`LayerDefinitions`、`SimpleEquipmentLayer` 等为新实体（nautilus）与装备层扩展；`equipment/*.json` 只新增层。

## 4. 项目现状

70.0 分支依次执行天体迁移、`Gui70Upgrades` 与 `Shader70Upgrades`；格式 70 的测试见 `ModernFormat70UpgradeTest`（13 用例）。
