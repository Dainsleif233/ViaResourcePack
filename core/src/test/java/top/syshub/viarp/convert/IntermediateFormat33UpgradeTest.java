package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

/** 24w18a：不祥试炼刷怪笼事件与音频改名、铜灯双音合一、bad_omen_121 精灵并入 bad_omen。 */
class IntermediateFormat33UpgradeTest {

    private static final String VANILLA = "assets/minecraft/";
    private static final String CUSTOM = "assets/custom_pack/";
    private static final String SPAWNER = VANILLA + "sounds/block/trial_spawner/";
    private static final String COPPER = VANILLA + "sounds/block/copper_bulb/";
    private static final String EFFECTS = VANILLA + "textures/mob_effect/";

    @TempDir
    Path temp;

    @Test
    void renamesTrialSpawnerEventKeysInVanillaSoundsJson() throws IOException {
        writeMcmeta(32);
        writeText(VANILLA + "sounds.json", "{\"block.trial_spawner.ambient_charged\":{\"sounds\":[\"block/trial_spawner/ambient_charged1\"]},"
                + "\"block.trial_spawner.charge_activate\":{\"sounds\":[\"block/trial_spawner/charge_activate\"]}}");

        upgrade(33);

        String upgraded = readText(VANILLA + "sounds.json");
        assertThat(upgraded).contains("\"block.trial_spawner.ambient_ominous\"");
        assertThat(upgraded).contains("\"block.trial_spawner.ominous_activate\"");
        // 数组元素是 sounds/<path>.ogg 的资源路径，文件改名后引用必须同步。
        assertThat(upgraded).contains("block/trial_spawner/ambient_ominous1");
        assertThat(upgraded).contains("block/trial_spawner/ominous_activate");
        assertThat(upgraded).doesNotContain("ambient_charged");
        assertThat(upgraded).doesNotContain("charge_activate");
    }

    @Test
    void newTargetKeyWinsAsAuthoredAndOldKeyIsDropped() throws IOException {
        writeMcmeta(32);
        writeText(VANILLA + "sounds.json", "{\"block.trial_spawner.ambient_charged\":{\"sounds\":[\"a\"]},"
                + "\"block.trial_spawner.ambient_ominous\":{\"sounds\":[\"b\"]}}");

        upgrade(33);

        String upgraded = readText(VANILLA + "sounds.json");
        // 新键已存在时只删旧键，作者写的新键内容原样保留（不反向覆盖）。
        assertThat(upgraded).doesNotContain("ambient_charged");
        assertThat(upgraded).contains("\"b\"");
        assertThat(upgraded).doesNotContain("\"a\"");
    }

    @Test
    void rewritesCrossNamespaceEventReferenceButKeepsCustomKeys() throws IOException {
        writeMcmeta(32);
        writeText(CUSTOM + "sounds.json", "{\"custom.horn\":{\"sounds\":[{\"type\":\"event\","
                + "\"name\":\"block.trial_spawner.ambient_charged\"}]},"
                + "\"block.trial_spawner.ambient_charged\":{\"sounds\":[\"custom/own\"]}}");

        upgrade(33);

        String upgraded = readText(CUSTOM + "sounds.json");
        // 指向原版事件的引用随改名改写；自定义命名空间自己的同名键是它自己的资源，不参与原版改名。
        assertThat(upgraded).contains("block.trial_spawner.ambient_ominous");
        assertThat(upgraded).contains("\"block.trial_spawner.ambient_charged\"");
        assertThat(upgraded).contains("custom/own");
    }

    @Test
    void movesRenamedOggFiles() throws IOException {
        writeMcmeta(32);
        writeText(SPAWNER + "ambient_charged3.ogg", "old3");
        writeText(COPPER + "turn_on.ogg", "click");

        upgrade(33);

        assertThat(temp.resolve(SPAWNER + "ambient_ominous3.ogg")).exists();
        assertThat(temp.resolve(COPPER + "toggle.ogg")).exists();
        assertThat(temp.resolve(SPAWNER + "ambient_charged3.ogg")).doesNotExist();
        assertThat(temp.resolve(COPPER + "turn_on.ogg")).doesNotExist();
        assertThat(readText(SPAWNER + "ambient_ominous3.ogg")).isEqualTo("old3");
    }

