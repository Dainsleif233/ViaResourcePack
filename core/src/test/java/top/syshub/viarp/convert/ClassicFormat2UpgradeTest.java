package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class ClassicFormat2UpgradeTest {

    private static final String ARROW_OLD = "assets/minecraft/textures/entity/arrow.png";
    private static final String ARROW_NEW = "assets/minecraft/textures/entity/projectiles/arrow.png";
    private static final String ICONS = "assets/minecraft/textures/gui/icons.png";
    private static final String BARS = "assets/minecraft/textures/gui/bars.png";
    private static final String CLOCK_MODEL = "assets/minecraft/models/item/clock.json";
    private static final String CLOCK_TEXTURE = "assets/minecraft/textures/items/clock.png";
    private static final String FIRE_BLOCKSTATE = "assets/minecraft/blockstates/fire.json";

    @TempDir
    Path temp;

    @Test
    void migratesArrowEntityTexture() throws IOException {
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        writeImage(ARROW_OLD, image);

        upgrade();

        assertThat(Files.exists(temp.resolve(ARROW_OLD))).isFalse();
        assertThat(Files.exists(temp.resolve(ARROW_NEW))).isTrue();
    }

    @Test
    void deletesArrowIfTargetAlreadyExists() throws IOException {
        BufferedImage img1 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        BufferedImage img2 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        writeImage(ARROW_OLD, img1);
        writeImage(ARROW_NEW, img2);

        upgrade();

        assertThat(Files.exists(temp.resolve(ARROW_OLD))).isFalse();
        assertThat(Files.exists(temp.resolve(ARROW_NEW))).isTrue();
    }

    @Test
    void slicesBossBarFromIconsToBars() throws IOException {
        BufferedImage icons = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        // 空底框 (0, 74, 182, 5)
        for (int y = 74; y < 79; y++) {
            for (int x = 0; x < 182; x++) {
                icons.setRGB(x, y, 0xFF444444);
            }
        }
        // 满血条 (0, 79, 182, 5)
        for (int y = 79; y < 84; y++) {
            for (int x = 0; x < 182; x++) {
                icons.setRGB(x, y, 0xFFFF00FF);
            }
        }
        writeImage(ICONS, icons);

        upgrade();

        assertThat(Files.exists(temp.resolve(BARS))).isTrue();
        UpgradePng.Png barsInfo = UpgradePng.dimensions(temp.resolve(BARS));
        assertThat(barsInfo.width).isEqualTo(256);
        assertThat(barsInfo.height).isEqualTo(256);

        BufferedImage bars = UpgradePng.scaledSheet(temp.resolve(BARS), 256, 256);
        // 第 0 行背景 (y = 0..4) 与填充 (y = 5..9)
        assertThat(bars.getRGB(10, 2)).isEqualTo(0xFF444444);
        assertThat(bars.getRGB(10, 7)).isEqualTo(0xFFFF00FF);
        // 第 5 行背景 (y = 50..54) 与填充 (y = 55..59)
        assertThat(bars.getRGB(10, 52)).isEqualTo(0xFF444444);
        assertThat(bars.getRGB(10, 57)).isEqualTo(0xFFFF00FF);
    }

    @Test
    void supportsHdScalingBossBar() throws IOException {
        int s = 2; // 512x512 高清
        BufferedImage icons = new BufferedImage(256 * s, 256 * s, BufferedImage.TYPE_INT_ARGB);
        for (int y = 74 * s; y < 79 * s; y++) {
            for (int x = 0; x < 182 * s; x++) {
                icons.setRGB(x, y, 0xFF333333);
            }
        }
        writeImage(ICONS, icons);

        upgrade();

        UpgradePng.Png barsInfo = UpgradePng.dimensions(temp.resolve(BARS));
        assertThat(barsInfo.width).isEqualTo(512);
        assertThat(barsInfo.height).isEqualTo(512);
    }

    @Test
    void upgradesCustomClockRootModelAndGeneratesOverrides() throws IOException {
        // 64 帧纵向条 (16x1024)
        BufferedImage strip = new BufferedImage(16, 16 * 64, BufferedImage.TYPE_INT_ARGB);
        for (int frame = 0; frame < 64; frame++) {
            for (int y = frame * 16; y < (frame + 1) * 16; y++) {
                for (int x = 0; x < 16; x++) {
                    strip.setRGB(x, y, 0xFF000000 | (frame << 16));
                }
            }
        }
        writeImage(CLOCK_TEXTURE, strip);

        // 自定义根模型
        String customModel = "{\"parent\":\"builtin/clock\",\"textures\":{\"layer0\":\"items/clock\"}}";
        writeText(CLOCK_MODEL, customModel);

        upgrade();

        // 验证旧的长条图已删除
        assertThat(Files.exists(temp.resolve(CLOCK_TEXTURE))).isFalse();

        // 验证纹理拆分成功
        assertThat(Files.exists(temp.resolve("assets/minecraft/textures/items/clock_00.png"))).isTrue();
        assertThat(Files.exists(temp.resolve("assets/minecraft/textures/items/clock_63.png"))).isTrue();

        // 验证根模型 parent 被改写为 item/generated 并注入 65 个 overrides，layer0 指向 items/clock_00
        String upgradedJson = new String(Files.readAllBytes(temp.resolve(CLOCK_MODEL)), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(upgradedJson);
        assertThat(root.get("parent")).isEqualTo("item/generated");
        Map<String, Object> textures = JsonAccess.object(root.get("textures"));
        assertThat(textures.get("layer0")).isEqualTo("items/clock_00");
        List<?> overrides = JsonAccess.array(root, "overrides");
        assertThat(overrides).hasSize(65);

        // 验证子帧模型生成成功
        assertThat(Files.exists(temp.resolve("assets/minecraft/models/item/clock_00.json"))).isTrue();
        assertThat(Files.exists(temp.resolve("assets/minecraft/models/item/clock_63.json"))).isTrue();
    }

    @Test
    void deletesClockStripIfFramesAlreadyExist() throws IOException {
        BufferedImage strip = new BufferedImage(16, 16 * 64, BufferedImage.TYPE_INT_ARGB);
        writeImage(CLOCK_TEXTURE, strip);
        writeText(CLOCK_TEXTURE + ".mcmeta", "{\"animation\":{}}");
        BufferedImage frame0 = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        writeImage("assets/minecraft/textures/items/clock_00.png", frame0);

        upgrade();

        assertThat(Files.exists(temp.resolve(CLOCK_TEXTURE))).isFalse();
        assertThat(Files.exists(temp.resolve(CLOCK_TEXTURE + ".mcmeta"))).isFalse();
        assertThat(Files.exists(temp.resolve("assets/minecraft/textures/items/clock_00.png"))).isTrue();
    }

    @Test
    void cleansFireBlockStateLegacyProperties() throws IOException {
        String legacyFire = "{\"variants\":{\"age=0,alt=false,east=false,flip=false,north=false,south=false,upper=1,west=false\":{\"model\":\"fire_floor0\"},"
                + "\"age=0,alt=true,east=false,flip=true,north=false,south=false,upper=0,west=false\":{\"model\":\"fire_floor1\"}}}";
        writeText(FIRE_BLOCKSTATE, legacyFire);

        upgrade();

        String cleanedJson = new String(Files.readAllBytes(temp.resolve(FIRE_BLOCKSTATE)), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(cleanedJson);
        Map<String, Object> variants = JsonAccess.object(root.get("variants"));
        assertThat(variants).isNotNull();

        for (String key : variants.keySet()) {
            assertThat(key).doesNotContain("flip=");
            assertThat(key).doesNotContain("alt=");
            assertThat(key).doesNotContain("upper=");
            assertThat(key).contains("up=");
        }

        // upper=1 应映射为 up=true，upper=0 应映射为 up=false
        assertThat(variants.keySet()).anyMatch(k -> k.contains("up=true"));
        assertThat(variants.keySet()).anyMatch(k -> k.contains("up=false"));
    }

    @Test
    void movesArrowSidecarPairedWithTexture() throws IOException {
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        writeImage(ARROW_OLD, image);
        writeText(ARROW_OLD + ".mcmeta", "{\"animation\":{}}");

        upgrade();

        assertThat(Files.exists(temp.resolve(ARROW_OLD))).isFalse();
        assertThat(Files.exists(temp.resolve(ARROW_OLD + ".mcmeta"))).isFalse();
        assertThat(Files.exists(temp.resolve(ARROW_NEW))).isTrue();
        assertThat(Files.exists(temp.resolve(ARROW_NEW + ".mcmeta"))).isTrue();
    }

    @Test
    void deletesPairedArrowSidecarWhenTargetExists() throws IOException {
        BufferedImage img1 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        BufferedImage img2 = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        writeImage(ARROW_OLD, img1);
        writeText(ARROW_OLD + ".mcmeta", "{\"animation\":{}}");
        writeImage(ARROW_NEW, img2);

        upgrade();

        assertThat(Files.exists(temp.resolve(ARROW_OLD))).isFalse();
        assertThat(Files.exists(temp.resolve(ARROW_OLD + ".mcmeta"))).isFalse();
        assertThat(Files.exists(temp.resolve(ARROW_NEW))).isTrue();
        // 原版新路径贴图没有 sidecar，旧 sidecar 不得迁移到新路径上造成错配
        assertThat(Files.exists(temp.resolve(ARROW_NEW + ".mcmeta"))).isFalse();
    }

    @Test
    void warnsUnmappedLegacySoundFilesInsteadOfSilentKeep() throws IOException {
        writeText("assets/minecraft/records/fake_disc.ogg", "dummy audio");

        List<String> warnings = upgrade();

        assertThat(Files.exists(temp.resolve("assets/minecraft/records/fake_disc.ogg"))).isTrue();
        assertThat(warnings).anyMatch(w -> w.contains("records/fake_disc.ogg") && w.contains("no verified format 2 mapping"));
    }

    @Test
    void migratesLegacySoundFilesAndDeletesOld() throws IOException {
        writeText("assets/minecraft/music/calm1.ogg", "dummy audio");

        upgrade();

        assertThat(Files.exists(temp.resolve("assets/minecraft/music/calm1.ogg"))).isFalse();
        assertThat(Files.exists(temp.resolve("assets/minecraft/sounds/music/game/calm1.ogg"))).isTrue();
    }

    @Test
    void deletesLegacySoundFilesIfTargetAlreadyExists() throws IOException {
        writeText("assets/minecraft/music/calm1.ogg", "dummy old");
        writeText("assets/minecraft/sounds/music/game/calm1.ogg", "dummy modern");

        upgrade();

        assertThat(Files.exists(temp.resolve("assets/minecraft/music/calm1.ogg"))).isFalse();
        assertThat(Files.exists(temp.resolve("assets/minecraft/sounds/music/game/calm1.ogg"))).isTrue();
    }

    @Test
    void migratesSoundEventsAndDeletesOldEventKeys() throws IOException {
        String soundsJson = "{\"ambient.weather.thunder\":{\"sounds\":[\"weather/thunder1\"]}}";
        writeText("assets/minecraft/sounds.json", soundsJson);

        upgrade();

        String upgraded = new String(Files.readAllBytes(temp.resolve("assets/minecraft/sounds.json")), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(upgraded);
        assertThat(root.containsKey("ambient.weather.thunder")).isFalse();
        assertThat(root.containsKey("entity.lightning.thunder")).isTrue();
    }

    @Test
    void deletesOldSoundEventIfTargetAlreadyExists() throws IOException {
        String soundsJson = "{\"ambient.weather.thunder\":{\"sounds\":[\"weather/thunder1\"]},"
                + "\"entity.lightning.thunder\":{\"sounds\":[\"weather/thunder2\"]}}";
        writeText("assets/minecraft/sounds.json", soundsJson);

        upgrade();

        String upgraded = new String(Files.readAllBytes(temp.resolve("assets/minecraft/sounds.json")), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(upgraded);
        assertThat(root.containsKey("ambient.weather.thunder")).isFalse();
        assertThat(root.containsKey("entity.lightning.thunder")).isTrue();
    }

    @Test
    void deletesEarlyTextureIfTargetAlreadyExistsAndRewritesModel() throws IOException {
        BufferedImage oldImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        BufferedImage newImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        writeImage("assets/minecraft/textures/items/fish_cooked.png", oldImg);
        writeImage("assets/minecraft/textures/items/fish_cod_cooked.png", newImg);
        writeText("assets/minecraft/models/item/cooked_fish.json",
                "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"items/fish_cooked\"}}");

        upgrade();

        assertThat(Files.exists(temp.resolve("assets/minecraft/textures/items/fish_cooked.png"))).isFalse();
        assertThat(Files.exists(temp.resolve("assets/minecraft/textures/items/fish_cod_cooked.png"))).isTrue();

        String modelJson = new String(Files.readAllBytes(temp.resolve("assets/minecraft/models/item/cooked_fish.json")), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(modelJson);
        Map<String, Object> textures = JsonAccess.object(root.get("textures"));
        assertThat(textures.get("layer0")).isEqualTo("items/fish_cod_cooked");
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
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
        writeMcmeta();
    }

    private void writeMcmeta() throws IOException {
        Path mcmeta = temp.resolve("pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            Files.write(mcmeta, "{\"pack\":{\"pack_format\":1,\"description\":\"test\"}}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(2), false);
    }
}
