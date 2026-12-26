# 着色器程序重组：三套程序消失，物品渲染拆出 core/item

79.0 → 80.0 唯一需要迁移的资源变化。结论：旧阶段文件在 80.0 已无程序入口（删）；`item_entity_translucent_cull` 的阶段与新的 `core/item` 契约基本兼容（挪）；覆写的 `entity.fsh` 缺少 `DISSOLVE` 分支（改）；`block.vsh` 不需要动。

## 1. 程序与管线对应

| 79.0 程序 | 79.0 管线常量 | 80.0 程序 | 80.0 管线常量 |
| --- | --- | --- | --- |
| `core/rendertype_item_entity_translucent_cull` | `ITEM_ENTITY_TRANSLUCENT_CULL` | `core/item`（物品） | `ITEM_SNIPPET` → `ITEM_CUTOUT` / `ITEM_TRANSLUCENT` |
| 同上 | 同上 | `core/entity`（实体物品） | `ENTITY_TRANSLUCENT_CULL` |
| `core/rendertype_entity_alpha` | `ENTITY_ALPHA`、`DRAGON_EXPLOSION_ALPHA` | `core/entity` + `DISSOLVE` 宏 | `ENTITY_CUTOUT_DISSOLVE` |
| `core/rendertype_entity_decal` | `ENTITY_DECAL` | `core/entity` + `DISSOLVE` 宏 | `ENTITY_CUTOUT_DISSOLVE` |

补丁锚点：[refer/diff/79.0-80.0.patch](../../../refer/diff/79.0-80.0.patch) 的 `RenderPipelines` :6085-6090（`ITEM_SNIPPET`）、:6124-6135（`ENTITY_CUTOUT_DISSOLVE`，含 `DISSOLVE` 宏与 `DissolveMaskSampler`）、:6184-6186（删 `entity_decal` 管线）、:6206-6210（删 `ITEM_ENTITY_TRANSLUCENT_CULL`）、:6213-6220（新增 `ITEM_CUTOUT`/`ITEM_TRANSLUCENT`）、:6232-6233（删 `entity_alpha`/`DRAGON_EXPLOSION_ALPHA`）；`RenderTypes` :7205-7218（`ENTITY_CUTOUT_DISSOLVE`）、:7219-7230（`ENTITY_TRANSLUCENT_CULL_ITEM_TARGET`）、:7234/:7245（物品）、:7287/:7313（删 `entity_decal`/`entity_alpha`）；末影龙 `DYING_RENDER_TYPE` 改为 `entityCutoutDissolve(DRAGON_LOCATION, DRAGON_EXPLODING_LOCATION)` :6743-6763。

## 2. GLSL 证据

### 2.1 core/item（80.0 新增）

`core/item.vsh` 与旧的 `rendertype_item_entity_translucent_cull.vsh` 除了删掉两行输出外逐字相同：

```glsl
out vec4 vertexColor;
out vec2 texCoord0;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);

    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color) * texture(Sampler2, UV2 / 16);

    texCoord0 = UV0;
}
```

`core/item.fsh`：

```glsl
void main() {
    vec4 color = texture(Sampler0, texCoord0);
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
#endif

    color *= vertexColor * ColorModulator;
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
```

### 2.2 旧物品阶段 → core/item 的语义差异

旧 `rendertype_item_entity_translucent_cull.fsh` 的 `main`：

```glsl
void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
```

两点差异：①裁切阈值从硬编码 `0.1` 变成管线宏 `ALPHA_CUTOUT`（`ITEM_CUTOUT` 传 0.1，`ITEM_TRANSLUCENT` 不定义）；②裁切判断从「乘完 `vertexColor * ColorModulator` 后的 alpha」提前到「纹理原始 alpha」。对不透明物品没有区别；对半透明物品，新逻辑只会保留更多像素（阈值作用在原始 alpha 上），不会误删。

旧 `.vsh` 还多声明并赋值 `out vec2 texCoord1;`/`texCoord2;`，旧 `.fsh` 声明 `in vec2 texCoord1;`（`main` 里没有使用）。

### 2.3 core/entity.fsh 的 DISSOLVE

79.0 的 `main` 片段：

```glsl
#ifdef PER_FACE_LIGHTING
    color *= (gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack) * ColorModulator;
#else
    color *= vertexColor * ColorModulator;
#endif
```

80.0 改为：

```glsl
#ifdef PER_FACE_LIGHTING
    vec4 faceVertexColor = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
#else
    vec4 faceVertexColor = vertexColor;
#endif

#ifdef DISSOLVE
    if (faceVertexColor.a < texture(DissolveMaskSampler, texCoord0).a) {
        discard;
    }
    // The dissolve effect entirely replaces translucency
    faceVertexColor.a = 1.0;
#endif

    color *= faceVertexColor * ColorModulator;
```

文件头同时新增：

```glsl
#ifdef DISSOLVE
uniform sampler2D DissolveMaskSampler;
#endif
```

旧包覆写的 `entity.fsh` 没有这段，所以在 `ENTITY_CUTOUT_DISSOLVE` 管线下 `DISSOLVE` 宏被定义而无法生效：末影龙死亡时不会溶解，且因为 `faceVertexColor.a` 不被强制为 1，半透明像素还会保留。这是「改」而不是「删」的理由：作者的自定义光照/雾仍然可用，只缺溶解分支。

