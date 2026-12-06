# terrain 的块可见度 varying（95.0 → 96.0）

## 1. 变化（客户端 JAR 实测）

版本锚：26.3-snapshot-7 = resource 95.0，26.3-snapshot-8 = resource 96.0。下面全部来自两份 `assets/minecraft/shaders/core/terrain.{vsh,fsh}` 的逐行差分。

### 1.1 顶点阶段

旧（snapshot-7）：

```glsl
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) in ivec3 ChunkPosition;
layout(location = 5) in float InChunkVisibility;
#endif
...
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) flat out float ChunkVisibility;
#endif
...
    #ifdef MULTIDRAW_TERRAIN
    ChunkVisibility = InChunkVisibility;
    #endif
```

新（snapshot-8）：

```glsl
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) in ivec3 ChunkPosition;
layout(location = 5) in float ChunkVisibility;
#endif
...
layout(location = 4) out float chunkVisibility;
...
    const float chunkFullyVisibleRange = 16.0;
    float dist = length(pos);
    chunkVisibility = mix(1.0, ChunkVisibility, clamp((dist - chunkFullyVisibleRange) / chunkFullyVisibleRange, 0.0, 1.0));
```

### 1.2 片元阶段

旧：

```glsl
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) flat in float ChunkVisibility;
#endif
...
    color = mix(FogColor * vec4(1, 1, 1, color.a), color, ChunkVisibility);
```

新：

```glsl
layout(location = 4) in float chunkVisibility;
...
    color = mix(FogColor * vec4(1, 1, 1, color.a), color, chunkVisibility);
```

### 1.3 语义

- 旧版只有在 `MULTIDRAW_TERRAIN` 定义时才有 location 4 的 varying，且是 `flat`，值就是实例属性 `InChunkVisibility`；未定义时 `ChunkVisibility` 是 `chunksection.glsl` 的 UBO 成员。
- 新版 location 4 的 varying 永远存在、是 smooth，值是按顶点到相机的距离在 16 格（完全可见）到 32 格（完全淡出到雾色）之间插值的可见度；`ChunkVisibility`（大写）仍只在未启用多重绘制时来自 UBO，启用时是实例属性。大小写不同正为避免与 UBO 成员重名。
- 顶点属性 `location = 5` 的语义没变（还是每实例的块可见度），只是名字从 `InChunkVisibility` 改为 `ChunkVisibility`；属性按 location 绑定，名字本身不影响运行。

## 2. 旧包会怎样坏

| 包内覆写 | 目标版本行为 | 结果 |
|----------|--------------|------|
| 只有旧 `terrain.vsh` | 新 `terrain.fsh` 声明 smooth `in float chunkVisibility` | 链接失败：旧 vsh 在多重绘制下输出 `flat`（限定符不匹配），非多重绘制下根本没有 location 4 输出（缺少生产者） |
| 只有旧 `terrain.fsh` | 新 `terrain.vsh` 输出 smooth `chunkVisibility` | 多重绘制下 flat ↔ smooth 链接失败；非多重绘制下旧 fsh 没有 location 4 输入，可编译但读的是 UBO |
| vsh / fsh 都旧 | 自洽 | 能编译，但失去距离淡入（视觉差异，不是加载失败） |
| 已迁移过的新形态 | 无变化 | 跳过 |

链接失败会让该着色器程序不可用，进而影响整个资源重载，所以这是必须处理的一类。

## 3. 迁移设计（P0）

建议新增 `Shader96Upgrades`，由 `ModernPackUpgrades` 的 `case 96` 调用（与 `migrateExplorerMaps` 并列）。

### 3.1 `core/terrain.vsh`

1. 若已含 `out float chunkVisibility`：跳过。
2. 精确替换旧块（允许任意缩进、`\r\n` 行尾）：
   - `#ifdef MULTIDRAW_TERRAIN` + `layout(location = 4) flat out float ChunkVisibility;` + `#endif` → `layout(location = 4) out float chunkVisibility;`
   - `layout(location = 5) in float InChunkVisibility;` → `layout(location = 5) in float ChunkVisibility;`
   - main 里的 `#ifdef MULTIDRAW_TERRAIN` + `ChunkVisibility = InChunkVisibility;` + `#endif` → 新版三行（同缩进）
3. 前置条件：main 里已有 `vec3 pos`（94.0 迁移的产物）。找不到时保留并告警，不插入会编译失败的代码。
4. 替换后若仍残留 `InChunkVisibility` 或 `flat out float ChunkVisibility`：告警保留（红线 15）。

### 3.2 `core/terrain.fsh`

1. 若已含 `in float chunkVisibility`：跳过。
2. 精确替换旧块：`#ifdef MULTIDRAW_TERRAIN` + `layout(location = 4) flat in float ChunkVisibility;` + `#endif` → `layout(location = 4) in float chunkVisibility;`
3. 把剩余代码中的 `ChunkVisibility` 标识符改为 `chunkVisibility`（注释里的出现无害，可一并替换）。
4. 仍以无法识别的形式声明 `flat in ... ChunkVisibility` 时告警保留。

### 3.3 测试

新建 `ModernFormat96UpgradeTest`：

- 旧 vsh（含 94.0 形态的块）被完整重写，`InChunkVisibility` 不再出现。
- 旧 fsh 的 `flat in` 被改为 smooth 并改名。
- 已适配的文件保持字节不变。
- 非标准 `flat` 声明被保留并告警。
- 自定义命名空间的同名文件不动。

## 4. 证据来源

- `build/viarp-96-evidence/26.3-snapshot-7.jar`（sha1 `16169fc68cc553b82f495bb2896bde6170aa51a7`）
- `build/viarp-96-evidence/26.3-snapshot-8.jar`（sha1 `dd75cb26bf71099ae196080606dbaaf6eb77d59a`）
- 差分命令：`unzip -p <jar> assets/minecraft/shaders/core/terrain.vsh | diff -u`（vsh / fsh 各一次）
