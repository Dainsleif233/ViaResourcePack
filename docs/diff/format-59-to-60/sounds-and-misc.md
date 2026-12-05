# 声音事件移除与其余内部重构

## 1 `block.dried_ghast.hit`（删）

- 60 移除了声音事件 `block.dried_ghast.hit`（03.md:648-650）。
- 旧包 `sounds.json` 里的该键在 60 之后没有消费者；只被它引用的 OGG 也随之变成无消费者资源。
- 当前实现：无（`case 60` 不处理声音）。
- 完善方案：
  1. `ClassicSoundUpgrades` 的 TSV 目前只支持「旧键 → 新键」改名（`migrateEvents` → `migrateFile`），需要增加「移除」语义：目标列为空或 `-`，或另加一个 `removeEvents(workspace, edge)` 与独立表文件。
  2. 同一次遍历里清理 OGG：收集包内所有 `sounds.json` 仍在引用的资源路径，删除 `assets/minecraft/sounds/block/dried_ghast/hit*.ogg` 中不再被任何事件引用的文件（红线 13「删」）。
  3. 自定义命名空间的事件不动；其它事件若用 `{"type":"event","name":"block.dried_ghast.hit"}` 引用它，保留并告警（没有等价的替代事件）。
  4. 补测试：原版 `sounds.json` 有该键（删除）、自定义事件引用它（保留 + 告警）、OGG 仍被别的事件引用（保留）、OGG 无人引用（删除）。

## 2 其余内部重构（零迁移）

| 变更 | 位置 / 证据 | 资源包影响 |
| --- | --- | --- |
| `GpuTexture` → `GpuTextureView` 大范围机械替换 | `renderer/texture/*`、`gui/font/*`、`gui/render/*`、`RenderType`、`RenderStateShard`、`GuiGraphics`、`DebugScreenOverlay` 等 | 无 |
| `SpriteContents.writeToTexture` 多传层索引 0 | `renderer/texture/SpriteContents` | 无 |
| `Screenshot` 增加降采样参数 | 补丁 :157-158 | 无：全景截图输出仍是 `panorama_N.png` |
| QuickPlay / GameConfig / Main 重构 | `main/*`、`quickplay/QuickPlay` | 无 |
| `ClientLevel.voidDarknessOnsetRange`（原 `getClearColorScale`） | 补丁 :1192、:2731（flat 维度 1.0，其它 32.0） | 无：是渲染参数，不是资源 |
| `ClientPacketListener` 的 `entity.isInterpolating()` 取反修正、waypoint 包 `ensureRunningOnSameThread` | 补丁 :1204-1205 | 无 |
| `KeyboardHandler`：summon 不再剥 `Dimension` 前缀；`debugFeedback` → `debugFeedbackFormatted` | `client/KeyboardHandler` | 无 |
| `DebugScreenOverlay` 准星缩放 0.007 → 0.01 | `gui/components/DebugScreenOverlay` | 无 |
| `AbstractSignRenderer.getDarkColor` 改用 `ARGB.scaleRGB` | `gui` | 无 |
| `ItemRenderer` 调用 `clearModelIdentity` | `gui` | 无 |
| `LightTexture.getTexture` → `getTextureView` | `renderer/LightTexture` | 无 |
| `ReportEnvironment` 版本串「25w18a」→「25w19a」 | 补丁 :1217-1229 | 无（版本锚点） |

全补丁只有两处资源字面量变化：全景图基础 ID 的所有权从 `Screen` 静态字段移到 `GameRenderer`（路径不变），以及 `mob_effects` 图集 ID 被删除。没有纹理路径改名。

## 3 结论

除 `block.dried_ghast.hit` 外，本边界全部为零迁移项。
