package top.syshub.viarp.api;

import java.nio.file.Path;
import java.util.List;

import top.syshub.viarp.convert.PackFormatHistory;
import top.syshub.viarp.pack.PackFormat;

/**
 * ViaResourcePack 纯转换核心的公开 API。
 *
 * <p>本入口不依赖 Fabric 或 Minecraft，不读写游戏目录、配置或缓存，也不会修改源资源包：
 * 转换在临时工作目录中进行，成功后只把结果写到调用方指定的输出路径。
 */
public final class ViaResourcePack {

    private ViaResourcePack() {
        throw new UnsupportedOperationException();
    }

    /** 当前核心构建的版本号；读取不到清单版本时返回 {@code "unknown"}。 */
    public static String version() {
        Package owner = ViaResourcePack.class.getPackage();
        String version = owner == null ? null : owner.getImplementationVersion();
        return version == null || version.trim().isEmpty() ? "unknown" : version;
    }

    /** 当前构建支持的最高目标格式。 */
    public static PackFormat latestTarget() {
        return PackFormatHistory.LAST_CLIENT_TARGET;
    }

    /** 当前构建可接受的官方目标格式，按升序排列且不含内部旧纹理标记 0 / 0.1。 */
    public static List<PackFormat> supportedTargets() {
        return PackFormatHistory.clientFormats();
    }

    /** 以 {@link #latestTarget()} 为目标识别源资源包，不修改文件。 */
    public static PackInspection inspect(Path source) throws UpgradeException {
        return inspect(source, latestTarget());
    }

    /**
     * 识别源资源包并判断能否升级到指定目标，不修改文件。
     *
     * @throws UpgradeException 源路径不可读、不是合法资源包载体，或目标格式不受支持
     */
    public static PackInspection inspect(Path source, PackFormat target) throws UpgradeException {
        return ApiConversion.inspect(source, target);
    }

    /**
     * 把源资源包升级到目标格式并写入输出路径。
     *
     * <p>转换过程只读取源；输出默认跟随输入形态，也可以用 {@link UpgradeRequest.Builder#outputKind}
     * 指定 ZIP 或目录。输出已存在时必须显式允许覆盖。
     *
     * @throws UpgradeException 参数、源、升级路径或输出写入失败；{@link UpgradeException#code()} 给出类别
     */
    public static UpgradeResult convert(UpgradeRequest request) throws UpgradeException {
        return ApiConversion.convert(request);
    }
}
