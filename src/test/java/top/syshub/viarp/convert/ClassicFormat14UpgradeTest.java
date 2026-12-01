package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class ClassicFormat14UpgradeTest {

    private static final String INVITE_REALMS = "assets/realms/textures/gui/realms/invite_icon.png";
    private static final String INVITE_CUSTOM = "assets/custom_pack/textures/gui/realms/invite_icon.png";

    @TempDir
    Path temp;

    @Test
    void deletesIncompatibleRealmsInviteIconWhenUpgradingTo14() throws IOException {
        writeMcmeta(13);
        writeText(INVITE_REALMS, "old 31x25 layout");
        writeText(INVITE_REALMS + ".mcmeta", "{}");
        writeText(INVITE_CUSTOM, "author\'s own texture");

        List<String> warnings = upgrade(14);

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains("Format 14").contains(INVITE_REALMS).contains("removed");
        // 客户端只读 realms: 命名空间：旧 31×25 布局图删除，由原版 18×30 新图兜底。
        assertThat(temp.resolve(INVITE_REALMS)).doesNotExist();
        assertThat(temp.resolve(INVITE_REALMS + ".mcmeta")).doesNotExist();
        // 其他命名空间不在原版定义变更范围内（可能被包内自定义模型引用），保留且不警告。
        assertThat(temp.resolve(INVITE_CUSTOM)).exists();
        assertThat(warnings).noneMatch(w -> w.contains(INVITE_CUSTOM));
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
