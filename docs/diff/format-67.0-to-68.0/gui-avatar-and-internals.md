# GUI、Avatar 与内部重构（68.0）

> 依据 `refer/diff/67.0-68.0.patch` 的文件清单与已读 hunk；行号为补丁原文行号。本文件只记录与资源包相关的边界判定，不逐条复述内部重构。

## 1. GUI 与输入

- 规模：`gui/**` 83 个文件、`input/**` 7 个、根目录 6 个（`KeyMapping`、`KeyboardHandler`、`Minecraft`、`MouseHandler`、`Options`、`ToggleKeyMapping`）。
- 输入事件改为 record：`KeyEvent` 是新增的 `public record KeyEvent(int key, int scancode, int modifiers) implements InputWithModifiers`（`patch:6457`），`MouseButtonEvent`、`MouseButtonInfo`、`CharacterEvent` 同批整理（`patch:6470` 起）。
- 回调签名随之改为事件对象：`AbstractWidget.onClick(MouseButtonEvent, boolean)`、`onRelease(MouseButtonEvent)`、`onDrag(MouseButtonEvent, double, double)`、`mouseClicked(MouseButtonEvent, boolean)`（`patch:1837` 起的 hunk）。
- `Screen`（`patch:3528`）等界面同步改写。
- **资源包判定**：没有任何纹理／模型／字体 ID 变化，纯内部 API 重构，不需要迁移。

## 2. 方块实体渲染器与 render state

- `renderer/blockentity/**` 大量拆出 `state/*`（本补丁新增／改写 47 个 state 文件），渲染器改为先收集 render state 再提交；`BlockEntityRenderers` 的注册签名同步变化（`patch:16548`）。
- 胸箱材质选择从 `Sheets.chooseMaterial(BlockEntity, ChestType, boolean)` 移到 `ChestRenderState.ChestMaterialType`（`Sheets.java` `patch:15470`、`ChestRenderState` `patch:18796`），但材质常量（`CHEST_LOCATION`、`ENDER_CHEST_LOCATION`、铜箱系列等）和纹理路径没有改。
- **资源包判定**：纹理 ID 不变，不需要迁移。

## 3. 玩家皮肤与 Avatar 渲染

- `PlayerRenderer`（`patch:20096`）与 `PlayerRenderState`（`patch:20464`）删除，换成 `AvatarRenderer`（`patch:19803`）、`AvatarRenderState`（`patch:20417`），并新增 `entity/ClientAvatarEntity`、`ClientAvatarState`、`ClientMannequin`（`patch:1436`）。
- `PlayerSkin.Model` 枚举从 `net.minecraft.client.resources` 移到 `net.minecraft.world.entity.player.PlayerModelType`；`DefaultPlayerSkin`（`patch:20734`）、`SkinManager`（`patch:20840`）只是跟随改名。
- 默认皮肤路径不变：`textures/entity/player/{slim,wide}/<name>.png`（例如 `patch:20762`/`patch:20780` 的 `steve.png`）。
- **资源包判定**：皮肤的路径、尺寸与模型类型语义都不变，不需要迁移。

## 4. 模型与 LayerDefinitions

- `LayerDefinitions.java`（`patch:6793`）只有 husk／husk baby 的盔甲层把 `meshTransformer` 应用到 `armorModelSet`，没有 `LayerDefinition.create(mesh, w, h)` 的增删，也没有画布尺寸变化。
- `CopperGolemModel`（`patch:6532`）等只调整盒体坐标（`addBox` 的位置与厚度），`texOffs` 的 UV 坐标不变。
- `ModelPart`／`CubeDefinition` 的改动是模型内部 API。
- **资源包判定**：不需要迁移。

## 5. 声音、动画、多人

- `SoundEngine`（`patch:20881`）、`SoundEngineExecutor`：内部线程与流式缓冲重构。
- `animation/AnimationChannel`、`Keyframe`、`KeyframeAnimation`（`patch:1253` 起）：实体动画（数据包）的解析重构，不是资源包格式。
- `ClientPacketListener`（`patch:7232`）等是网络侧同步改名。

## 6. 迁移结论

| 项 | 判定 |
|---|---|
| GUI／输入 | 无迁移 |
| 方块实体渲染器与 render state | 无迁移 |
| 玩家皮肤／Avatar | 无迁移 |
| 模型与 LayerDefinitions | 无迁移 |
| 声音／动画／多人 | 无迁移 |
