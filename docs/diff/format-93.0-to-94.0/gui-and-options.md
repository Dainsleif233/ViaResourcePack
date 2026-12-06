# GUI、选项与输入（93.0 → 94.0）

对资源包没有直接影响：本节点 `assets/` 里没有 GUI 精灵、字体或音效的变化，这一篇只记录源码层面的重构，供以后核对。

## 1. 世界/多人选项合并

- 新增 `gui/screens/WorldOptionsScreen.java`（598 行）：`extends Screen implements HasGamemasterPermissionReaction, HasDifficultyReaction`。标题 `options.worldOptions.title`，分 `options.worldOptions.general.title` 与 `options.worldOptions.multiplayer.title` 两段。
- 它包含：游戏规则按钮、难度（内部 `record DifficultyButtons(LayoutElement layout, CycleButton<Difficulty> difficultyButton, LockIconButton lockButton, Level level)`）、游戏模式、允许命令、限制页面、多人范围、LAN 端口（`PORT_LOWER_BOUND = 1024`、`PORT_HIGHER_BOUND = 65535`、`lanServer.port`、`lanServer.port.invalid`）、访客命令权限与 `menu.multiplayerOptions.applyChanges`。
- `port` 初值是 `HttpUtil.getAvailablePort()`；`publish` 失败提示 `commands.publish.failed`，成功按范围提示 `menu.multiplayerOptions.publish.started.lan`（带端口）或 `...started.online`，停止时 `menu.multiplayerOptions.publish.stopped`。
- 删除：`gui/screens/MultiplayerOptionsScreen.java`（289 行）、`gui/screens/options/WorldOptionsScreen.java`（146 行）、`gui/screens/options/DifficultyButtons.java`（77 行）。
- `PauseScreen`：`MULTIPLAYER_OPTIONS` → `WORLD_OPTIONS`（`options.worldOptions.button`）；只在 `minecraft.level != null` 时给出 `OPTIONS` 与 `WORLD_OPTIONS` 两个按钮（原来按 `hasSingleplayerServer()` 分支）。
- `OptionsScreen`：去掉 `inWorld` 参数与 `WorldOptions` 按钮，不再实现 `HasGamemasterPermissionReaction`，在线按钮始终显示。`TitleScreen` 与 `PauseScreen` 改成 `new OptionsScreen(this, options)`。

## 2. 权限模型（IntegratedServer）

- `publishServer(MultiplayerScope scope, boolean allowCommands, int port)`；删除 `gameTypeForOtherPlayers`、`commandsAllowedForOtherPlayers`、`setGameTypeForOtherPlayers`、`setCommandsAllowedForOtherPlayers`、`updateCommandsAllowedForOtherPlayers`、`updatePermissionAndChatAbilities`。
- 新字段 `guestCommandAccess` 与 `getGuestCommandAccess()` / `setGuestCommandAccess(boolean)`；`setGuestCommandAccess` 调 `updatePermissions()` 与 `updateGameModeBasedOnPermission()`。
- `enforceGameTypeForPlayers(@Nullable GameType)` 返回 `int`；`updateGameModeBasedOnPermission()` 只对没有 `Permissions.COMMANDS_GAMEMASTER` 的玩家 `setGameMode(worldData.getGameType())`。
- `getProfilePermissions(NameAndId)`：单人主玩家且是 op → `LevelBasedPermissionSet.OWNER`；其他玩家看 `getCustomPermissionLevel()`（允许命令时 `guestCommandAccess ? GAMEMASTER : ALL`）；否则 `super`。
- `getForcedGameType()` 改用 `worldData.getGameType()`；`setWorldAllowCommands` 同时刷新权限与游戏模式。

## 3. 视频设置

`VideoSettingsScreen`：只有 `window.supportsExclusiveFullscreen()` 为真时才添加 `exclusiveFullscreen` 选项与「独占全屏模式」的大按钮；`displayOptions(options, supportsExclusiveFullscreen)` 用列表拼装，顺序为帧率、垂直同步、失焦帧率、GUI 缩放、全屏、（独占全屏）、伽马、图形后端。

## 4. 输入与 IME

- 新增 `input/IMECandidatesEvent(List<String> candidates, int selectedCandidate, boolean horizontal)` 与 `fromSdl(PointerBuffer candidates, int numCandidates, int selectedCandidate, boolean horizontal)`；`KeyboardHandler` 增加 `textEditingCandidates` / `getIMECandidates`，`IMEPreeditOverlay` 负责渲染候选词（81 行）。
- `InputWithModifiers` 删掉 `NOT_DIGIT` 与 `getDigit()`；数字键统一改用 `InputConstants.getKey(event).getNumericKeyValue()`（`KeyboardHandler` 的性能圆环、`TabNavigationBar` 的数字标签）。
- `InputQuirks.isMacQuitShortcutDown()`：`ON_OSX && (SDLKeyboard.SDL_GetModState() & 3072) != 0 && (InputConstants.isKeyDown(20) || InputConstants.isKeyDown(26))`。
- `Options.quitShortcuts`：默认 `false`，写入 `options.txt` 的 `quitShortcuts`，变更时调 `Window.setQuitShortcuts`；`ControlsScreen` 增加这个选项。
- `KeyboardHandler`：线框模式不可用时拒绝开启（`RenderSystem.isWireframeAvailable()`，提示 `Unable to enable WireFrame`）。

## 5. 其它

- `PresenceHandler`：`postPresence` 捕获异常并 `LOGGER.warn("Failed to post presence {}", status, e)`；`isPresenceSharingDisabled()` 抽出；`sendOfflinePresence()` 在 `Minecraft` 关闭流程里先于 `remoteFriendListUpdateHandler.close()` 调用。
- `invulnerableTime` → `damageCooldownTime`（`LocalPlayer` 的 10/20 与 `Hud` 的血条闪烁判断）。
- `AbstractSignEditScreen`：`this.text.setColor(currentText.getColor()).setTextGlowing(currentText.hasGlowingText())`。
- `ClientSuggestionProvider.suggestRegistryElements` 变泛型 `<E>` 并接受 `Predicate<E> filter`。
- `ScrollableLayout.getScrollAmount()`；`AbstractSelectionList.INWORLD_MENU_LIST_BACKGROUND` 变 `public`；`GuiItemAtlas` 的 clear 多传一个深度参数 `0`；`Minecraft` 提前 `setIcon` 并 `pumpEvents`；`TabNavigationBar` 的数字标签。
- `EquipmentAssetProvider` 用 `TrimMaterials.COPPER` 等资源键替换 `Palette.*.id()`；`DebugEntrySimplePerformanceImpactors` 显示 `Terrain Rendering: multidraw/naive`。
