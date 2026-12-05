# position 拆分：天空与星星改用独立程序

## 1 变更前后的着色器源码

### 1.1 25w16a 的 `position.vsh / position.fsh`

```glsl
// position.vsh
in vec3 Position;
out float vertexDistance;
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
#ifdef FOG_IS_SKY
    vertexDistance = fog_distance(Position, FOG_SHAPE_CYLINDER);
#else
    vertexDistance = fog_distance(Position, FogShape);
#endif
}

// position.fsh
in float vertexDistance;
out vec4 fragColor;
void main() {
#ifdef FOG_IS_SKY
    float fogStart = 0.0;
    float fogEnd = FogSkyEnd;
#else
    float fogStart = FogStart;
    float fogEnd = FogEnd;
#endif
    fragColor = linear_fog(ColorModulator, vertexDistance, fogStart, fogEnd, FogColor);
}
```

### 1.2 25w17a 的 `position.vsh / position.fsh`

```glsl
// position.vsh
in vec3 Position;
out float vertexDistance;
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexDistance = fog_distance(Position, FogShape);
}

// position.fsh
in float vertexDistance;
out vec4 fragColor;
void main() {
    fragColor = linear_fog(ColorModulator, vertexDistance, FogStart, FogEnd, FogColor);
}
```

### 1.3 25w17a 新增的 `sky` 与 `stars`

```glsl
// sky.vsh
in vec3 Position;
out float vertexDistance;
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexDistance = fog_distance(Position, FOG_SHAPE_CYLINDER);
}
// sky.fsh
in float vertexDistance;
out vec4 fragColor;
void main() {
    fragColor = linear_fog(ColorModulator, vertexDistance, 0.0, FogSkyEnd, FogColor);
}
// stars.vsh
in vec3 Position;
void main() { gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0); }
// stars.fsh
out vec4 fragColor;
void main() { fragColor = ColorModulator; }
```

即：旧 `position` 的 sky 分支原样搬到 `sky`；`stars` 是新的无雾程序。

## 2 管线侧变更（补丁 :2905-2930 附近）

```java
// SKY
- .withVertexShader("core/position")
- .withFragmentShader("core/position")
- .withShaderDefine("FOG_IS_SKY")
+ .withVertexShader("core/sky")
+ .withFragmentShader("core/sky")

// STARS
- RenderPipeline.builder(MATRICES_FOG_SNIPPET)
+ RenderPipeline.builder(MATRICES_PROJECTION_SNIPPET)
- .withVertexShader("core/position")
- .withFragmentShader("core/position")
+ .withVertexShader("core/stars")
+ .withFragmentShader("core/stars")
```

## 3 消费者清单（javap 实测）

| 版本 | `core/position` 的引用 | `core/sky` | `core/stars` |
|---|---|---|---|
| 25w16a | `gub.class`（RenderPipelines） | 无 | 无 |
| 25w17a | `guq.class`（RenderPipelines），偏移 3064，属于 `pipeline/dragon_rays_depth` | `guq.class`，属于 `pipeline/sky` | `guq.class`，属于 `pipeline/stars` |

结论：`position` 仍有消费者（龙息/末地射线深度），不是死程序。

## 4 旧覆写在 58 上的行为

- 57 风格的 `position.vsh/fsh` 覆写仍能编译：`FOG_IS_SKY` 由 Java 管线 define，58 不再设置它，`#ifdef` 永远为假，走 `#else` 分支。
- `FogSkyEnd` 仍由 `shaders/include/fog.glsl` 声明（两版逐字节相同），所以即使作者在 `#ifdef` 分支里引用它也不会编译失败。
- 但天空/星星已不再使用 `position`，作者对天空的定制静默失效；`position` 剩下的消费者 `dragon_rays_depth` 关闭了颜色写入，雾基本无意义。
- 不会导致资源包加载失败。

## 5 判定与可迁移性

| 项 | 类别 | 判定 |
|---|---|---|
| `sky/stars` 新程序 | 增 | 红线 12 不创建 |
| `position` 覆写里的 `FOG_IS_SKY` 分支 | 改 | 不能自动拆分：把分支写到 `sky.vsh/fsh` 等于新建原版程序文件；且作者文件可能同时含非天空逻辑 |

处置（已实现）：保留 `position.vsh/fsh`（仍有消费者且可编译）；内容含 `FOG_IS_SKY` 时把它复制成 `sky.<stage>` 并在 `#version` 后插入 `#define FOG_IS_SKY`，让作者的天空分支继续成立；不含该分支时只告警。`stars` 不迁移：新管线不绑定雾 uniform，照搬会得到 0 值雾把星星涂黑。已有 `sky.<stage>` 时不覆盖。
