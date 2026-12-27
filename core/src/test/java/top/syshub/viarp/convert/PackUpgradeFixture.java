package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

/**
 * 所有迁移测试共用的黑盒夹具：测试只通过公开的 ResourcePackUpgrader 入口操作一个真实资源包目录，
 * 并检查落盘产物，不直接构造工作区、索引、缓存或任何单节点迁移类。
 */
abstract class PackUpgradeFixture {

    @TempDir
    protected Path temp;

    protected void writePack(int format) throws IOException {
        writePack(format, 0);
    }

    protected void writePack(int major, int minor) throws IOException {
        if (major <= 64 && minor == 0) {
            writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"description\":\"test\"}}");
        } else {
            writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                    + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
        }
    }

    protected void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    protected void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    protected void writePng(String relative, int width, int height) throws IOException {
        writePng(relative, new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
    }

    protected void writePng(String relative, BufferedImage image) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        ImageIO.write(image, "png", target.toFile());
    }

    protected boolean exists(String relative) {
        return Files.exists(temp.resolve(relative));
    }

    protected String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    protected byte[] readBytes(String relative) throws IOException {
        return Files.readAllBytes(temp.resolve(relative));
    }

    protected BufferedImage readPng(String relative) throws IOException {
        return ImageIO.read(temp.resolve(relative).toFile());
    }

    protected Map<String, Object> readJson(String relative) throws IOException {
        return Json.parseObject(readText(relative));
    }

    protected List<String> upgrade(int target) throws IOException {
        return upgrade(PackFormat.of(target));
    }

    protected List<String> upgrade(int major, int minor) throws IOException {
        return upgrade(PackFormat.of(major, minor));
    }

    protected List<String> upgrade(PackFormat target) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), target, false);
    }

    /** 写入源声明并升级到目标格式；测试仍可先写资源、最后调用它。 */
    protected List<String> upgradeFrom(int source, int target) throws IOException {
        writePack(source);
        return upgrade(target);
    }

    protected List<String> upgradeFrom(int source, int targetMajor, int targetMinor) throws IOException {
        writePack(source);
        return upgrade(targetMajor, targetMinor);
    }

    protected void assertUpgradedFormat(int major, int minor) throws IOException {
        Map<String, Object> meta = readJson("pack.mcmeta");
        Map<String, Object> pack = top.syshub.viarp.json.JsonAccess.object(meta, "pack");
        if (major <= 64) {
            assertThat(pack.get("pack_format")).isEqualTo((long) major);
        } else {
            assertThat(pack.get("min_format")).isNotNull();
        }
    }
}