### 2.4 为什么 entity_alpha / entity_decal 不能机械移植

| 旧程序 | 关键逻辑 | 与 DISSOLVE 的差异 |
| --- | --- | --- |
| `rendertype_entity_alpha` | `if (color.a < vertexColor.a) discard; fragColor = color;`（无雾、无 `ColorModulator`） | 裁切依据是顶点 alpha，不是遮罩纹理；且不写 `fragColor` 的雾与光照 |
| `rendertype_entity_decal` | `overlayColor = texelFetch(Sampler1, UV1, 0)`、`if (color.a < 0.1) discard;`、overlay mix、`*= vertexColor * ColorModulator`、`apply_fog` | overlay 采样与混合在 80.0 的 `core/entity` 里是 `NO_OVERLAY`/`overlayColor` 的另一条路径，无法一一对应 |

两套都是程序级效果，80.0 没有给它们单独的后继程序；把文件改名成 `core/entity` 会与作者自己的 `entity.fsh` 冲突，且逻辑不等价。按红线 13「无法迁移就删」。

### 2.5 core/block.vsh

79.0 的 `block.vsh` 自带：

```glsl
vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}
```

80.0 删掉它并加 `#moj_import <minecraft:smooth_lighting.glsl>`。`smooth_lighting.glsl` 在 79.0 就已经存在、包含同名同实现的函数，且 `particle.vsh`/`terrain.vsh` 已引用它。旧包覆写的 `block.vsh` 自带定义，不 import 也能编译，**不需要迁移**。

## 3. 逐文件迁移判定

| 包内文件 | 判定 | 理由 |
| --- | --- | --- |
| `core/rendertype_entity_alpha.{vsh,fsh}` | **删** + 告警 | 80.0 没有任何管线引用；留着只会误导，删掉回退原版 |
| `core/rendertype_entity_decal.{vsh,fsh}` | **删** + 告警 | 同上 |
| `core/rendertype_item_entity_translucent_cull.vsh` | **挪** 到 `core/item.vsh` | 与新的物品顶点契约兼容（多余的 `texCoord1/2` 输出不影响链接） |
| `core/rendertype_item_entity_translucent_cull.fsh` | **挪** 到 `core/item.fsh`，但必须先删 `in vec2 texCoord1;` | 新的 `core/item.vsh` 不再输出 `texCoord1`，保留声明会链接失败；`main` 未使用它 |
| 目标 `core/item.*` 已存在 | **删旧** | 作者已提前适配（红线 13「挪」） |
| `core/entity.fsh`（覆写，含 79.0 原版片段） | **改**：替换为 `faceVertexColor` + `DISSOLVE` 块并补 uniform | 契约新增宏分支，不改则溶解失效 |
| `core/entity.fsh`（覆写，已是自定义逻辑） | 告警保留 | 无法精确匹配，不能猜测作者意图 |
| `core/block.vsh` | **不动** | 自带 lightmap 函数，仍可编译 |
| 自定义命名空间 | 不动 | 红线 13 |

## 4. 实现

`core/src/main/java/top/syshub/viarp/convert/modern/Shader80Upgrades.java`（包私有 final class），在 `ModernPackUpgrades` 的 `case 80.0` 调用 `Shader80Upgrades.apply(workspace)`：

1. `deleteRetiredStages`：对 `core/rendertype_entity_alpha`、`core/rendertype_entity_decal` 的 `.vsh`/`.fsh` 逐文件 `deleteFile` + `warnFormat(80, file, ...)`，文案点名后继 `core/entity` 的 `DISSOLVE` 契约。
2. `moveItemProgram`：
   - 两个源文件都存在：目标 `core/item.{vsh,fsh}` 都不存在时 `moveFiles`；目标任一存在则删对应源文件并告警。
   - 只有 `.vsh`：可直接挪（多余输出无影响）。
   - 只有 `.fsh`：若 `texCoord1` 只出现一次且是 `in vec2 texCoord1;` 声明，删该行后 `writeNewText` 落位；否则删并告警。
3. `injectDissolve`：读 `core/entity.fsh`，已含 `#ifdef DISSOLVE` 视为已适配；否则要求 `uniform sampler2D Sampler0;` 与 79.0 原版片段各恰好出现一次，精确替换为 80.0 的块并插入 uniform；不匹配则告警保留。
4. 所有读写都限制在 `assets/minecraft/shaders/core/`（精确路径比对），自定义命名空间不读不改不告警。
5. 成功迁移不告警（红线 15）；只有删文件、目标冲突、`.fsh` 无法链接或片段不匹配时告警。

## 5. 测试

`core/src/test/java/top/syshub/viarp/convert/ModernFormat80UpgradeTest` 9 个用例：

1. 6 个死阶段被删并各发一条告警。
2. 旧物品阶段对整体挪到 `core/item.{vsh,fsh}`（`.fsh` 的未使用 `texCoord1` 声明被删）。
3. `core/item.vsh`/`.fsh` 已存在时只删旧。
4. 只有 `.fsh` 时删声明后落位。
5. `.fsh` 在别处使用 `texCoord1` 时删除并告警。
6. 原版 `entity.fsh` 覆写被改写出 `DISSOLVE` 块与 uniform，且无告警。
7. 已自定义的 `entity.fsh` 只告警、内容不变。
8. 自定义命名空间下的同名文件不被读取或修改。
9. 没有着色器覆写的包不产生任何告警。
