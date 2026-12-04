# 盔甲纹饰谓词、Creaking Heart 属性与图集

> 依据：`refer/diff/42-43.patch` 的 `ModelLayers`（:2840-2890）等 Java 段；1.21.3 / 24w44a 客户端 JAR 的 `assets/`、`data/` 逐文件 sha1 比对；`models/item/*.json`、`blockstates/creaking_heart.json`、`atlases/*.json`、`lang/*.json` 的逐键 diff。

## 1. 盔甲纹饰 `trim_type` 谓词整体除以 10

### 1.1 现象

25 个物品模型（`chainmail/diamond/golden/iron/leather/netherite` 的 `boots/chestplate/helmet/leggings` 共 24 个 + `turtle_helmet`）的 `overrides[].predicate.trim_type` 全部变化：

| 旧值 | 新值 |
| --- | --- |
| 0.1 … 0.9（9 档） | 0.01 … 0.09 |
| 1.0 | 0.1 |
| （无） | 0.11（resin，新增 overrides 条目） |

### 1.2 根因在 data 侧

`data/minecraft/trim_material/*.json` 的 `item_model_index` 同步除以 10：

| 材质 | 1.21.3 | 24w44a |
| --- | --- | --- |
| quartz | 0.1 | 0.01 |
| iron | 0.2 | 0.02 |
| netherite | 0.3 | 0.03 |
| redstone | 0.4 | 0.04 |
| copper | 0.5 | 0.05 |
| gold | 0.6 | 0.06 |
| emerald | 0.7 | 0.07 |
| diamond | 0.8 | 0.08 |
| lapis | 0.9 | 0.09 |
| amethyst | 1.0 | 0.1 |
| resin | （无） | 0.11 |

`ItemProperties.TRIM_TYPE` 把该组件值喂给谓词，因此 assets 侧的阈值必须跟着缩放，否则旧阈值几乎全部落空（唯一巧合是旧 0.1 与新 amethyst 0.1 相等 ⇒ 紫水晶纹饰会显示成旧的石英纹饰模型）。落空时物品只是没有纹饰覆写，回落到基础模型，不报错。

注意：`trim_material` 位于 `data/`，是服务端/数据包侧；客户端资源包能改的是 `assets/minecraft/models/item/*.json` 里的阈值。

### 1.3 迁移判定

能。对 `overrides[].predicate.trim_type` 做 `v / 10`（保序、幂等可判），或只映射旧的 10 个官方值。新增 resin 条目属下一条 overrides，按红线 12 不补。

**项目落地（已实现）**：`scaleTrimTypePredicates43` 只处理 `TRIM_ITEM_MODELS_43` 里 25 个原版物品模型，用 `BigDecimal.movePointLeft(1)` 缩放 `trim_type`（避免 0.3/10 的二进制误差），其它谓词（含 `damage`、`custom_model_data`）原样保留；有缩放才写回并告警，告警里注明 resin 0.11 未补。

## 2. `creaking_heart` blockstate 属性改名

### 2.1 旧新对照

| 1.21.3 变体键 | 模型 | 24w44a 变体键 | 模型 |
| --- | --- | --- | --- |
| `axis=x,creaking=active` | `creaking_heart_active_horizontal` x90 y90 | `active=true,axis=x` | `creaking_heart_active_horizontal` x90 y90 |
| `axis=x,creaking=dormant` | `creaking_heart_active_horizontal` x90 y90 | 同上 | 同上 |
| `axis=x,creaking=disabled` | `creaking_heart_horizontal` x90 y90 | `active=false,axis=x` | `creaking_heart_horizontal` x90 y90 |
| `axis=y,creaking=active` | `creaking_heart_active` | `active=true,axis=y` | 同 |
| `axis=y,creaking=dormant` | `creaking_heart_active` | 同上 | 同 |
| `axis=y,creaking=disabled` | `creaking_heart` | `active=false,axis=y` | 同 |
| `axis=z,creaking=*` | 同 x 的镜像 | `active=*,axis=z` | 同 |

即 `creaking` 三值枚举变成布尔 `active`：`active` 与 `dormant` → `true`，`disabled` → `false`。

### 2.2 不迁移会发生什么

`VariantSelector` 对未知属性名/未知属性值抛错，`BlockStateModelDispatcher` 捕获后记一次日志，方块回退 `missingModel`（紫黑格）。包能加载，画面坏。旧文件若保留而 43 原版文件仍存在，旧包是覆盖原版 ⇒ 直接生效。

### 2.3 迁移判定

能。解析 `variants` 的键（逗号分隔的 `k=v`），把 `creaking` 换成 `active`，按上表映射值，重排键序（43 是 `active,axis` 字母序）；`multipart` 的 `when` 同法处理。只碰原版命名空间精确路径 `assets/minecraft/blockstates/creaking_heart.json`。

**项目落地（已实现）**：`rewriteCreakingHeartProperties43` 用 `fold` 精确比对 `assets/minecraft/blockstates/creaking_heart.json`；`variants` 键拆分重排，`multipart` 的 `when` 递归处理 `OR`/`AND` 列表与直接的 `{"creaking": value}`；`active`/`dormant` → `true`，`disabled` → `false`；有改动才写回并告警。

## 3. 图集与语言

- `atlases/armor_trims.json`：`sources[0].permutations` 新增 `resin: trims/color_palettes/resin`，其余逐键相同。
- `atlases/blocks.json`：`sources[6].permutations.resin` 同样新增。
- `lang/en_us.json`：6972 → 7000 键，+29 −1（删除 `subtitles.entity.creaking.angry`），无值改写。
- `lang/deprecated.json`：`removed` 232 → 238，`renamed` 34 → 34。

三者都是纯新增（或原版内部清理），旧包覆写不会失效，红线 12 不补齐。

## 4. 其它资产变更（美术 / 常量可见性）

`textures/block/{bricks,chiseled_nether_bricks,cracked_nether_bricks,nether_bricks,red_nether_bricks,creaking_heart_top}.png`、`textures/entity/{signs/pale_oak,signs/hanging/pale_oak,slime/magmacube}.png`、`textures/gui/container/brewing_stand.png`、`textures/gui/sprites/toast/system.png`、`textures/item/pale_oak_{chest_boat,hanging_sign,sign}.png` 只是重画。`SkyRenderer.END_SKY_LOCATION`、`WorldBorderRenderer.FORCEFIELD_LOCATION` 由 private 改 public、`PostChain` 的局部变量重命名，都不改变资源路径。
