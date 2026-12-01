package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat20UpgradeTest {

    private static final String BAT_VANILLA = "assets/minecraft/textures/entity/bat.png";
    private static final String BAT_META = BAT_VANILLA + ".mcmeta";
    private static final String BAT_CUSTOM = "assets/custom_pack/textures/entity/bat.png";

    @TempDir
    Path temp;

    @Test
    void deletesVanillaBatTextureWithWarningWhenUpgradingTo20() throws IOException {
        writeMcmeta(19);
        writeBat(BAT_VANILLA);
        writeText(BAT_META, "{}");

        List<String> warnings = upgrade(20);

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains("Format 20").contains(BAT_VANILLA)
                .contains("32x32").contains("removed");
        // 旧 64×64 布局贴图在新版必然取样错位：删除后由原版 32×32 默认资源兜底。
        assertThat(temp.resolve(BAT_VANILLA)).doesNotExist();
        assertThat(temp.resolve(BAT_META)).doesNotExist();
    }

    @Test
    void upgradesSilentlyWithoutBatTexture() throws IOException {
        writeMcmeta(19);

        List<String> warnings = upgrade(20);

        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsCustomNamespaceBatTextureWithoutWarning() throws IOException {
        writeMcmeta(19);
        byte[] legacy = writeBat(BAT_CUSTOM);

        List<String> warnings = upgrade(20);

        // 原版蝙蝠重排只定义在 minecraft 命名空间：自定义贴图不属于本次定义变更，保留且不越界警告。
        assertThat(warnings).isEmpty();
        assertThat(readBat(BAT_CUSTOM)).isEqualTo(legacy);
    }

    @Test
    void deletesOrphanBatSidecarWithWarning() throws IOException {
        writeMcmeta(19);
        writeText(BAT_META, "{}");

        List<String> warnings = upgrade(20);

        // 孤儿 sidecar（PNG 已缺失的残留）同样失去挂载点：删除并记录，不得静默。
        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains(BAT_META).contains("removed");
        assertThat(temp.resolve(BAT_META)).doesNotExist();
    }

    @Test
    void deletesCaseVariantVanillaBatPathAsVanilla() throws IOException {
        writeMcmeta(19);
        writeBat("assets/minecraft/textures/entity/Bat.png");

        List<String> warnings = upgrade(20);

        // 大小写变体在大小写不敏感文件系统上挡住原版读取：按原版路径删除，不发自定义保留警告。
        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains("removed").doesNotContain("preserved");
        assertThat(temp.resolve("assets/minecraft/textures/entity/Bat.png")).doesNotExist();
    }

    private byte[] writeBat(String relative) throws IOException {
        writeText(relative, "fake png bytes");
        return Files.readAllBytes(temp.resolve(relative));
    }

    private byte[] readBat(String relative) throws IOException {
        return Files.readAllBytes(temp.resolve(relative));
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text);
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
