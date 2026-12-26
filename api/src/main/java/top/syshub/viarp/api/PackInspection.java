package top.syshub.viarp.api;

import java.nio.file.Path;

import top.syshub.viarp.pack.PackFormat;

/** {@link ViaResourcePack#inspect(Path, PackFormat)} 的只读识别结果，不修改任何文件。 */
public final class PackInspection {

    private final Path source;
    private final PackFileKind inputKind;
    private final boolean recognized;
    private final boolean legacyTexturePack;
    private final PackFormat format;
    private final PackFormat target;
    private final boolean upgradable;

    PackInspection(Path source, PackFileKind inputKind, boolean recognized, boolean legacyTexturePack,
                    PackFormat format, PackFormat target, boolean upgradable) {
        this.source = source;
        this.inputKind = inputKind;
        this.recognized = recognized;
        this.legacyTexturePack = legacyTexturePack;
        this.format = format;
        this.target = target;
        this.upgradable = upgradable;
    }

    /** 规范化后的绝对源路径。 */
    public Path source() {
        return source;
    }

    /** 源是单个文件（ZIP）还是目录。 */
    public PackFileKind inputKind() {
        return inputKind;
    }

    /** 是否识别出了当前构建已知的发行格式或旧纹理格式。 */
    public boolean isRecognized() {
        return recognized;
    }

    /** 是否是没有 pack.mcmeta 的旧纹理包（格式 0 / 0.1 为内部标记）。 */
    public boolean isLegacyTexturePack() {
        return legacyTexturePack;
    }

    /** 识别出的源格式；未识别时为 {@link PackFormat#UNKNOWN}。 */
    public PackFormat format() {
        return format;
    }

    /** 本次判断使用的目标格式。 */
    public PackFormat target() {
        return target;
    }

    /** 当前源是否可直接用 {@link ViaResourcePack#convert(UpgradeRequest)} 升级到 {@link #target()}。 */
    public boolean isUpgradable() {
        return upgradable;
    }
}
