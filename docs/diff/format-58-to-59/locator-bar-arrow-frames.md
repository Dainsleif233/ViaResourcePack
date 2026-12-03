# 定位条箭头图集：14×5 横向双帧 → 7×10 纵向双帧

本页记录 Format 58 → 59 唯一一处需要动手的资源包改动：`assets/minecraft/textures/gui/sprites/hud/locator_bar_arrow_up.png`、`locator_bar_arrow_down.png` 及其 `.mcmeta`。结论是**可无损等价迁移（可做）**——两版两帧像素逐点相同，只是排布方向与动画驱动位置变了。

## 1. 双版本实测数据

| 项目 | 25w17a（格式 58） | 25w18a（格式 59） |
| --- | --- | --- |
| `locator_bar_arrow_up.png` | **14×5**，4344 字节 | **7×10**，86 字节 |
| `locator_bar_arrow_down.png` | **14×5**，4116 字节 | **7×10**，85 字节 |
| PNG 形态 | colortype 4（灰度+alpha）、bitdepth 8 | colortype 4、bitdepth 8（**不变**） |
| `.mcmeta` | `{"gui":{"scaling":{"type":"tile","width":14,"height":5}}}` | `{"animation":{"frames":[{"index":0,"time":10},{"index":1,"time":4}],"height":5}}` |
| 帧数来源 | Java 常量（`ARROW_ANIMATION_FRAMES = 2`） | 边车 `animation` |
| 选帧方式 | Java 传 `u = j`，`j = arrowAnimationTicks % 14.0F > 9.0F ? 7 : 0` | 图集动画按 `height: 5` 纵向切帧 |
| 绘制调用 | `blitSprite(GUI_TEXTURED, arrow, 14, 5, j, 0, x, y, 7, 5)` | `blitSprite(GUI_TEXTURED, arrow, x, y, 7, 5)` |
| 绘制目标尺寸 | **7×5** | **7×5** |

补丁侧对应：`LOCATOR_BAR_ARROWS` 映射表与三个 `ARROW_ANIMATION_*` 常量被删除（[refer/diff/58-59.patch:2165-2178](../../../refer/diff/58-59.patch#L2165-L2178)），新增 `LOCATOR_BAR_ARROW_UP/DOWN` 两个 `ResourceLocation` 常量与 `ARROW_PADDING = 1`；绘制改为不带 `u/v` 参数的 7×5 blit（[:2233](../../../refer/diff/58-59.patch#L2233)）。

## 2. 逐像素比对（判定「可无损迁移」的关键证据）

把旧 14×5 按**左 7×5 / 右 7×5**切开，把新 7×10 按**上 7×5 / 下 7×5**切开，逐点比较（脚本用纯 Python 手写 zlib + PNG 反滤波，不经任何图像库）：

```
locator_bar_arrow_up.png
  old 14x5 ct4 bd8 ch2  | new 7x10 ct4 bd8 ch2
  frame0 equal: True   frame1 equal: True
locator_bar_arrow_down.png
  old 14x5 ct4 bd8 ch2  | new 7x10 ct4 bd8 ch2
  frame0 equal: True   frame1 equal: True
```

新 `up` 的十行原始字节（每像素 2 通道，灰度+alpha）：

```
frame0 (y=0..4)
  0000000000000000000000000000
  0000000000ff00ff00ff00000000
  000000ffffffffffffff00ff0000
  00ffffffffffffffffffffff00ff
  00ff00ff00ff00ff00ff00ff00ff
frame1 (y=5..9)
  0000000000ff00ff00ff00000000
  000000ffffffffffffff00ff0000
  00ffffffffffffffffffffff00ff
  00ff00ff00ff00ff00ff00ff00ff
  0000000000000000000000000000
```

两帧的差异只是**整行上移一行**（帧 0 顶行为空、帧 1 底行为空），这正是原版箭头的上下浮动动画。`down` 是同一组行的反向排列。**没有任何像素被重画、缩放或补边**，所以这是一次纯粹的布局重排。

## 3. 两种失败形态（不迁移时旧包会发生什么）

### 3.1 只覆写 png、不覆写 `.mcmeta`（最常见）

新边车声明 `animation.height = 5`，套在旧 14×5 图上：

- 图集把 14×5 按 `height: 5` 切成 **1 帧**（14×5），边车却要求 `index 1`；
- 越界帧被丢弃，日志出现 `Invalid frame index on sprite {} frame {}: {}`（该字符串实测存在于 25w18a 的 `hnu.class` 常量池）；
- 只剩帧 0 且它的宽是 14，绘制时被压进 `7×5` 矩形 ⇒ **左右两张箭头被横向压扁叠在一起、无动画**。

### 3.2 png 与旧 `tile` 边车都覆写

`{"gui":{"scaling":{"type":"tile","width":14,"height":5}}}` 让精灵始终是 14×5 单帧，绘制同样压进 7×5 ⇒ **横向压扁、无动画**，但**不报错**（这条是静默失效，比 3.1 更难被作者发现）。

### 3.3 只覆写 `.mcmeta`、不改 png

旧 14×5 图按 `height: 5` 切成 1 帧，缺 `index 1` ⇒ 与 3.1 相同的越界日志 + 压扁。

## 4. 等价迁移规则

前提：58 的合法设计就是「两张 7×5 横向并排」，因为 Java 正是在 `u = 0` / `u = 7` 两处裁剪同一张 14×5 图。所以拆半纵堆对任何作者素材都是保真变换。

```text
for name in (up, down):
    png   = assets/minecraft/textures/gui/sprites/hud/locator_bar_arrow_<name>.png
    meta  = png + ".mcmeta"

    if png 不存在:              continue            # 不凭空造
    if meta 已是 animation 形式: continue            # 作者已按新格式写好, 不动
    if dims(png) != 14x5:       保留 + 警告; continue # 作者已自行改过形状, 不猜
    if meta 是 tile 且非 14x5:   保留 + 警告; continue # tile 参数与图不符, 语义不明

    new = 7x10 画布
    new[0..6, 0..4] = old[0..6, 0..4]   # 左半 → 上
    new[0..6, 5..9] = old[7..13, 0..4]  # 右半 → 下
    # 逐像素原样搬运, 不重采样、不改 alpha

    两边(up/down)全部成功后再原子替换 png 与 meta
    meta = {"animation":{"frames":[{"index":0,"time":10},{"index":1,"time":4}],"height":5}}
```

**为什么时间表可以直接照抄**：58 的 `ticks % 14 > 9` 意味着帧 0 显示 `0..9`（10 刻）、帧 1 显示 `10..13`（4 刻），周期 14；与 59 边车的 `time: 10 / 4` 逐刻相同。不存在「时序也变了」的次级缺口。

**只需在 59 节点做一次**：25w19a 的箭头 png 与 25w18a 字节完全相同（86/85 字节），60 边界不再触碰这三张图。

## 5. 与相邻边界的衔接

| 边界 | 对这三张图做了什么 |
| --- | --- |
| 56 → 57 | 无（此时箭头还是 14×5 + Java 切帧，`ARROW_*` 常量在 58 已存在） |
| 57 → 58 | 定位条整体重做：`locator_bar_player` 失去消费者、新增 `locator_bar_dot/*` 五个 9×9 精灵；箭头仍是 14×5，但改由 `LOCATOR_BAR_ARROWS` 映射表 + `14,5,j,0` 参数绘制 |
| **58 → 59** | **14×5 → 7×10、边车 tile → animation（本页）** |
| 59 → 60 | 无变化（字节相同） |
