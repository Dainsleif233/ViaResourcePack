# GUI 槽位贴图迁移（1.21.3 → 24w44a）

本文是 [format-42-to-43](../README.md) 的子文档，专讲本边界唯一有资源语义的资产主线：**槽位贴图从 `textures/item/` 与 `textures/gui/sprites/container/{horse,loom}/` 迁到 `textures/gui/sprites/container/slot/`**。25 个旧文件全部失去消费者，27 个新文件里有 19 个是字节级搬家、6 个是「槽底 + 图标」重组、2 个是全新内容。

## 核心结论

1. **19 张 `item/empty_*` 与 `container/slot/*` 逐字节相同，是纯搬家。** 一对一 sha1 比对 **19/19 全匹配、零失配**，复制即可保住旧包自定义图标。
2. **6 张 horse/loom 槽位不能重命名等价，但可以无损重建。** 旧图 = 通用槽底 `container/slot.png` 上合成新版 16×16 图标，horse 三张按 (1,1) 内缩、loom 三张先 `crop(1,1,17,17)`，**实测像素 diff 均为 0**。
3. **`brewing_fuel` 与 `potion` 是新内容，不迁移。** 1.21.3 的 `fuw.class`（BrewingStandScreen）只读 `container/brewing_stand/{fuel_length,brew_progress,bubbles}`，这两个 id 凭空出现，属红线 12。
4. **删除必须按精确文件名，不能按目录。** `container/horse/` 在 24w44a 仍有 `chest_slots` 存活（`fvg.class` 在读），按目录删会误伤。
5. **旧 id 在 24w44a 全类 0 命中。** `item/empty_slot` 与 `item/empty` 在整个 24w44a 客户端常量池里一次都没出现，`textures/item/empty*` 文件也全部消失——这是彻底的 B 类删除，没有「部分存活」的余地。

## 1. 25 个被删资源与它们的旧消费者

| 旧路径（`assets/minecraft/` 下） | 尺寸 | 1.21.3 消费类 | 24w44a 对应 id |
| :--- | :--- | :--- | :--- |
| `textures/item/empty_armor_slot_helmet.png` | 16×16 | `cyv.class` | `container/slot/helmet` |
| `textures/item/empty_armor_slot_chestplate.png` | 16×16 | `cyv.class` | `container/slot/chestplate` |
| `textures/item/empty_armor_slot_leggings.png` | 16×16 | `cyv.class` | `container/slot/leggings` |
| `textures/item/empty_armor_slot_boots.png` | 16×16 | `cyv.class` | `container/slot/boots` |
| `textures/item/empty_armor_slot_shield.png` | 16×16 | `cyv.class` | `container/slot/shield` |
| `textures/item/empty_slot_amethyst_shard.png` | 16×16 | `cyv.class` | `container/slot/amethyst_shard` |
| `textures/item/empty_slot_axe.png` | 16×16 | `cyv.class` | `container/slot/axe` |
| `textures/item/empty_slot_diamond.png` | 16×16 | `cyv.class` | `container/slot/diamond` |
| `textures/item/empty_slot_emerald.png` | 16×16 | `cyv.class` | `container/slot/emerald` |
| `textures/item/empty_slot_hoe.png` | 16×16 | `cyv.class` | `container/slot/hoe` |
| `textures/item/empty_slot_ingot.png` | 16×16 | `cyv.class` | `container/slot/ingot` |
| `textures/item/empty_slot_lapis_lazuli.png` | 16×16 | `cyv.class` + `cty.class` | `container/slot/lapis_lazuli` |
| `textures/item/empty_slot_pickaxe.png` | 16×16 | `cyv.class` | `container/slot/pickaxe` |
| `textures/item/empty_slot_quartz.png` | 16×16 | `cyv.class` | `container/slot/quartz` |
| `textures/item/empty_slot_redstone_dust.png` | 16×16 | `cyv.class` | `container/slot/redstone_dust` |
| `textures/item/empty_slot_shovel.png` | 16×16 | `cyv.class` | `container/slot/shovel` |
| `textures/item/empty_slot_sword.png` | 16×16 | `cyv.class` | `container/slot/sword` |
| `textures/item/empty_slot_smithing_template_armor_trim.png` | 16×16 | `fvz.class` | `container/slot/smithing_template_armor_trim` |
| `textures/item/empty_slot_smithing_template_netherite_upgrade.png` | 16×16 | `fvz.class` | `container/slot/smithing_template_netherite_upgrade` |
| `textures/gui/sprites/container/horse/armor_slot.png` | **18×18** | `fvn.class`（HorseInventoryScreen） | `container/slot/horse_armor`（16×16） |
| `textures/gui/sprites/container/horse/llama_armor_slot.png` | **18×18** | `fvn.class` | `container/slot/llama_armor`（16×16） |
| `textures/gui/sprites/container/horse/saddle_slot.png` | **18×18** | `fvn.class` | `container/slot/saddle`（16×16） |
| `textures/gui/sprites/container/loom/banner_slot.png` | 16×16 | `fvs.class`（LoomScreen） | `container/slot/banner` |
| `textures/gui/sprites/container/loom/dye_slot.png` | 16×16 | `fvs.class` | `container/slot/dye` |
| `textures/gui/sprites/container/loom/pattern_slot.png` | 16×16 | `fvs.class` | `container/slot/banner_pattern` |

