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

/**
 * 格式 88.0（26.2-pre-1）：sign/bed 模板模型加 template_ 前缀、pillar 侧面贴图拆分，
 * 好友联机界面的两个 GUI sprite 下线。
 */
class ModernFormat88UpgradeTest {

    private static final String MODELS = "assets/minecraft/models/";
    private static final String TEXTURES = "assets/minecraft/textures/";
    private static final String SPRITES = "assets/minecraft/textures/gui/sprites/";

    @TempDir
    Path temp;

    @Test
    void aliasesTemplateModelAndRewritesParent() throws IOException {
        writeModernMcmeta(87, 0);
        writeText(MODELS + "block/sign_rot_0.json", "{\"parent\":\"minecraft:block/block\",\"elements\":[]}");
        writeText(MODELS + "block/oak_sign_rot_0.json", "{\"parent\":\"minecraft:block/sign_rot_0\"}");
        upgrade(88, 0);
        assertThat(temp.resolve(MODELS + "block/template_sign_rot_0.json")).exists();
        assertThat(read(MODELS + "block/oak_sign_rot_0.json")).contains("minecraft:block/template_sign_rot_0");
    }

    @Test
    void rewritesParentInCustomNamespace() throws IOException {
        writeModernMcmeta(87, 0);
        writeText("assets/custom_pack/models/block/my_sign.json", "{\"parent\":\"minecraft:block/bed_head\"}");
        upgrade(88, 0);
        assertThat(read("assets/custom_pack/models/block/my_sign.json")).contains("minecraft:block/template_bed_head");
    }

    @Test
    void keepsExistingTemplateTargetAndItsReferences() throws IOException {
        writeModernMcmeta(87, 0);
        writeText(MODELS + "block/sign_rot_0.json", "{\"parent\":\"minecraft:block/block\"}");
        writeText(MODELS + "block/template_sign_rot_0.json", "{\"parent\":\"minecraft:block/block\",\"elements\":[]}");
        writeText(MODELS + "block/oak_sign_rot_0.json", "{\"parent\":\"minecraft:block/sign_rot_0\"}");
        List<String> warnings = upgrade(88, 0);
        assertThat(read(MODELS + "block/template_sign_rot_0.json")).contains("elements");
        assertThat(read(MODELS + "block/oak_sign_rot_0.json")).contains("minecraft:block/sign_rot_0\"");
        assertThat(warnings).anyMatch(w -> w.contains("Retained legacy resource"));
    }

    @Test
    void aliasesPillarTextureWithSidecarAndRewritesModelTexture() throws IOException {
        writeModernMcmeta(87, 0);
        writeText(TEXTURES + "block/purpur_pillar.png", "png");
        writeText(TEXTURES + "block/purpur_pillar.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeText(MODELS + "block/purpur_pillar.json", "{\"textures\":{\"side\":\"minecraft:block/purpur_pillar\"}}");
        upgrade(88, 0);
        assertThat(temp.resolve(TEXTURES + "block/purpur_pillar_side.png")).exists();
        assertThat(temp.resolve(TEXTURES + "block/purpur_pillar_side.png.mcmeta")).exists();
        assertThat(read(MODELS + "block/purpur_pillar.json")).contains("minecraft:block/purpur_pillar_side");
    }

    @Test
    void removesRetiredFriendsSpritesButKeepsLiveOnes() throws IOException {
        writeModernMcmeta(87, 0);
        writeText(SPRITES + "friends/multiplayer/invite.png", "png");
        writeText(SPRITES + "friends/multiplayer/join_request.png", "png");
        writeText(SPRITES + "friends/accept.png", "png");
        List<String> warnings = upgrade(88, 0);
        assertThat(temp.resolve(SPRITES + "friends/multiplayer/invite.png")).doesNotExist();
        assertThat(temp.resolve(SPRITES + "friends/multiplayer/join_request.png")).doesNotExist();
        assertThat(temp.resolve(SPRITES + "friends/accept.png")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("friends multiplayer screen was removed"));
    }

    @Test
    void leavesUnrelatedPackQuiet() throws IOException {
        writeModernMcmeta(87, 0);
        writeText(MODELS + "block/custom.json", "{\"parent\":\"minecraft:block/stone\"}");
        List<String> warnings = upgrade(88, 0);
        assertThat(warnings).noneMatch(w -> w.contains("Format 88"));
    }

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String read(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
