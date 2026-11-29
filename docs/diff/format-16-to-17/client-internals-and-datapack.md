# 客户端底层重构与数据包 Format 17 差异分析（Format 16 → 17）

本文档记录 23w31a（Format 16）到 23w32a（Format 17）期间，Minecraft 在 **数据包（Data Pack）状态效果 ID 字符串化**、**网络性能采样监控体系** 以及 **客户端渲染细节修正** 方面的源码级演进，并从架构层面分析其对资源包迁移的影响。

---

## 1. 数据包（Data Pack）Format 17 状态效果存储重构

在 23w32a 中，Minecraft 数据包版本同步升级至 **Format 17**。其核心变更为：

1. **废弃状态效果数字 ID**：
   - 历史版本（包括 Format 16 及之前所有版本）在世界存档、实体 NBT（`ActiveEffects`）及数据包函数中，状态效果均以原始数字 ID 存储（例如 `Id: 4b` 代表挖掘疲劳 `mining_fatigue`）；
   - Format 17 开始，完全重构为 ResourceLocation 命名空间字符串（例如 `id: "minecraft:mining_fatigue"`）。
2. **NBT 标签规范化为 snake_case**：
   - 状态效果相关的一系列复合标签及属性修饰符名称由历史驼峰命名统一改为下划线命名法。

### 资源包与数据包职责边界判定

- **架构边界**：状态效果 ID 的存储与解析属于 Minecraft 服务端逻辑与世界存档（Data Pack）领域；
- **资源包无影响**：客户端资源包只负责提供图标（如 `textures/mob_effect/*.png`）、模型、材质和语言本地化文本，不定义状态效果的 NBT 存储结构；
- **结论**：ViaResourcePack 作为客户端资源包转换模组，对此项数据包变更保持纯净隔离，无需任何资源包层面的代码介入。

---

## 2. 网络性能监控与 F3 图表体系重构

23w32a 大幅重构了客户端调试界面（F3）的实时性能监控架构：

### 2.1 `SampleLogger` 取代 `FrameTimer`

- 原版废弃了旧的单一 `FrameTimer`，在 `Minecraft.java` 中引入通用的环形缓冲性能采样器 `SampleLogger`：
  ```java
  public final SampleLogger frameTimeLogger = new SampleLogger();
  public final SampleLogger pingLogger = new SampleLogger();
  public final SampleLogger bandwidthLogger = new SampleLogger();
  ```
- 配合新增的 `PingDebugMonitor`，以 100ms 为周期向服务端发送 Ping 探测包并统计往返时延（RTT）及标准差。

### 2.2 模块化调试图表（`net.minecraft.client.gui.components.debugchart.*`）

新增 5 个独立的调试图表类，继承自公共基类 `AbstractDebugChart`：
- **`FpsDebugChart`**：渲染每帧耗时与 FPS 分布折线图；
- **`BandwidthDebugChart`**：渲染接收与发送网络流量（B/s、KB/s）；
- **`PingDebugChart`**：渲染网络延迟波动曲线；
- **`TpsDebugChart`**：渲染服务端单刻耗时（MSPT 与 TPS）。

### 2.3 动态网络分块批处理（`ChunkBatchSizeCalculator`）

新增网络块数据包批处理自适应计算器，根据网络传输速度平滑估算下一次请求的区块包批量大小，大幅减少高延迟网络下的区块加载卡顿。

---

## 3. 客户端渲染细节与原版 Bug 修复

### 3.1 `Gui.java` 状态图标偶数/奇数错位 Bug 修复

在 23w31a 中，Mojang 引入 GUI Sprite 体系时，在 `Gui.java` 的护甲/氧气泡泡循环绘制中，错误地倒置了半值与全值图标的判断：
```java
// 23w31a 错误实现
if (y * 2 + 1 < k) {
    guiGraphics.blitSprite(resourceLocation2, aa, z, 9, 9); // 错误渲染了半值
}
if (y * 2 + 1 == k) {
    guiGraphics.blitSprite(resourceLocation3, aa, z, 9, 9); // 错误渲染了全值
}

// 23w32a 修复实现
if (y * 2 + 1 < k) {
    guiGraphics.blitSprite(resourceLocation3, aa, z, 9, 9); // 正确渲染全值
}
if (y * 2 + 1 == k) {
    guiGraphics.blitSprite(resourceLocation2, aa, z, 9, 9); // 正确渲染半值
}
```
此 Bug 系 23w31a 原版客户端代码失误，在 23w32a 得到纠正，与资源包贴图切片规则无关。

### 3.2 `BossHealthOverlay.java` 进度采样平滑化

Boss 条绘制进度由浮点乘法强转 `int` 改为：
```java
int k = Mth.lerpDiscrete(bossEvent.getProgress(), 0, 182);
```
保证血条在低像素分辨率下的平滑离散步进。

### 3.3 `AbstractFurnaceScreen.java` 燃烧与熔炼进度像素调整

```java
// 23w31a
int m = this.menu.getLitProgress();
guiGraphics.blitSprite(this.litProgressSprite, 14, 14, 0, 12 - m, k + 56, l + 36 + 12 - m, 14, m + 1);

// 23w32a
int m = 14;
int n = Mth.ceil(this.menu.getLitProgress() * 13.0F) + 1;
guiGraphics.blitSprite(this.litProgressSprite, 14, 14, 0, 14 - n, k + 56, l + 36 + 14 - n, 14, n);
```
修正了熔炉火焰由底向上燃烧裁切时的 1 像素偏差，切片本身定义（14×14）未变。
