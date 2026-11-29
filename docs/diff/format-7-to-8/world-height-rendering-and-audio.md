# 大世界高度渲染、音频热插拔与设置解耦

> 依据源码补丁：[1.17.1@mojmap..1.18@mojmap.patch](../../../refer/diff/1.17.1@mojmap..1.18@mojmap.patch)（核心类：`LevelRenderer.java`、`SoundEngine.java`、`KeyBindsScreen.java`、`WinScreen.java`）。

Minecraft 1.18「洞穴与山崖 第二部分」对底层世界生成进行了颠覆性的扩充。为了支撑 384 格高的大世界无缝流畅运行，客户端渲染管线、音频引擎与设置交互体系进行了一系列工程化升级。

---

## 一、384 格高大世界地形渲染管线升级

在 1.18 以前，主世界的有效高度范围固定为 `0 ~ 256`。1.18 将其扩展为 **`-64 ~ 320`**（整体建筑高度扩充 50%）。

### 1. 区块网格与视锥体剔除（`LevelRenderer`）
在 `LevelRenderer.java`（补丁新增 419 行代码）中：
- 视锥体裁剪（`Frustum`）适配了更广阔的垂直仰角与俯角；
- 引入 **`RenderRegionCache`**（渲染区域缓存）与 **`RenderChunk`**；
- 引入 **`PrioritizeChunkUpdates`**（区块构建优先级调度器）：在面对巨大纵深的地形更新时，优先异步构建距离玩家视线最近的区块，避免由大面积洞穴开凿导致的掉帧卡顿。

### 2. 云层基准高度提升
- 1.17 及以前：主世界云层高度固定在 y = 128；
- 1.18：由于山脉地形最高可自然生成至 y = 256 以上，为了防止大部分高山常年穿插在云层内部，**官方将默认云层高度提升至 y = 192**。

---

## 二、音频引擎输出设备热插拔（`SoundEngine`）

长期以来，Minecraft 的声音系统（基于 OpenAL Soft）存在一个著名的顽疾：如果在游戏运行过程中拔下耳机、关闭蓝牙音箱或切换 Windows 默认音频输出设备，游戏声音会直接彻底丢失，必须重启客户端才能恢复。

在 1.18 的 `net/minecraft/client/sounds/SoundEngine.java`（补丁行号 45–205）中，官方实现了动态音频设备热检测：
```java
private static final long DEFAULT_DEVICE_CHECK_INTERVAL_MS = 1000L;
...
private boolean shouldChangeDevice() {
   if (this.library.isCurrentDeviceDisconnected()) {
      LOGGER.info("Audio device was lost!");
      return true;
   }
   long l = Util.getMillis();
   if (l - this.lastDeviceCheckTime >= 1000L) {
      this.lastDeviceCheckTime = l;
      // 异步检测系统默认设备或指定设备是否发生变化
      ...
   }
}
```
- 每隔 1000 毫秒在 I/O 线程池中静默检测音频设备连通性；
- 若检测到当前设备断开、或首选音频设备重新插入，自动触发 OpenAL 设备重建并恢复音效播放。

---

## 三、按键绑定设置独立界面（`KeyBindsScreen`）

在 1.17 中，按键绑定列表直接内嵌在控制设置（`ControlsScreen`）中，导致该界面选项异常拥挤。
1.18 进行了模块化解耦：
- 彻底删除了旧的 `net/minecraft/client/gui/screens/controls/ControlList.java`；
- 新增 **`net/minecraft/client/gui/screens/controls/KeyBindsScreen.java`**（+91 行）与 **`KeyBindsList.java`**（+182 行）；
- 控制设置（`ControlsScreen`）只保留鼠标灵敏度、视角翻转、自动跳跃等基础配置，按键绑定拥有全尺寸的独立配置界面。

---

## 四、通关名单（Credits & Poem）文件格式解耦

在 1.18 的 `WinScreen.java` 中：
- 击败末影龙后的通关演职员表被标准化解耦为两份独立资源：
  1. **`texts/credits.json`**：结构化存储 Mojang 演职人员名单；
  2. **`texts/postcredits.txt`**：纯文本存储经典的“终末之诗（End Poem）”；
- 客户端通过统一的 `wrapCreditsIO` 从资源管理器流式读取，为未来格式 15 中演职员表 JSON 层级重构（`disciplines`）奠定了基础。
