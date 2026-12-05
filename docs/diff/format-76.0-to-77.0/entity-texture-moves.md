# 实体纹理：改名与移动（格式 77.0）

> 证据基准
> - 源码补丁：[refer/diff/76.0-77.0.patch](../../../refer/diff/76.0-77.0.patch)（94 个文件、150 个 hunk）。
> - 官方资源清单：[docs/research/resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 77.0 段（:34-226）。
> - 本轮没有 26.1-snapshot-1/2 的客户端 JAR，未做 assets 逐文件差分；下表的「依据」列标明每条映射来自哪一侧。

## 概览

- 05.md 的 77.0 段列出 48 条重命名 + 28 条移动（共 76 行，旧名均为 76.0 的路径）。
- 补丁的字符串字面量里共有 57 条旧路径被替换成新路径。
- 两侧完全一致的旧路径有 47 条；仅 05.md 有 29 条；仅补丁有 10 条；并集 86 条。
- 仅补丁的 10 条里，8 条是兔子（判定为不迁移，见下节），2 条是箭矢（05.md 的旧名写作 spectral/tipped，补丁里是 spectral_arrow/tipped_arrow，新名一致）。因此实际不同的映射约 84 条。

## 为什么两侧数量不同

- 猫的 10 个变体、鸡/牛/猪的冷暖变体、铜傀儡的 6 条、蛙的冷暖变体：这些路径由数据驱动的变体注册表（如 CatVariant）在运行时拼出，补丁里没有对应字面量，只有 05.md 从完整资产清单里能看到。
- 箭矢：补丁的旧名来自 SpectralArrowRenderer.java 与 TippableArrowRenderer.java 的常量（spectral_arrow / tipped_arrow）；05.md 的表格用了更短的写法。以补丁为准。
- 兔子：补丁改了 RabbitRenderer 的常量，但模型被重建，旧纹理不能复用（见下节）。

## 兔子：不能改名，只能删除

- RabbitModel 被拆成 AdultRabbitModel / BabyRabbitModel，成人模型是**重建**的：画布从 64×32 变成 64×64，盒体 UV 布局也不同。例如旧成人 body 为 texOffs(0, 0) 的 6×5×10 盒体、head 为 texOffs(32, 0) 的 5×4×5；新成人 body 为 texOffs(0, 0) 的 8×6×10、head 为 texOffs(0, 16) 的 5×5×5。旧贴图的像素在新布局下会被采样到错误的部位。
- 05.md 也把 rabbit_*.png 列在「新增纹理」而不是重命名表，与上述判断一致。
- 处置：旧兔子纹理在新版本没有任何消费者，且内容无法等价迁移 → 按红线 13 的「改不了就删」删除旧文件，**不要**把它们改名到 rabbit_*.png（那样只会得到一张错位的贴图）。

## 完整映射表

| 实体 | 旧路径（76.0，省略 .png） | 新路径（77.0，省略 .png） | 依据 |
| --- | --- | --- | --- |
| armadillo | entity/armadillo | entity/armadillo/armadillo | 补丁 + 05.md |
| armorstand | entity/armorstand/wood | entity/armorstand/armorstand | 补丁 + 05.md |
| banner | entity/banner_base | entity/banner/banner_base | 补丁 + 05.md |
| bat | entity/bat | entity/bat/bat | 补丁 + 05.md |
| beacon | entity/beacon_beam | entity/beacon/beacon_beam | 补丁 + 05.md |
| blaze | entity/blaze | entity/blaze/blaze | 补丁 + 05.md |
| cat | entity/cat/all_black | entity/cat/cat_all_black | 仅 05.md |
| cat | entity/cat/black | entity/cat/cat_black | 仅 05.md |
| cat | entity/cat/british_shorthair | entity/cat/cat_british_shorthair | 仅 05.md |
| cat | entity/cat/calico | entity/cat/cat_calico | 仅 05.md |
| cat | entity/cat/jellie | entity/cat/cat_jellie | 仅 05.md |
| cat | entity/cat/persian | entity/cat/cat_persian | 仅 05.md |
| cat | entity/cat/ragdoll | entity/cat/cat_ragdoll | 仅 05.md |
| cat | entity/cat/red | entity/cat/cat_red | 仅 05.md |
| cat | entity/cat/siamese | entity/cat/cat_siamese | 仅 05.md |
| cat | entity/cat/tabby | entity/cat/cat_tabby | 补丁 + 05.md |
| cat | entity/cat/white | entity/cat/cat_white | 仅 05.md |
| chicken | entity/chicken/cold_chicken | entity/chicken/chicken_cold | 仅 05.md |
| chicken | entity/chicken/temperate_chicken | entity/chicken/chicken_temperate | 仅 05.md |
| chicken | entity/chicken/warm_chicken | entity/chicken/chicken_warm | 仅 05.md |
| copper_golem | entity/copper_golem/exposed_copper_golem | entity/copper_golem/copper_golem_exposed | 仅 05.md |
| copper_golem | entity/copper_golem/exposed_copper_golem_eyes | entity/copper_golem/copper_golem_eyes_exposed | 仅 05.md |
| copper_golem | entity/copper_golem/oxidized_copper_golem | entity/copper_golem/copper_golem_oxidized | 仅 05.md |
| copper_golem | entity/copper_golem/oxidized_copper_golem_eyes | entity/copper_golem/copper_golem_eyes_oxidized | 仅 05.md |
| copper_golem | entity/copper_golem/weathered_copper_golem | entity/copper_golem/copper_golem_weathered | 仅 05.md |
| copper_golem | entity/copper_golem/weathered_copper_golem_eyes | entity/copper_golem/copper_golem_eyes_weathered | 仅 05.md |
| cow | entity/cow/brown_mooshroom | entity/cow/mooshroom_brown | 补丁 + 05.md |
| cow | entity/cow/cold_cow | entity/cow/cow_cold | 仅 05.md |
| cow | entity/cow/red_mooshroom | entity/cow/mooshroom_red | 补丁 + 05.md |
| cow | entity/cow/temperate_cow | entity/cow/cow_temperate | 仅 05.md |
| cow | entity/cow/warm_cow | entity/cow/cow_warm | 仅 05.md |
| dolphin | entity/dolphin | entity/dolphin/dolphin | 补丁 + 05.md |
| enchantment | entity/enchanting_table_book | entity/enchantment/enchanting_table_book | 补丁 + 05.md |
| end_portal | entity/end_gateway_beam | entity/end_portal/end_gateway_beam | 补丁 + 05.md |
| end_portal | entity/end_portal | entity/end_portal/end_portal | 补丁 + 05.md |
| endermite | entity/endermite | entity/endermite/endermite | 补丁 + 05.md |
| experience | entity/experience_orb | entity/experience/experience_orb | 补丁 + 05.md |
| fishing | entity/fishing_hook | entity/fishing/fishing_hook | 补丁 + 05.md |
| fox | entity/fox/snow_fox | entity/fox/fox_snow | 补丁 + 05.md |
| fox | entity/fox/snow_fox_sleep | entity/fox/fox_snow_sleep | 补丁 + 05.md |
| frog | entity/frog/cold_frog | entity/frog/frog_cold | 仅 05.md |
| frog | entity/frog/temperate_frog | entity/frog/frog_temperate | 补丁 + 05.md |
| frog | entity/frog/warm_frog | entity/frog/frog_warm | 仅 05.md |
| guardian | entity/guardian | entity/guardian/guardian | 补丁 + 05.md |
| guardian | entity/guardian_beam | entity/guardian/guardian_beam | 补丁 + 05.md |
| guardian | entity/guardian_elder | entity/guardian/guardian_elder | 补丁 + 05.md |
| lead_knot | entity/lead_knot | entity/lead_knot/lead_knot | 补丁 + 05.md |
| llama | entity/llama/brown | entity/llama/llama_brown | 补丁 + 05.md |
| llama | entity/llama/creamy | entity/llama/llama_creamy | 补丁 + 05.md |
| llama | entity/llama/gray | entity/llama/llama_gray | 补丁 + 05.md |
| llama | entity/llama/spit | entity/llama/llama_spit | 补丁 + 05.md |
| llama | entity/llama/white | entity/llama/llama_white | 补丁 + 05.md |
| minecart | entity/minecart | entity/minecart/minecart | 补丁 + 05.md |
| panda | entity/panda/aggressive_panda | entity/panda/panda_aggressive | 补丁 + 05.md |
| panda | entity/panda/brown_panda | entity/panda/panda_brown | 补丁 + 05.md |
| panda | entity/panda/lazy_panda | entity/panda/panda_lazy | 补丁 + 05.md |
| panda | entity/panda/playful_panda | entity/panda/panda_playful | 补丁 + 05.md |
| panda | entity/panda/weak_panda | entity/panda/panda_weak | 补丁 + 05.md |
| panda | entity/panda/worried_panda | entity/panda/panda_worried | 补丁 + 05.md |
| phantom | entity/phantom | entity/phantom/phantom | 补丁 + 05.md |
| phantom | entity/phantom_eyes | entity/phantom/phantom_eyes | 补丁 + 05.md |
| pig | entity/pig/cold_pig | entity/pig/pig_cold | 仅 05.md |
| pig | entity/pig/temperate_pig | entity/pig/pig_temperate | 仅 05.md |
| pig | entity/pig/warm_pig | entity/pig/pig_warm | 仅 05.md |
| projectiles | entity/projectiles/spectral | entity/projectiles/arrow_spectral | 仅 05.md |
| projectiles | entity/projectiles/spectral_arrow | entity/projectiles/arrow_spectral | 仅补丁（旧名拼写不同） |
| projectiles | entity/projectiles/tipped | entity/projectiles/arrow_tipped | 仅 05.md |
| projectiles | entity/projectiles/tipped_arrow | entity/projectiles/arrow_tipped | 仅补丁（旧名拼写不同） |
| rabbit | entity/rabbit/black | entity/rabbit/rabbit_black | 仅补丁（不迁移） |
| rabbit | entity/rabbit/brown | entity/rabbit/rabbit_brown | 仅补丁（不迁移） |
| rabbit | entity/rabbit/caerbannog | entity/rabbit/rabbit_caerbannog | 仅补丁（不迁移） |
| rabbit | entity/rabbit/gold | entity/rabbit/rabbit_gold | 仅补丁（不迁移） |
| rabbit | entity/rabbit/salt | entity/rabbit/rabbit_salt | 仅补丁（不迁移） |
| rabbit | entity/rabbit/toast | entity/rabbit/rabbit_toast | 仅补丁（不迁移） |
| rabbit | entity/rabbit/white | entity/rabbit/rabbit_white | 仅补丁（不迁移） |
| rabbit | entity/rabbit/white_splotched | entity/rabbit/rabbit_white_splotched | 仅补丁（不迁移） |
| shield | entity/shield_base | entity/shield/shield_base | 补丁 + 05.md |
| shield | entity/shield_base_nopattern | entity/shield/shield_base_nopattern | 补丁 + 05.md |
| silverfish | entity/silverfish | entity/silverfish/silverfish | 补丁 + 05.md |
| snow_golem | entity/snow_golem | entity/snow_golem/snow_golem | 补丁 + 05.md |
| spider | entity/spider_eyes | entity/spider/spider_eyes | 补丁 + 05.md |
| trident | entity/trident | entity/trident/trident | 补丁 + 05.md |
| trident | entity/trident_riptide | entity/trident/trident_riptide | 补丁 + 05.md |
| turtle | entity/turtle/big_sea_turtle | entity/turtle/turtle | 补丁 + 05.md |
| wandering_trader | entity/wandering_trader | entity/wandering_trader/wandering_trader | 补丁 + 05.md |
| witch | entity/witch | entity/witch/witch | 补丁 + 05.md |

## 与既有迁移链的关系

- 格式 50 把 entity/pig/pig 改成 entity/pig/temperate_pig、entity/cow/cow 改成 entity/cow/temperate_cow；格式 51 把鸡改成 entity/chicken/temperate_chicken；格式 53 把 entity/sheep/sheep_fur 改成 entity/sheep/sheep_wool。
- 因此 77 映射表里这些实体的旧名必须是**迁移后**的名字（上表的 temperate_pig / temperate_cow / temperate_chicken 等），而不是 26.1-snapshot-1 原始资产里的名字。
- 迁移按节点顺序执行，77 永远在 50/51/53 之后，所以表里直接用迁移后的旧名是安全的。