    @Test
    void deletesCopperBulbTurnOffWithWarningAndRepointsReferences() throws IOException {
        writeMcmeta(32);
        writeText(COPPER + "turn_off.ogg", "off");
        writeText(VANILLA + "sounds.json", "{\"block.copper_bulb.turn_off\":{\"sounds\":[\"block/copper_bulb/turn_off\"]}}");

        List<String> warnings = upgrade(33);

        assertThat(temp.resolve(COPPER + "turn_off.ogg")).doesNotExist();
        // 文件删了，引用不能留在不存在的路径上：24w18a 的关闭音是 toggle.ogg + pitch 0.75。
        assertThat(readText(VANILLA + "sounds.json")).contains("block/copper_bulb/toggle")
                .doesNotContain("block/copper_bulb/turn_off");
        assertThat(warnings).anyMatch(w -> w.contains("turn_off.ogg") && w.contains("pitch 0.75"));
    }

    @Test
    void deletesLegacyOggWhenTargetAlreadyExists() throws IOException {
        writeMcmeta(32);
        writeText(SPAWNER + "charge_activate.ogg", "legacy");
        writeText(SPAWNER + "ominous_activate.ogg", "modern");

        upgrade(33);

        assertThat(readText(SPAWNER + "ominous_activate.ogg")).isEqualTo("modern");
        assertThat(temp.resolve(SPAWNER + "charge_activate.ogg")).doesNotExist();
    }

    @Test
    void renamesSoleBadOmen121ToBadOmenWithItsSidecar() throws IOException {
        writeMcmeta(32);
        writeText(EFFECTS + "bad_omen_121.png", "sprite121");
        writeText(EFFECTS + "bad_omen_121.png.mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(33);

        assertThat(readText(EFFECTS + "bad_omen.png")).isEqualTo("sprite121");
        assertThat(readText(EFFECTS + "bad_omen.png.mcmeta")).contains("blur");
        assertThat(temp.resolve(EFFECTS + "bad_omen_121.png")).doesNotExist();
        assertThat(temp.resolve(EFFECTS + "bad_omen_121.png.mcmeta")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("bad_omen_121.png") && w.contains("renamed to bad_omen"));
    }

    @Test
    void deletesBadOmen121WhenPackAlsoSuppliesBadOmen() throws IOException {
        writeMcmeta(32);
        writeText(EFFECTS + "bad_omen.png", "author");
        writeText(EFFECTS + "bad_omen_121.png", "sprite121");

        List<String> warnings = upgrade(33);

        assertThat(readText(EFFECTS + "bad_omen.png")).isEqualTo("author");
        assertThat(temp.resolve(EFFECTS + "bad_omen_121.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("bad_omen_121.png") && w.contains("now unread legacy sprite"));
    }

    @Test
    void leavesCustomNamespaceOggAndSpriteAlone() throws IOException {
        writeMcmeta(32);
        writeText(CUSTOM + "sounds/block/trial_spawner/ambient_charged1.ogg", "custom");
        writeText(CUSTOM + "textures/mob_effect/bad_omen_121.png", "customSprite");

        List<String> warnings = upgrade(33);

        assertThat(temp.resolve(CUSTOM + "sounds/block/trial_spawner/ambient_charged1.ogg")).exists();
        assertThat(temp.resolve(CUSTOM + "textures/mob_effect/bad_omen_121.png")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesPackUntouchedWithoutLegacyAssets() throws IOException {
        writeMcmeta(32);
        writeText(EFFECTS + "bad_omen.png", "author");

        List<String> warnings = upgrade(33);

        assertThat(warnings).isEmpty();
        assertThat(readText(EFFECTS + "bad_omen.png")).isEqualTo("author");
    }

    private String readText(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
