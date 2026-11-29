# UI 交互、Brigadier 命令补全、流体渲染与音效重构

> 依据源码补丁：[1.12.2@mcp..1.13@mcp.patch](../../../refer/diff/1.12.2@mcp..1.13@mcp.patch)
> 核心涉及文件：
> - 聊天与命令界面：`net/minecraft/client/gui/GuiChat.java`（补丁行号 `10112–10880`）
> - 命令方块界面：`net/minecraft/client/gui/GuiCommandBlock.java`（补丁行号 `10979–11249`）
> - 配方书交互界面：`net/minecraft/client/gui/recipebook/GuiRecipeBook.java`（补丁行号 `34530–34997`）
> - 流体渲染管线：`net/minecraft/client/renderer/BlockFluidRenderer.java`（补丁行号 `48290–48763`）
> - 声音管理器与音效重载：`net/minecraft/client/audio/SoundHandler.java`（`6765–6980`）、`SoundManager.java`（`7006–7448`）
> - 粒子注册与工厂体系：`net/minecraft/client/particle/ParticleManager.java`（补丁行号 `46554–46980`）
> - 鹦鹉模型肩部状态：`net/minecraft/client/model/ModelParrot.java`（补丁行号 `39484–39671`）

---

## 一、 Brigadier 命令系统客户端深度整合

在 1.13 之前，客户端的命令补全（Tab Completion）非常原始，仅由 `TabCompleter` 在客户端本地做简单的字符串前缀过滤。

在 1.13 补丁中，Mojang 将其自研的现代命令调度引擎 **Brigadier** 深度引入客户端界面（`GuiChat.java`，行 `10112–10880`）：

```java
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
// ...
```

### 1. 浮动智能补全列表与语法高亮
- 客户端在玩家键入时实时进行命令解析与语法树遍历；
- 能够动态解析命令参数类型（坐标、玩家、方块状态、实体选择器），并在输入框上方弹出带类型提示的浮动候选菜单；
- 错误参数以红色波浪线高亮显示，大大降低了高版本复杂命令的书写门槛。

### 2. 命令方块界面架构重构（`GuiCommandBlock.java`）
- `GuiCommandBlock` 不再独立实现杂乱的输入与网络监听，而是继承自统一的基类 `GuiCommandBlockBase`；
- 命令保存数据包从旧的 `CPacketCustomPayload` 迁移为专用的 `CPacketUpdateCommandBlock` 强类型数据包。

---

## 二、 流体渲染管线与生物群系水色系统

1.13「水域更新」对游戏的水体渲染与流体底层进行了重写：

### 1. 流体状态与标签抽象（`BlockFluidRenderer.java`，行 `48290–48763`）

- 废弃了旧版依赖 `BlockLiquid` 与 `Material.LAVA` 的简单布尔判断；
- 采用全新的流体抽象 `IFluidState` 与流体标签 `FluidTags`：
  ```java
  public boolean render(IWorldReader iWorldReader, BlockPos blockPos, BufferBuilder bufferBuilder, IFluidState iFluidState) {
     boolean bl = iFluidState.isTagged(FluidTags.LAVA);
     TextureAtlasSprite[] textureAtlasSprites = bl ? this.atlasSpritesLava : this.atlasSpritesWater;
     // ...
  }
  ```

### 2. 生物群系水体色彩计算（`BiomeColorHelper`）
- 1.12.2 的水体颜色相对单一；1.13 的水体着色全面接入生物群系色彩辅助器：
  ```java
  int i = bl ? 16777215 : BiomeColorHelper.getWaterColorAtPos(iWorldReader, blockPos);
  ```
- 温暖海洋、冷水海洋、沼泽与沼泽丘陵拥有各自独特的水体颜色，使得水体半透明渲染具有丰富的层次感。

### 3. 单数化流体纹理图集引用
流体渲染器直接从材质图集中检索单数化的水与岩浆贴图：
- `ModelBakery.LOCATION_WATER_FLOW`（`block/water_flow`）
- `ModelBakery.LOCATION_WATER_OVERLAY`（`block/water_overlay`）
- `ModelBakery.LOCATION_LAVA_FLOW`（`block/lava_flow`）

---

## 三、 音频系统重构与音效事件重命名

在 `net/minecraft/client/audio/SoundHandler.java`（行 `6765–6980`）与 `SoundManager.java`（行 `7006–7448`）中：

### 1. `sounds.json` 读取健壮性加固
- 当资源包中的 `sounds.json` 格式有误时，`SoundHandler` 增强了日志输出：
  ```java
  LOGGER.warn("Invalid sounds.json in resourcepack: '{}'", iResource.getPackName(), runtimeException);
  ```
  明确指明出错的具体资源包名称，便于创作者排查。

### 2. 运行时未捕获异常与空指针防护
- SoundManager 在启动 `"Sound Library Loader"` 线程时设置了未捕获异常捕获器；
- 在音源释放和查询时增加了空指针校验，防止音频驱动瞬时异常导致游戏直接崩溃。

### 3. 音效事件 ID 大规模扁平化
1.13 配合扁平化对方块和实体的音效事件 ID 进行了规范重命名（例如部分旧前缀从下划线转为点分层级规范）。若旧资源包直接引用了 1.12 的音效键，在 1.13 可能会出现音效静音。

---

## 四、 实体模型与粒子系统增强

### 1. 鹦鹉模型 `ON_SHOULDER` 肩部状态（`ModelParrot.java`，行 `39484–39671`）
在 1.12 中，鹦鹉停留在玩家肩膀上时复用普通站立姿态，腿部和翅膀极易穿模抖动。
1.13 引入了专职的 `ON_SHOULDER` 状态枚举：
```java
public enum State {
   FLYING,
   STANDING,
   SITTING,
   PARTY,
   ON_SHOULDER;
}
```
当鹦鹉停在玩家肩膀上时强制进入该状态，腿部摆动动画被完全冻结，翅膀紧密贴合身体，消除了穿模缺陷。

### 2. 新增水域特色粒子工厂
在 `ParticleManager.java`（行 `46554–46980`）中，新增了针对潮涌核心与海豚特性的专用粒子：
- `NautilusFactory`（鹦鹉螺粒子）；
- `DolphinSpeedFactory`（海豚加速粒子）。

---

## 五、 与 ViaResourcePack 转换规则的边界关联

1. **音效事件迁移（`ClassicSoundUpgrades.migrateEvents(workspace, 4)`）**：
   - 模组深入 `sounds.json`，对照 1.13 音效映射表，将旧版音效键精确平移为 1.13 标准事件名，确保音效包不会在新版本哑音。
2. **红线 12 判定**：
   - 水域更新新增的海洋生物、三叉戟、潮涌核心等新特性及其专属贴图与粒子，严格遵循红线 12，属于 1.13 纯新增内容，交由游戏内置默认资源兜底，不合成假资源。
