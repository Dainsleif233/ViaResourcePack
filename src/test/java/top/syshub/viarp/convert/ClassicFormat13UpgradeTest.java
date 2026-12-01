package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class ClassicFormat13UpgradeTest {

    private static final String GLINT_OLD = "assets/minecraft/textures/misc/enchanted_item_glint.png";
    private static final String GLINT_ITEM = "assets/minecraft/textures/misc/enchanted_glint_item.png";
    private static final String GLINT_ENTITY = "assets/minecraft/textures/misc/enchanted_glint_entity.png";

    private static final String SMITHING_OLD = "assets/minecraft/textures/gui/container/smithing.png";
    private static final String SMITHING_LEGACY = "assets/minecraft/textures/gui/container/legacy_smithing.png";

    @TempDir
    Path temp;

    @Test
    void migratesEnchantedItemGlintToItemAndEntityWithSidecar() throws IOException {
        BufferedImage glintImg = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        glintImg.setRGB(5, 5, 0xFF8000FF);
        writeImage(GLINT_OLD, glintImg);
        writeText(GLINT_OLD + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade();

        // 原光效旧路径在 1.19.4+ 已无用，转换后删除
        assertThat(Files.exists(temp.resolve(GLINT_OLD))).isFalse();
        assertThat(Files.exists(temp.resolve(GLINT_OLD + ".mcmeta"))).isFalse();
        // 衍生生成物品与实体双端独立光效
        assertThat(Files.exists(temp.resolve(GLINT_ITEM))).isTrue();
        assertThat(Files.exists(temp.resolve(GLINT_ENTITY))).isTrue();
        // 侧车 .mcmeta 同步衍生复制
        assertThat(Files.exists(temp.resolve(GLINT_ITEM + ".mcmeta"))).isTrue();
        assertThat(Files.exists(temp.resolve(GLINT_ENTITY + ".mcmeta"))).isTrue();

        BufferedImage itemResult = UpgradePng.scaledSheet(temp.resolve(GLINT_ITEM), 32, 32);
        assertThat(itemResult.getRGB(5, 5)).isEqualTo(0xFF8000FF);
        BufferedImage entityResult = UpgradePng.scaledSheet(temp.resolve(GLINT_ENTITY), 32, 32);
        assertThat(entityResult.getRGB(5, 5)).isEqualTo(0xFF8000FF);
        assertThat(warnings).isEmpty();
    }

    @Test
    void retainsExistingGlintTargetsWithoutOverwriting() throws IOException {
        BufferedImage oldImg = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        oldImg.setRGB(5, 5, 0xFF00FF00); // 绿色
        BufferedImage explicitItem = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        explicitItem.setRGB(5, 5, 0xFFFF0000); // 红色
        writeImage(GLINT_OLD, oldImg);
        writeImage(GLINT_ITEM, explicitItem);

        List<String> warnings = upgrade();

        assertThat(Files.exists(temp.resolve(GLINT_ITEM))).isTrue();
        assertThat(Files.exists(temp.resolve(GLINT_ENTITY))).isTrue();
        // 旧光效在目标已存在或生成后清理
        assertThat(Files.exists(temp.resolve(GLINT_OLD))).isFalse();

        // 显式存在的 item 目标不被覆盖（依然是红色）
        BufferedImage itemResult = UpgradePng.scaledSheet(temp.resolve(GLINT_ITEM), 32, 32);
        assertThat(itemResult.getRGB(5, 5)).isEqualTo(0xFFFF0000);
        // 未显式存在的 entity 目标由旧图生成（绿色）
        BufferedImage entityResult = UpgradePng.scaledSheet(temp.resolve(GLINT_ENTITY), 32, 32);
        assertThat(entityResult.getRGB(5, 5)).isEqualTo(0xFF00FF00);

        assertThat(warnings).noneMatch(w -> w.contains(GLINT_OLD));
    }

    @Test
    void movesSmithingToLegacySmithing() throws IOException {
        BufferedImage smithingImg = new BufferedImage(176, 166, BufferedImage.TYPE_INT_ARGB);
        smithingImg.setRGB(1, 1, 0xFF123456);
        writeImage(SMITHING_OLD, smithingImg);
        writeText(SMITHING_OLD + ".mcmeta", "{\"gui\":{}}");

        List<String> warnings = upgrade();

        // 旧版 2 槽位 smithing 移动为 legacy_smithing，避免错位渲染到 1.19.4+ 新的 3 槽位锻造台
        assertThat(Files.exists(temp.resolve(SMITHING_OLD))).isFalse();
        assertThat(Files.exists(temp.resolve(SMITHING_LEGACY))).isTrue();
        assertThat(Files.exists(temp.resolve(SMITHING_LEGACY + ".mcmeta"))).isTrue();

        BufferedImage legacyResult = UpgradePng.scaledSheet(temp.resolve(SMITHING_LEGACY), 176, 166);
        assertThat(legacyResult.getRGB(1, 1)).isEqualTo(0xFF123456);
        assertThat(warnings).isEmpty();
    }

    @Test
    void deletesLegacySmithingGuiWhenEnteringFormat15() throws IOException {
        BufferedImage legacyImg = new BufferedImage(176, 166, BufferedImage.TYPE_INT_ARGB);
        legacyImg.setRGB(1, 1, 0xFF123456);
        writeImage(SMITHING_LEGACY, legacyImg);

        List<String> warnings = ResourcePackUpgrader.upgrade(
                temp, PackInput.inspect(temp, false), PackFormat.of(15), false);

        // 1.20.1 重设计的锻造台不再读取 legacy_smithing 大图，失效文件连同 sidecar 删除
        assertThat(Files.exists(temp.resolve(SMITHING_LEGACY))).isFalse();
        assertThat(Files.exists(temp.resolve(SMITHING_LEGACY + ".mcmeta"))).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("legacy_smithing.png"));
    }

    private void writeImage(String relative, BufferedImage image) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        UpgradePng.writeNew(target, image);
        writeMcmeta();
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes("UTF-8"));
        writeMcmeta();
    }

    private void writeMcmeta() throws IOException {
        Path mcmeta = temp.resolve("pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            Files.write(mcmeta, "{\"pack\":{\"pack_format\":12,\"description\":\"test\"}}".getBytes("UTF-8"));
        }
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(13), false);
    }
}
