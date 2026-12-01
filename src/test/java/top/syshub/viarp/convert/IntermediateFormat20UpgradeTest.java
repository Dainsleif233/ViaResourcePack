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
    void preservesCustomNamespaceBatTextureWithWarning() throws IOException {
        writeMcmeta(19);
        byte[] legacy = writeBat(BAT_CUSTOM);

        List<String> warnings = upgrade(20);

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains(BAT_CUSTOM).contains("preserved");
        // 读取方可能是未跟进重排的模组模型：自定义命名空间无法确认无用，保留并警告。
        assertThat(readBat(BAT_CUSTOM)).isEqualTo(legacy);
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
