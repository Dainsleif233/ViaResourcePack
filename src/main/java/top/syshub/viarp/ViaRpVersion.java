package top.syshub.viarp;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import top.syshub.viarp.json.Json;

/**
 * 模组版本号解析器。
 *
 * <p>唯一权威数据源为 {@code gradle.properties} 中的 {@code version}。
 * 运行期优先通过 {@link FabricLoader} 获取已加载模组元数据中的版本号；
 * 非 Fabric 环境（如单元测试）从构建展开（processResources）后的 {@code fabric.mod.json} 类路径资源中解析。
 * 严禁硬编码任何默认或兜底版本号。
 */
public final class ViaRpVersion {

    public static final String MOD_ID = "viarp";

    private static volatile String cachedVersion;

    private ViaRpVersion() {
    }

    public static String get() {
        String version = cachedVersion;
        if (version != null) {
            return version;
        }
        synchronized (ViaRpVersion.class) {
            if (cachedVersion != null) {
                return cachedVersion;
            }
            cachedVersion = resolve();
            return cachedVersion;
        }
    }

    private static String resolve() {
        // 1. 正常运行期：从 FabricLoader 获取已加载模组元数据
        try {
            Optional<ModContainer> container = FabricLoader.getInstance().getModContainer(MOD_ID);
            if (container.isPresent()) {
                String version = container.get().getMetadata().getVersion().getFriendlyString();
                if (version != null && !version.trim().isEmpty()) {
                    return version.trim();
                }
            }
        } catch (Throwable ignored) {
            // 单测环境或非 Fabric 环境下 FabricLoader 未就绪
        }

        // 2. 类路径回退：从构建展开（processResources）后的 fabric.mod.json 中解析版本
        try (InputStream in = ViaRpVersion.class.getClassLoader().getResourceAsStream("fabric.mod.json")) {
            if (in != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
                String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
                if (text.startsWith("\uFEFF")) {
                    text = text.substring(1);
                }
                Map<String, Object> root = Json.parseObject(text);
                Object ver = root.get("version");
                if (ver instanceof String) {
                    String s = ((String) ver).trim();
                    if (!s.isEmpty() && !s.startsWith("${")) {
                        return s;
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read mod version from fabric.mod.json", e);
        }

        throw new IllegalStateException(
                "ViaResourcePack mod version could not be resolved from FabricLoader or fabric.mod.json. "
                        + "Version must be supplied via gradle.properties and processResources.");
    }
}
