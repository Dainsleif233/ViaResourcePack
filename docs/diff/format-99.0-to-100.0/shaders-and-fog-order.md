# 着色器：雾计算移到 OIT 累积之前

## 1. 事实

- 9 个文件发生变化（客户端 JAR 差分，26.4-snapshot-2 → 26.4-snapshot-3），全部是 `assets/minecraft/shaders/core/*.fsh`：`block.fsh`、`entity.fsh`、`item.fsh`、`particle.fsh`、`rendertype_beacon_beam.fsh`、`rendertype_crumbling.fsh`、`rendertype_entity_shadow.fsh`、`rendertype_lines.fsh`、`text.fsh`。
- 没有 `.vsh`、`include/*.glsl` 或着色器 JSON 变化；`fog.glsl`、`oit.glsl`、`oit_sample.glsl` 都不在变化列表里。

## 2. 统一改写

以 `block.fsh` 为例，旧版：

```glsl
vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
}
```

新版：

```glsl
vec4 calculateFinalColor(vec4 color) {
    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);

    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    return color;
}
```

差异归纳：

1. **雾先算、OIT 累积后算**（旧版是累积后再上雾）。
2. **OIT 分支不再把雾色的 rgb 预乘 `color.a`**，两种情况统一传 `FogColor`。
3. 局部变量 `fogColor` 被删除。
- `rendertype_beacon_beam.fsh` 的 `float fragmentDistance = 1.0 / gl_FragCoord.w;` 也一起前移（仍同时作球面/柱面距离）。
- `text.fsh` 的改动在 `#if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)` 分支内。

## 3. 契约检查

- `apply_fog(...)` 的参数表（颜色、球面/柱面距离、四个雾距离、雾色）未变。
- `FogColor` uniform 仍然存在（来自 `dynamictransforms.glsl`）。
- `sampleColorForAccumulation` 仍然定义在 `include/oit_sample.glsl`。

⇒ 旧包对这几个 `.fsh` 的覆写仍然可以编译、链接并运行，只是雾与 OIT 的合成顺序保持旧行为。

## 4. 迁移判定

**不迁移。** 这不是资源包契约变化：没有宏、uniform 或函数签名被删改，旧覆写是作者有意保留的整段渲染逻辑。按红线 13「改」，只有在无法改（会加载失败）时才删除；这里既不失败也不需改。记录在案即可。
