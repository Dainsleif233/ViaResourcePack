# 方块实体渲染器：接口新增相机位置

> 对应补丁：`BlockEntityRenderer`（patch:1236-1247）、`BlockEntityRenderDispatcher`（:1198-1235）、`BeaconRenderer`（:1109-1157），以及 21 个具体渲染器的签名同步（共 24 个文件）。
> 结论：**不涉及任何资源路径或资源格式**，资源包无需迁移。

## 1. 接口变化

```java
// 旧
void render(T blockEntity, float f, PoseStack poseStack, MultiBufferSource multiBufferSource, int i, int j);
// 新
void render(T blockEntity, float f, PoseStack poseStack, MultiBufferSource multiBufferSource, int i, int j, Vec3 vec3);
```

`BlockEntityRenderDispatcher.setupAndRender` 相应多传一个 `this.camera.getPosition()`（patch:1227-1234），所以 `Vec3` 是相机在世界中的位置。

## 2. 受影响文件

| 类别 | 文件 |
| --- | --- |
| 接口与调度 | `BlockEntityRenderer`、`BlockEntityRenderDispatcher` |
| 真正使用参数 | `BeaconRenderer`（用 `vec3.subtract(blockEntity.getBlockPos().getCenter()).horizontalDistance()` 算距离） |
| 只把参数往下传 | `TestInstanceRenderer`（`this.beacon.render(...)` 与 `this.box.render(...)`） |
| 只加参数与 import | `AbstractSignRenderer`、`BannerRenderer`、`BedRenderer`、`BellRenderer`、`BlockEntityWithBoundingBoxRenderer`、`BrushableBlockRenderer`、`CampfireRenderer`、`ChestRenderer`、`ConduitRenderer`、`DecoratedPotRenderer`、`EnchantTableRenderer`、`LecternRenderer`、`PistonHeadRenderer`、`ShulkerBoxRenderer`、`SkullBlockRenderer`、`SpawnerRenderer`、`TheEndGatewayRenderer`、`TheEndPortalRenderer`、`TrialSpawnerRenderer`、`VaultRenderer` |

`TheEndGatewayRenderer` 是 `super.render(..., vec3)` 转发，其余只是签名。

## 3. BeaconRenderer 的行为变化

```java
public static final int MAX_RENDER_Y = 1024;          // → 2048
public static final float SOLID_BEAM_RADIUS = 0.2F;    // 新常量
public static final float BEAM_GLOW_RADIUS = 0.25F;    // 新常量
private static final float BEAM_SCALE_THRESHOLD = 96.0F;
// render(...):
float g = (float)vec3.subtract(blockEntity.getBlockPos().getCenter()).horizontalDistance();
float h = Math.max(1.0F, g / 96.0F);
...
renderBeaconBeam(..., 0.2F * h, 0.25F * h);            // 旧：固定 0.2F / 0.25F
// getViewDistance(): 256 → Integer.MAX_VALUE
```

即信标光束的最大高度翻倍、随水平距离变粗、且不再受 256 格视距限制。贴图路径 `textures/entity/beacon_beam.png`（`BEAM_LOCATION`）没有变化。

## 4. 对资源包的意义

- 没有任何资源名、资源类型或解析规则变化；旧包不需要迁移，也不会因此加载失败。
- 唯一可见影响是渲染行为（光束更远更粗），属于原版引擎变化，不属于「旧包内容的定义变更」，红线 12–14 都不触发。
