# 97.0 → 97.1：26.3-snapshot-10 → 26.3-pre-1

**结论先行**

97.1 没有改变任何资源包文件的定义、路径、字段或接口。补丁 1,813 行、26 个客户端 Java 文件（25 改 + 1 删，101 hunk，+473/−399）里，只有三处触及资源读取：

- `ShaderManager` 把 include 的注册范围从 `shaders/**` 下任意 `.glsl` 收窄为 `shaders/include/*.glsl`（§3.1）；
- OIT 深度边界改用着色器 blit 深度，新增原版程序 `core/blit_depth.fsh` 与三个 blit 管线，`depthBoundsCopy` 改名 `depthBoundsCulled`（§3.2）；
- 位图字体读取 PNG 时不再强制转成 RGBA（§3.3）。

其余 17 个文件是输入/窗口/选项、GUI、模型动画与多人游戏的纯 Java 改动（§4）。

资产差分 `assets/minecraft` 11,602 → 11,603（+1 / −0 / 8 改）：新增 `shaders/core/blit_depth.fsh`；变更 8 = `lang/en_us.json`（8,554 → 8,559 键，+5 / −0 / 0 改）、`shaders/core/oit_depth_bounds_cull.fsh`（只删了一个空行）、6 张同尺寸纯美术贴图。

当前 97.1 节点只执行 `warnUnsupportedExtensions` 的通用警告，没有本边界专属的迁移规则。因为本边界没有需要迁移的资源包定义变化，**pass-through 即完整实现**（§5）。唯一可讨论的是那条通用警告在红线 15 下是否仍然必要（§5.1）。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 97.0 = 26.3-snapshot-10（构建 2026-08-25T12:51:34Z，发布 2026-08-25T12:53:43Z），`version.json` 为 resource 97.0 / data 118.0，world 5015 |
| 右端 | 97.1 = 26.3-pre-1（构建 2026-09-01T11:26:48Z，发布 2026-09-01T11:29:01Z），resource 97.1 / data 119.0，world 5017 |
| 版本映射 | [resource-pack-versions/05.md:758](../../research/resource-pack-versions/05.md)（97.0）、[:766](../../research/resource-pack-versions/05.md)（97.1） |
| 源码补丁 | refer/diff/97.0-97.1.patch：1,813 行，26 文件 = 25 改 + 1 删（`OutputTarget.java`）+ 0 增，101 hunk，+473/−399，全部在 `net/minecraft/client/**`；没有 `ReportEnvironment` 版本串锚点，边界由 JAR 内 `version.json` 确认 |
| 客户端 JAR | 26.3-snapshot-10 sha1 `b36eac90fae6cce3c83c5cb42e11d3ea8cd04f19`，41,340,550 B；26.3-pre-1 sha1 `32cf188ffc8c6a4143e74b1dcc689267566d73fb`，41,470,782 B |
| JAR 差分 | `assets/minecraft` 11,602 → 11,603（+1 / −0 / 8 改）；data pack 118.0 → 119.0 不在资源包范围 |

## 2. 补丁在改什么

26 个文件全部在 `net/minecraft/client/**`，按职责分 6 组：

| 组 | 数 | 文件 |
|----|---:|------|
| 着色器加载与 OIT | 9 | `ShaderManager`、`GameRenderer`、`RenderPipelines`、`PostChain`、`LevelRenderer`、`LevelTargetBundle`、`CloudRenderer`、`OitRenderPassProvider`、`OutputTarget`（删除） |
| 输入、窗口与选项 | 6 | `Minecraft`、`MouseHandler`、`KeyboardHandler`、`KeyMapping`、`Options`、`VideoSettingsScreen` |
| GUI 屏幕与控件 | 6 | `Gui`、`Screen`、`LoadingOverlay`、`WorldOptionsScreen`、`DebugOptionsScreen`、`AbstractGameRulesScreen` |
| 位图字体 | 1 | `BitmapProvider` |
| 模型动画 | 2 | `AnimationUtils`、`DrownedModel` |
| 多人游戏 | 2 | `MultiPlayerGameMode`、`LocalPlayer` |

9 + 6 + 6 + 1 + 2 + 2 = 26。

## 3. 资源包语义变更

