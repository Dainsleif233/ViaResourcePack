# 81.0 → 81.1：IME 预编辑、帧计时与渲染重构

本节点没有资源包读取格式的变化；这里记录与资源相关度最高的 Java 改动。

## 1 IME 预编辑（新 GUI 能力）

- `input/PreeditEvent.java`（新增 84 行）：`record PreeditEvent(String fullText, int caretPosition, List<String> blocks, int focusedBlock)`。`createFromCallback` 用 `MemoryUtil.memIntBuffer` 读取平台传入的码点与块大小数组，拼出全文与光标位置；`toFormattedText(Style)` 把聚焦块加样式。
- `gui/components/IMEPreeditOverlay.java`（新增 75 行，实现 `Renderable`）：背景 sprite `Identifier.withDefaultNamespace("widget/preedit")`，`FOCUSED_STYLE = Style.EMPTY.withUnderlined(true)`，在输入框下方绘制（越界时翻到上方），同时调用 `Window.setIMEPreeditArea` 告知输入法候选区位置，并用 `TextCursorUtils.isCursorVisible` 做 300 ms 闪烁光标。
- `gui/components/TextCursorUtils.java`（新增 22 行）：`drawInsertCursor`（1 px 宽竖线）、`drawAppendCursor`（画 `_`）、`isCursorVisible`（`time / 300 % 2 == 0`）。
- `GuiEventListener.preeditUpdated(@Nullable PreeditEvent)` 默认返回 false；`ContainerEventHandler` 转发给聚焦元素；`KeyboardHandler` 在 `InputConstants.setupKeyboardCallbacks` 里注册新的预编辑回调并新增 `preeditCallback`；`EditBox`、`MultiLineEditBox`、`AbstractSignEditScreen` 在事件到来时创建 overlay。
- `GuiGraphics` 增加 `setPreeditOverlay` 与 `renderDeferredElements(mouseX, mouseY, a)` 的绘制；`Screen` 传入鼠标坐标。
- 配套新资源：`textures/gui/sprites/widget/preedit.png` + `.mcmeta`（nine_slice 200×20、border 1）。这是新增内容，旧包不会引用（[README.md](README.md) §2.3）。

## 2 帧计时拆分

`DeltaTracker.advanceTime(currentMs, shouldAdvanceGameTime)` 被拆成公开的 `advanceGameTime` 与 `advanceRealTime`；`Minecraft` 把 fps 统计、GPU 利用率采样移进 `renderFrame(boolean renderLevel)`，只在需要时推进游戏时间。

## 3 声音设备跟踪

- 新增 `sounds/DeviceTracker.java` 接口（`currentDevices`/`tick`/`forceRefresh`），由 `Library.createDeviceTracker()` 创建。
- `SoundEngine` 用 `deviceTracker` 取代原来的 `AtomicReference<DeviceCheckState>` 与 1 秒轮询时间戳；设备丢失时调用 `forceRefresh`。
- `Options.DEFAULT_SOUND_DEVICE` 改为 private，新增公开的 `Options.isSoundDeviceDefault(String)`（`deviceName.equals("")`）；这是 `options.txt` 的行为，不是资源包。

## 4 其他

- `Minecraft`：`TinyFileDialogs.tinyfd_messageBox` 换成 `MessageBox.error`；`pickBlock` 改名 `pickBlockOrEntity`；`renderFrame` 重构；`level` 置空时机调整。
- `ChatComponent.openScreen` 去掉 `chatAbilities` 参数（`ChatScreen`、`InBedChatScreen` 同步）。
- `EntityRenderer.submitNameTag` → `submitNameDisplay`，并在 100 格内把 `entity.belowNameDisplay()` 作为 `scoreText` 画在名牌下方（`EntityRenderState` 增加字段）。
- `Camera.getCameraEntityPartialTicks(DeltaTracker)` 抽取；`SectionRenderDispatcher` 在空层集合时也构造 `CompiledSectionMesh`（保留半透明排序视角）；`GuiGraphics`/`Screen` 的延迟绘制参数化。
- `data/models/BlockModelGenerators.java`：方块家族映射新增 `Variant.COBBLED → fullBlockVariant`。这是数据生成器（生成原版模型），不是资源包加载路径。
- 玩家 avatar：`AvatarRenderer`、`AbstractClientPlayer`、`AvatarRenderState`、`ClientAvatarEntity` 各减少约 20 行状态/渲染代码；`DebugEntryDetailedMemory` 新增 F3 详细内存条目；`GameNarrator` 小改。

## 5 与资源格式的关系

以上都没有改变资源包的查找路径、JSON Schema、元数据段或纹理加载规则；唯一新增的资源是 IME 预编辑 sprite，属于新增内容。迁移代码不需要任何改动。
