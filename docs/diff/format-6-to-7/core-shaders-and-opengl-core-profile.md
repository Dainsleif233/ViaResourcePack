# Core Shaders 核心着色器体系与 OpenGL 3.2 跃升

> 依据源码补丁：[1.16.5@mojmap..1.17@mojmap.patch](../../../refer/diff/1.16.5@mojmap..1.17@mojmap.patch)（核心类：`ShaderInstance.java`、`GameRenderer.java`、`Program.java`、`RenderType.java`）。

Minecraft 1.17 在图形渲染管线技术史上实现了最关键的跨越——**正式将最低运行基准提升至 OpenGL 3.2 Core Profile**，并引入了面向资源包完全开放的 **Core Shaders（核心着色器）**体系。这是自 1.0 以来，原版第一次将顶点和片段的光栅化着色逻辑完全交给可插拔的着色器程序接管。

---

## 一、OpenGL 3.2 Core Profile 硬件基准

在 1.16.5 及以前，Minecraft 依然依赖老旧的固定功能管线与部分兼容模式特性（OpenGL 2.1 / Compatibility Profile）。这限制了现代图形驱动的优化空间，并导致各种老旧驱动的异常渲染。

1.17 官方做出了决断性的升级：
1. **强制要求 OpenGL 3.2 Core Profile**：不满足此硬件或驱动要求的客户端在启动阶段将被直接拒绝；
2. **废除所有固定功能（Fixed-Function）调用**：所有的光照计算、雾效（Fog）、Alpha 测试、多边形偏移（Polygon Offset）与矩阵变换，全部在 GLSL 着色器程序内部完成计算；
3. **极佳画质（Fabulous Graphics）深度整合**：现代着色器架构为半透明分层混合与后期合成提供了坚实底座。

---

## 二、Core Shaders 核心着色器体系设计

1.17 补丁新增了 **`net.minecraft.client.renderer.ShaderInstance.java`**（+525 行代码），全面替代了旧时代的简易后处理着色器，成为连接客户端材质图层与底层 GLSL 程序的桥梁。

### 1. 核心着色器生命周期与预加载
在 `GameRenderer.java`（补丁行号 39220–39350）中，客户端在初始化和资源包重载时，集中加载数十个核心着色器：
```java
// net/minecraft/client/renderer/GameRenderer.java
this.blitShader = new ShaderInstance(resourceProvider, "blit_screen", DefaultVertexFormat.BLIT_SCREEN);
positionColorShader = this.preloadShader(resourceProvider, "position_color", DefaultVertexFormat.POSITION_COLOR);
positionColorTexShader = this.preloadShader(resourceProvider, "position_color_tex", DefaultVertexFormat.POSITION_COLOR_TEX);
positionTexShader = this.preloadShader(resourceProvider, "position_tex", DefaultVertexFormat.POSITION_TEX);
rendertypeTextShader = this.preloadShader(resourceProvider, "rendertype_text", DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
...
// 方块与实体渲染着色器
new ShaderInstance(resourceManager, "rendertype_solid", DefaultVertexFormat.BLOCK);
new ShaderInstance(resourceManager, "rendertype_cutout", DefaultVertexFormat.BLOCK);
new ShaderInstance(resourceManager, "rendertype_translucent", DefaultVertexFormat.BLOCK);
new ShaderInstance(resourceManager, "rendertype_entity_solid", DefaultVertexFormat.NEW_ENTITY);
new ShaderInstance(resourceManager, "rendertype_entity_cutout", DefaultVertexFormat.NEW_ENTITY);
```

### 2. 内置核心着色器分类清单
核心着色器位于资源包路径 `assets/minecraft/shaders/core/`：

| 着色器名 | 绑定的顶点格式（VertexFormat） | 核心应用场景 |
| --- | --- | --- |
| `rendertype_solid` | `BLOCK` (Pos, Color, UV0, UV2, Normal) | 不透明方块与地形几何绘制 |
| `rendertype_cutout` / `cutout_mipped` | `BLOCK` | 树叶、花草、玻璃等透空方块 |
| `rendertype_translucent` | `BLOCK` | 水体、染色玻璃等半透明方块 |
| `rendertype_entity_solid` / `entity_cutout` | `NEW_ENTITY` (Pos, Color, UV0, Overlay, UV2, Normal) | 实体生物模型绘制 |
| `position_color` | `POSITION_COLOR` | 简单纯色 UI 矩形与调试几何框 |
| `position_tex` | `POSITION_TEX` | 纯纹理无光照 HUD / GUI 背景图元 |
| `rendertype_text` | `POSITION_COLOR_TEX_LIGHTMAP` | 游戏内字体与浮动文字标签 |

---

## 三、资源包自定义着色器规范

从格式 7（1.17）开始，资源包作者可以通过在 `assets/minecraft/shaders/core/` 下提供同名文件来**无侵入覆写**官方核心着色器：

每个着色器由三个核心文件构成：
1. **JSON 描述符（`<name>.json`）**：
   - 声明使用的顶点着色器（`vertex`）与片段着色器（`fragment`）；
   - 定义 Uniform 变量绑定（如 `ModelViewMat`、`ProjMat`、`FogStart`、`FogEnd`、`ColorModulator`）；
   - 声明纹理采样器（`samplers`，如 `Sampler0` 漫反射贴图、`Sampler2` 光照贴图）。
2. **顶点着色器（`<name>.vsh`）**：编写 GLSL 150 顶点变换逻辑。
3. **片段着色器（`<name>.fsh`）**：编写 GLSL 150 片段混合、雾效与光照逻辑。

### 对资源包升级器的启示
- 旧格式（格式 1 – 6）的资源包**完全不存在 Core Shaders**；
- 当旧资源包升级至格式 7+ 时，客户端自动读取游戏核心 jar 内建的官方 Core Shaders，不会发生着色器缺失；
- 但如果旧包存在非官方注入的硬编码着色器模组资产，需警惕其与 1.17 官方规范的语法冲突。