> `container/horse/chest_slots.png` **不在删除列表里**，24w44a 的 `fvg.class` 仍在读 `container/horse/chest_slots`。这是本边界最容易踩的坑：该目录被删掉 3/4，只剩 1 个。

## 2. 取图方式的 A 类变更

旧代码（[补丁 :1687-1695](../../../refer/diff/42-43.patch#L1687-L1695) 的被删部分）从 `Slot.getNoItemIcon()` 拿 `Pair<ResourceLocation, ResourceLocation>`：

```java
// 1.21.3  AbstractContainerScreen
Pair<ResourceLocation, ResourceLocation> pair = slot.getNoItemIcon();
if (pair != null) {
    TextureAtlasSprite textureAtlasSprite =
        this.minecraft.getTextureAtlas(pair.getFirst()).apply(pair.getSecond());
    guiGraphics.blit(i, j, 0, 16, 16, textureAtlasSprite);
}
```

新代码：

```java
// 24w44a  AbstractContainerScreen
ResourceLocation resourceLocation = slot.getNoItemIcon();
if (resourceLocation != null) {
    guiGraphics.blitSprite(RenderType::guiTextured, resourceLocation, i, j, 16, 16);
}
```

| 维度 | 1.21.3 | 24w44a |
| :--- | :--- | :--- |
| 返回类型 | `Pair<atlasLocation, spriteName>` | 单个 `ResourceLocation` |
| atlas 来源 | 由 `pair.getFirst()` 决定，`item/` 目录的 sprite 走 **blocks atlas** | 固定走 **gui atlas**（`atlases/gui.json` 的 `directory: gui/sprites`） |
| 后果 | `textures/item/empty_slot_helmet.png` 可被消费 | 该文件**永不被读取**；只能读 `textures/gui/sprites/` 下的 sprite |

**这就是「路径从 `textures/item/` 挪到 `textures/gui/sprites/`」的根因**：不是作者想挪，而是取图入口收敛到 gui atlas 后，`textures/item/` 已经不在可解析范围内。

同时 `CreativeModeInventoryScreen.getNoItemIcon()` 的返回类型（[补丁 :1735-1737](../../../refer/diff/42-43.patch#L1735-L1737)）与 `CyclingSlotBackground.renderIcon` 的 atlas 查表（[补丁 :1759-1761](../../../refer/diff/42-43.patch#L1759-L1761)）一并改掉，说明这是全局收敛而非个别界面。

## 3. 27 个新 id 与 24w44a 的消费类

| 新 sprite id（`textures/gui/sprites/` 下） | 24w44a 消费类 | 性质 |
| :--- | :--- | :--- |
| `container/slot/helmet` / `chestplate` / `leggings` / `boots` / `shield` | `ctw.class`（ArmorSlot）、`cym.class`（SmithingMenu 图标表） | 搬家（5） |
| `container/slot/{hoe,axe,sword,shovel,pickaxe,ingot,redstone_dust,quartz,emerald,diamond,lapis_lazuli,amethyst_shard}` | `cym.class`、`ctp.class`（`lapis_lazuli`） | 搬家（12） |
| `container/slot/smithing_template_armor_trim` / `smithing_template_netherite_upgrade` | `fvs.class`（SmithingScreen） | 搬家（2） |
| `container/slot/saddle` / `llama_armor` / `horse_armor` | `ctv.class`（HorseInventoryMenu），尺寸 16×16 | **重组（3）** |
| `container/slot/banner` / `dye` / `banner_pattern` | `fvl.class`（LoomScreen） | **重组（3）** |
| `container/slot/brewing_fuel` / `potion` | `cta.class`（BrewingStandScreen） | **全新（2）** |
| `container/slot`（通用槽底，18×18） | `fss` / `ftn` / `ftv` / `fvg` 等 | **未变**（两版 sha1 相同） |

小计：5 + 12 + 2 = 19 搬家、3 + 3 = 6 重组、2 全新，共 27。

## 4. 6 张重组图的合成公式（已实测 diff 为 0）

### 4.1 horse 组（18×18，图标内缩 1px）

| 项 | 值 |
| :--- | :--- |
| 画布 | `textures/gui/sprites/container/slot.png`，18×18（1.21.3 与 24w44a 字节相同，sha1 `6cc26189cc…`） |
| 粘贴位置 | `(1, 1)` |
| 素材 | 新图标 `container/slot/{horse_armor,llama_armor,saddle}.png`，16×16 |
| 合成方式 | `base.alpha_composite(icon, (1, 1))` |
| 验证 | 与旧 `container/horse/{armor_slot,llama_armor_slot,saddle_slot}.png` **diff 0 / 324 像素** |

### 4.2 loom 组（16×16，槽底裁边后贴合）

| 项 | 值 |
| :--- | :--- |
| 画布 | `container/slot.png` 的 `crop(1, 1, 17, 17)`，即去掉外圈 1px 后的 16×16 |
| 粘贴位置 | `(0, 0)` |
| 素材 | 新图标 `container/slot/{banner,dye,banner_pattern}.png`，16×16 |
| 合成方式 | `base.crop(1,1,17,17).alpha_composite(icon, (0, 0))` |
| 验证 | 与旧 `container/loom/{banner_slot,dye_slot,pattern_slot}.png` **diff 0 / 256 像素** |

### 4.3 为什么不能反过来做

「把新图标重命名成旧名」会得到一张**没有槽底**的图：新图标外圈全透明，旧渲染路径把它当整张槽位图直接 blit，结果是槽位看起来镂空、背后露出容器背景。这正是 §1 表里 horse 三张从 18×18 缩到 16×16 的原因——新版把 1px 边框交给通用槽底去画，图标自身只保留内容区。

## 5. 迁移方案与红线判定

| 类别 | 张数 | 处置 | 依据 |
| :--- | :--- | :--- | :--- |
| 旧 `item/empty_*` → `container/slot/*` | 19 | **复制字节到新路径**，然后用 `deleteVanillaFile` 删旧文件 + 逐条警告 | 源版本合法、新版仅换路径（红线 12：「组织形式或尺寸规范改变必须完整迁移」） |
| 旧 `container/{horse,loom}/*_slot` | 6 | **按 §4 公式合成新图**写入 `container/slot/*`，删旧文件 + 警告 | 同上；合成结果与旧图像素级等价，属等价适配而非伪造 |
| `brewing_fuel` / `potion` | 2 | **不生成** | 红线 12：新版本新增槽位不补齐 |
| `chest_slots` | 1 | **不动** | 24w44a 仍有消费者（`fvg.class`） |

现成工具对照：搬迁用 [`moveTexturePairs`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L361)（内部 [`planTexturePair`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L337)，PNG 与 `.mcmeta` 成对、目标被占用则成对删除 + 警告）；删除用 [`deleteVanillaFile`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L949)。**合成是当前工具集缺的能力**——`UpgradePng` 只有缩放/切片原语，没有 alpha 合成，这是实现 §4 公式前必须补的一小块。

## 6. 观察项

1. **「旧图 = 新图 + 槽底」这种关系只能靠像素重建证明。** sha1 全部不同（6/6 NO MATCH），文件名也不同（`armor_slot` vs `horse_armor`），仅凭文本层面永远推不出对应关系；把 `container/slot.png` 当公共底图去试合成、验证 diff 为 0，才是唯一可复现的证据。
2. **命名不是映射依据。** `armor_slot`→`horse_armor`、`saddle_slot`→`saddle`、`pattern_slot`→`banner_pattern` 三对里有两对的词序和用词都变了；反过来 `empty_slot_helmet`→`helmet` 是纯去前缀。**必须靠字节或像素，不能靠字符串相似度。**
3. **通用槽底是跨版本稳定的锚点。** `container/slot.png`（18×18）在两版字节完全相同，正因为它没变，才能作为合成基准反推旧图。若它也变了，6 张重组的可恢复性就会大幅下降。
4. **同一目录里新旧混存是最危险的形态。** `container/horse/` 从 4 个 sprite 变 1 个，任何「整目录删除/整目录搬迁」的实现都会连带影响 `chest_slots`。**规则粒度必须到文件，这条在 42→43 上是硬要求。**
