# GUI 界面重构：social interactions → friends / player interactions

## 1. 源码证据

- 223 个补丁文件里有 105 个在 `net/minecraft/client/gui/` 下：`FriendsButton`、`PlayerFaceWidget`、`PlayerSkinWidget`、`TabNavigationBar`、`ScaledWidgetSprites`、`LoadingButton`、`AbstractCycleButton` 等组件，以及 `Gui` / `Hud` / `GuiGraphicsExtractor`。
- 旧的社交交互界面语言键不再被代码使用，新界面使用 `gui.friends.*`、`gui.player_interactions.*`、`gui.player_options.*`、`menu.other_players`、`key.otherPlayers`。
- 根包新增 `PresenceSharing`（`net/minecraft/client/PresenceSharing.java`），对应 `options.sharePresence.*` 键。

## 2. JAR 资产事实（assets/ 全量差分）

### 2.1 删除（8 个）

| 路径 | 说明 |
| --- | --- |
| `textures/gui/sprites/friends/loading.png` + `.png.mcmeta` | 加载动画精灵 |
| `textures/gui/sprites/friends/remove.png` | 好友移除图标 |
| `textures/gui/sprites/pause_menu/social_interactions.png` | 暂停菜单按钮图标 |
| `textures/gui/sprites/toast/social_interactions.png` | 提示图标（与上一个内容相同） |
| `textures/gui/sprites/friends/button.png.mcmeta`、`button_disabled.png.mcmeta`、`button_highlighted.png.mcmeta` | 仅边车，对应 png 仍在 |

### 2.2 新增（16 个 GUI 精灵）

- `friends/`：`background_light.png`、`presence_all.png`、`presence_limited.png`、`presence_none.png`、`profile.png`、`profile_highlighted.png`、`sort_alphabetical.png`、`sort_presence.png`、`tab.png.mcmeta`、`tab_highlighted.png.mcmeta`、`tab_selected.png`、`tab_selected.png.mcmeta`
- `pause_menu/feedback.png`、`pause_menu/other_players.png`
- `widget/loading.png` 及其动画边车 `widget/loading.png.mcmeta`

### 2.3 更改（2 个）

- `friends/background.png`（173 → 173 字节，内容不同）
- `friends/friends.png`（219 → 166 字节）

## 3. 内容对照：不是改名

| 旧路径（sha1） | 新路径（sha1） | 结论 |
| --- | --- | --- |
| `friends/loading.png`（`d3b78788…`） | `widget/loading.png`（`b23de692…`） | 内容不同，不是搬移 |
| `pause_menu/social_interactions.png`（`12d6a391…`） | `pause_menu/other_players.png`（`fb549c05…`） | 内容不同，不是搬移 |
| `toast/social_interactions.png`（`12d6a391…`，与上者相同） | 无对应新增 | 直接退役 |

## 4. 边车 `.mcmeta`

- 被删的 `friends/button*.png.mcmeta` 内容都是 `{"gui": {"scaling": {"type": "nine_slice", "width": 200, "height": 20, "border": 3}}}`；新增的 `friends/tab.png.mcmeta` **内容完全相同**，`tab_selected.png.mcmeta` 是同样的九宫格但 `border: 1`。
- `widget/loading.png.mcmeta` 是动画：`{"animation": {"width": 5, "height": 2, "frametime": 6}}`。
- 判定：对应 png 被删的边车随 png 一起删；`button*.png` 仍在被使用，边车仍有消费者（九宫格缩放仍会生效）→ **不删**，只记录原版布局不再需要它。

## 5. 语言键

`en_us.json` 8564 → 8651 键：**0 个删除、87 个新增**。新增键分三类：

- 新内容：`block.minecraft.icicle`、`entity.minecraft.frostbite`、`effect.minecraft.freezing`、`subtitles.entity.frostbite.*` 等。
- 新界面：`gui.friends.*`、`gui.player_interactions.*`、`gui.player_options.*`、`gui.loading`、`key.otherPlayers`、`menu.other_players*`、`multiplayer.other_players.not_available`、`options.sharePresence.*`、`tutorial.other_players.*`。
- 举报草稿：`gui.abuseReport.draft.*`、`menu.disconnect.draft_report.tooltip`。

旧键（如 `gui.socialInteractions.*`）一个都没删，只是不再被代码使用。语言文件覆写属于作者文案，不属于结构迁移 → 不处理。

## 6. 迁移判定汇总

| 项 | 判定 |
| --- | --- |
| 4 个被删 png（+ 同名边车） | 包里有就删（红线 13「删」） |
| 3 个 `button*.png.mcmeta` | 保留（png 仍被消费） |
| 16 个新增精灵、2 个改动精灵 | 不处理（红线 12 / 美术更新） |
| 语言键 | 不处理 |
