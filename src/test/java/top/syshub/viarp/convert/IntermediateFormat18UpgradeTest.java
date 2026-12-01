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

class IntermediateFormat18UpgradeTest {

    private static final String LANG_VANILLA = "assets/minecraft/lang/en_us.json";
    private static final String LANG_CUSTOM = "assets/custom_mod/lang/zh_cn.json";

    @TempDir
    Path temp;

    @Test
    void migratesOptionLanguageKeysWhenUpgradingTo18() throws IOException {
        writeMcmeta(17);
        writeText(LANG_VANILLA, "{\n"
                + "  \"options.accessibility.title\": \"Accessibility Options...\",\n"
                + "  \"options.chat.title\": \"Chat Settings...\",\n"
                + "  \"options.language\": \"Language...\",\n"
                + "  \"menu.quit\": \"Quit Game\"\n"
                + "}");

        List<String> warnings = upgrade(18);

        assertThat(warnings).isEmpty();
        Map<String, Object> lang = readJson(LANG_VANILLA);
        assertThat(lang).containsEntry("options.accessibility", "Accessibility Options...");
        assertThat(lang).containsEntry("options.chat", "Chat Settings...");
        assertThat(lang).containsEntry("options.language.title", "Language...");
        assertThat(lang).containsEntry("menu.quit", "Quit Game");
        assertThat(lang).doesNotContainKey("options.accessibility.title");
        assertThat(lang).doesNotContainKey("options.chat.title");
        // options.language 仍被选项主界面语言按钮读取（18 只拆走标题消费方）：旧键保留不删。
        assertThat(lang).containsEntry("options.language", "Language...");
    }

    @Test
    void deletesLegacyKeyWhenTargetKeyAlreadyExistsInLanguageJson() throws IOException {
        writeMcmeta(17);
        writeText(LANG_VANILLA, "{\n"
                + "  \"options.accessibility.title\": \"Old Accessibility\",\n"
                + "  \"options.accessibility\": \"Modern Accessibility\",\n"
                + "  \"options.language\": \"Old Language\",\n"
                + "  \"options.language.title\": \"Modern Language Title\"\n"
                + "}");

        List<String> warnings = upgrade(18);

        assertThat(warnings).isEmpty();
        Map<String, Object> lang = readJson(LANG_VANILLA);
        assertThat(lang).containsEntry("options.accessibility", "Modern Accessibility");
        assertThat(lang).containsEntry("options.language.title", "Modern Language Title");
        assertThat(lang).doesNotContainKey("options.accessibility.title");
        // 两键并存时各自保留：按钮读旧键、标题读新键，互不覆盖互不删除。
        assertThat(lang).containsEntry("options.language", "Old Language");
    }

    @Test
    void supportsCustomNamespaceLanguageFiles() throws IOException {
        writeMcmeta(15);
        writeText(LANG_CUSTOM, "{\n"
                + "  \"options.chat.title\": \"自定义聊天设置\",\n"
                + "  \"custom.feature\": \"开关\"\n"
                + "}");

        List<String> warnings = upgrade(18);

        assertThat(warnings).isEmpty();
        Map<String, Object> lang = readJson(LANG_CUSTOM);
        assertThat(lang).containsEntry("options.chat", "自定义聊天设置");
        assertThat(lang).containsEntry("custom.feature", "开关");
        assertThat(lang).doesNotContainKey("options.chat.title");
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
