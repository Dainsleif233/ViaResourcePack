package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat21UpgradeTest {

    private static final String LANG_VANILLA = "assets/minecraft/lang/en_us.json";
    private static final String LANG_CUSTOM = "assets/custom_pack/lang/en_us.json";
    private static final String OLD_KEY = "options.accessibility";
    private static final String NEW_KEY = "accessibility.onboarding.accessibility.button";

    @TempDir
    Path temp;

    @Test
    void derivesAccessibilityOnboardingKeyWhenUpgradingTo21() throws IOException {
        writeMcmeta(20);
        writeText(LANG_VANILLA, "{\n"
                + "  \"" + OLD_KEY + "\": \"无障碍设置…\",\n"
                + "  \"menu.quit\": \"退出游戏\"\n"
                + "}");

        List<String> warnings = upgrade(21);

        // 拆键派生：仅 onboarding 消费方改读新键，标题屏/选项主界面仍读旧键，旧键保留不删。
        assertThat(warnings).isEmpty();
        Map<String, Object> lang = readJson(LANG_VANILLA);
        assertThat(lang).containsEntry(NEW_KEY, "无障碍设置…");
        assertThat(lang).containsEntry(OLD_KEY, "无障碍设置…");
        assertThat(lang).containsEntry("menu.quit", "退出游戏");
    }

    @Test
    void keepsBothKeysWhenOnboardingButtonKeyAlreadyExists() throws IOException {
        writeMcmeta(20);
        writeText(LANG_VANILLA, "{\n"
                + "  \"" + OLD_KEY + "\": \"旧按钮文案\",\n"
                + "  \"" + NEW_KEY + "\": \"现代引导文案\"\n"
                + "}");

        List<String> warnings = upgrade(21);

        // 两键各有消费方（按钮/引导），并存且互不覆盖互不删除。
        assertThat(warnings).isEmpty();
        Map<String, Object> lang = readJson(LANG_VANILLA);
        assertThat(lang).containsEntry(OLD_KEY, "旧按钮文案");
        assertThat(lang).containsEntry(NEW_KEY, "现代引导文案");
    }

    @Test
    void supportsCustomNamespaceLanguageFiles() throws IOException {
        writeMcmeta(20);
        writeText(LANG_CUSTOM, "{\n"
                + "  \"" + OLD_KEY + "\": \"自定义无障碍\",\n"
                + "  \"custom.feature\": \"开关\"\n"
                + "}");

        List<String> warnings = upgrade(21);

        // lang 是跨命名空间合并的聚合解析：自定义命名空间的同名键同样派生。
        assertThat(warnings).isEmpty();
        Map<String, Object> lang = readJson(LANG_CUSTOM);
        assertThat(lang).containsEntry(NEW_KEY, "自定义无障碍");
        assertThat(lang).containsEntry(OLD_KEY, "自定义无障碍");
        assertThat(lang).containsEntry("custom.feature", "开关");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private Map<String, Object> readJson(String relative) throws IOException {
        String content = Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
        return Json.parseObject(content);
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