### 3.1 着色器 include 只从 `shaders/include/*.glsl` 注册

97.0 的 `ShaderManager.loadConfigs` 用 `isShader` 过滤 `shaders` 下的资源：`.vsh`/`.fsh` 之外，**任意目录**的 `.glsl` 都会作为 include 读入，键是**完整资源路径**（`ShaderSourceKey(location, null)`）。97.1 改为列出 `shaders` 下全部资源，先按 `ShaderType.byLocation` 取 `.vsh`/`.fsh`，其余只接受 `SHADER_INCLUDE_CONVERTER = FileToIdConverter("shaders/include", ".glsl")` 命中的文件，键由 `fileToId(location).withSuffix(".glsl")` 得到（`shaders/include/fog.glsl` → `minecraft:fog.glsl`）。补丁锚点：[常量 :1552-1553](../../../refer/diff/97.0-97.1.patch#L1552-L1553)、[loadConfigs :1575-1585](../../../refer/diff/97.0-97.1.patch#L1575-L1585)、[isShader 删除 :1647-1648](../../../refer/diff/97.0-97.1.patch#L1647-L1648)、[include id :1663-1665](../../../refer/diff/97.0-97.1.patch#L1663-L1665)。

这不构成迁移项：

- 格式 35→36 的取证已确认，include 指令里的 id 一直以 `shaders/include/` 为基准解析（当时 `applyImport` 对 id 执行 `withPrefix("shaders/include/")`，见 [format-35-to-36](../format-35-to-36/README.md) §1），所以 97.0 上能解析到的 include 本来就在 `shaders/include/` 下。
- 只有 `..`、`./` 这类冗余路径才可能让 id 指到 `include/` 之外，而格式 36 起非相对 import 不再做 `normalizeResourcePath`（同上文档 §6），这条路在 97.0 上早已不通。
- 97.1 的解析端也不再拼前缀：26.4 RC1 的 `GlslCompiler.processInclude` 直接 `Identifier.tryParse(requestedShader)` 后调用 `shaderSource.getInclude(id)`（`src/com/mojang/blaze3d/pipeline/GlslCompiler.java:49-59`，该源码在 MC 检出的 26.4 RC1 上核对，不是 97.1 JAR 内的字节码）。

**结论**：97.1 之后 include 的唯一合法位置就是 `shaders/include/`，但能在 97.0 工作的包已经满足这一点；不需要移动、删除或告警。放在 `include/` 之外的 `.glsl` 在 97.0 就已无法被 import，是死文件，97.1 只是不再登记它。

### 3.2 OIT 深度边界：blit 深度替代后端拷贝

97.0 用 `RenderTarget.copyDepthFrom`/`copyColorFrom` 复制深度与颜色；`executeDepthBoundsCull` 先把 depthBounds 颜色复制到 depthBoundsCopy，再用 cull 程序读副本写回 depthBounds。97.1 全部改成着色器 blit：

- 新增原版程序 `core/blit_depth.fsh`（203 B）：`uniform sampler2D InSampler;` … `gl_FragDepth = texture(InSampler, texCoord).r;`。
- `RenderPipelines` 新增 `BLIT_DEPTH_BOUNDS`（`core/screenquad` + `core/blit_screen`，RGBA32_FLOAT 颜色，[补丁 :1488-1497](../../../refer/diff/97.0-97.1.patch#L1488-L1497)）、`BLIT_DEPTH_DURING_DEPTH_BOUNDS` 与 `BLIT_DEPTH`（`core/screenquad` + `core/blit_depth`，深度 `ALWAYS_PASS` 且写深度，[补丁 :1505-1525](../../../refer/diff/97.0-97.1.patch#L1505-L1525)）。
- `LevelTargetBundle.depthBoundsCopy` → `depthBoundsCulled`（[补丁 :1457-1458](../../../refer/diff/97.0-97.1.patch#L1457-L1458)）；`executeDepthBoundsCull` 先用 `BLIT_DEPTH_BOUNDS` 把 depthBounds 的颜色 blit 到 depthBoundsCulled，再让 `OIT_DEPTH_BOUNDS_CULL` 读 `DepthBoundsSampler = depthBounds` 并写 depthBoundsCulled（[补丁 :1359-1377](../../../refer/diff/97.0-97.1.patch#L1359-L1377)）。cull pass 仍以主深度为深度附件。
- `executeOitWaterMask` 的 `terrainTarget.copyDepthFrom(mainTarget)` 改成 `BLIT_DEPTH` + `InSampler = mainTarget` 的深度 blit（[补丁 :1390-1400](../../../refer/diff/97.0-97.1.patch#L1390-L1400)）。
- `CloudRenderer.renderOit` 在 `DEPTH_BOUNDS` 阶段先跑 `BLIT_DEPTH_DURING_DEPTH_BOUNDS`（`InSampler = mainDepthTextureView`）再渲染云，替代原来的 `oitCloudDepth.copyDepthFrom(mainTarget)`（[补丁 :1045-1060](../../../refer/diff/97.0-97.1.patch#L1045-L1060)、[:1337-1341](../../../refer/diff/97.0-97.1.patch#L1337-L1341)）。
- `OitRenderPassProvider.Parameters` 从 record 变成可变类，透传 transmittance 纹理视图；`OutputTarget` 整体删除，`LevelRenderer` 的六个目标访问器一并删除（[补丁 :1425-1445](../../../refer/diff/97.0-97.1.patch#L1425-L1445)）。

对资源包的影响：`core/blit_depth.fsh` 是**原版新增程序**，按红线 12 不创建、不补齐；`core/oit_depth_bounds_cull.fsh` 的改动只是删掉一个空行（逐行 diff 无其它差异），uniform 与输出不变，作者按格式 92 迁移过的覆写继续兼容；`core/blit_screen.fsh` 本身没有变化，但新增了 OIT 深度边界这个消费者（见 §6）。

### 3.3 位图字体不再强制 RGBA

`BitmapProvider` 的 `NativeImage.read(Format.RGBA, resource)` 改成 `NativeImage.read(resource)`（[补丁 :336-337](../../../refer/diff/97.0-97.1.patch#L336-L337)）：PNG 按自身格式解码，不再强制转 RGBA。26.4 RC1 的 `BitmapProvider.java:218` 保持同一写法，并在 `:156` 用 `image.format().components() > 1` 分支处理单通道图，说明是有意行为。

对资源包：只有非 RGBA 的字体图会受影响。这类图在旧行为下被强制转成 RGBA、字形变成不透明方块，本来就不成立，因此没有可等价迁移的目标，不处理。

## 4. 零资源包影响的 Java 改动

| 文件 | 改动 | 为什么不涉及资源包 |
|------|------|--------------------|
| `KeyMapping` | `matches(KeyEvent)`/`matchesMouse`/`matches(Key)` 增加 `!isUnbound()` | 键位运行时状态 |
| `KeyboardHandler`、`MouseHandler`、`Gui`、`Screen` | 删除 `Screen.fillCrashDetails` 及其 6 处调用；`MouseHandler.resyncMousePosition` 用 SDL 全局鼠标位置重算坐标；`fakeRightMouse` 字段删除 | 崩溃报告与 GUI 输入状态 |
| `Minecraft` | 启动时 `pumpEvents` → `flushInputEvents`，`window.show()`；ctrl-click 与全屏菜单可见性改走 `MacosUtil`；删除 `RenderSystem.pollEvents`；`loadCriticalShaders` 改静态 `preloadUiShader`；丢弃物品改 `gameMode.dropItem` | 启动、窗口与输入 |
| `Options`、`VideoSettingsScreen` | 新增 `macFullscreenMenuVisibility` 选项（含 tooltip 与存档键）；全屏模式选项恒显示，显示器变化时重建控件 | 客户端选项，不读包内文件 |
| `LoadingOverlay` | `asProvider()` → `asResourceManager()` | 同一资源管理器的新 API |
| `WorldOptionsScreen` | 难度锁定确认从锁按钮移到 Apply Changes；`allowCommands` 提前应用；滚动区重新定位；权限相关按钮更新拆出 `affectGameRulesButton` | 单人存档设置 |
| `DebugOptionsScreen`、`AbstractGameRulesScreen` | 分类条目改用 `FocusableTextWidget` | 控件实现 |
| `AnimationUtils`、`DrownedModel` | `THROW_TRIDENT` 手臂姿态不再被攻击动画覆盖；溺水者动画抽到 `setupAttackAnimation`/`setupSwimAnimation` | 实体动画 |
| `MultiPlayerGameMode`、`LocalPlayer` | `useOn` 成功后用 `heldItemTransformedTo` 更新手中物品；`drop` 从玩家移到 `gameMode` 并先 `ensureHasSentCarriedItem` | 服务端交互预测 |
| `PostChain`、`GameRenderer` | `close` 拆出 `closePersistentTargets`；准备后处理时关闭上一帧不再使用的持久目标 | 显存生命周期，不改任何文件 |

## 5. 迁移实现对比与结论

当前 97.1 节点：[ModernPackUpgrades.java:175-177](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L175-L177) 只调用 [`warnUnsupportedExtensions`](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L839-L854)，没有本边界专属规则。

| 97.1 变化 | 资源包侧类别 | 当前实现 | 结论 |
|-----------|--------------|----------|------|
| include 注册范围收窄 | 改（加载边界） | 无规则 | 无需迁移：可解析的 id 一直是 include 相对路径（§3.1） |
| OIT 深度边界 blit、目标改名 | 引擎内部 | 无规则 | 无需迁移；`core/blit_depth.fsh` 是新程序，红线 12 不补齐 |
| `core/oit_depth_bounds_cull.fsh` 删空行 | 无（接口不变） | 无规则 | 无需迁移，旧覆写兼容 |
| 新增 `core/blit_depth.fsh` | 增 | 不创建 | 符合红线 12 |
| 6 张贴图变更 | 美术 | 无规则 | 无需迁移（尺寸与模式不变） |
| `lang/en_us.json` +5 键 | 增 | 无规则 | 无需迁移（无删除、无改值） |
| 位图字体 PNG 格式保留 | 引擎行为 | 无规则 | 无需迁移（§3.3） |
| 其余 Java 改动 | 非资源包 | 无规则 | 不适用 |

### 5.1 完善方案

1. **迁移规则：无需新增。** 97.1 已是 `LAST_CLIENT_TARGET`，98.0–104.0 属不可达节点，维护在 [migration-gaps](../../research/migration-gaps.md) 的专节里。
2. **告警收窄（可选，涉及既有行为，未改代码）**：97.1 的 `warnUnsupportedExtensions` 只要包里有任意 `shaders/` 或 `post_effect/` 文件就发「Retained custom shaders/post effects; verify target uniforms, render passes and shader interfaces.」。红线 15 要求告警只在确实操作过资源包、且没能完成迁移时出现，而本节点对这两类文件没有任何操作。建议二选一：(a) 97.1 不再触发 shader 部分的告警（保留 OptiFine/MCPatcher/CIT 扩展告警）；(b) 全局把 shader 告警改成只在检测到具体未迁移残留时触发。若选 (b)，65/69/75/84/88 五个节点也需一起评估。
3. **测试（可选）**：97.0 的地图改名至今无单测（[migration-gaps:145](../../research/migration-gaps.md#L145) 已记），可加 `ModernFormat97UpgradeTest`，同时断言 97.1 不产生额外告警。

## 6. 观察项

1. `core/blit_screen.fsh` 新增 OIT 消费者：`BLIT_DEPTH_BOUNDS` 用它把 depthBounds 初始化进 depthBoundsCulled。作者若覆写过 `blit_screen`，其输出也会进入 OIT 流程。没有安全的自动处置：它是共享的通用程序，不能替作者改写，也不能把原版内容另存为新文件（红线 12），保留原文件。
2. 相对 include（`./`、`../`）在 97.0 与 97.1 都不再归一化（格式 36 起移除），不是本节点引入的问题。
3. `NativeImage.read(resource)` 保留 PNG 原始通道格式；26.4 的字体代码已有单通道分支，属有意行为。
4. `KeyboardHandler`/`MouseHandler`/`Gui` 删除 `Screen.fillCrashDetails` 后，崩溃报告少了「Affected screen」分类，仅诊断信息变化。
5. 本节点是支持上限（`PackFormatHistory.LAST_CLIENT_TARGET = 97.1`）；98.0 起的变化不由本项目处理。
