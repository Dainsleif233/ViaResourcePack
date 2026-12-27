package top.syshub.viarp.api;

import java.nio.file.Path;
import java.util.Objects;

import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackFormat;

/**
 * 一次纯转换请求。
 *
 * <p>目标格式默认是 {@link ViaResourcePack#latestTarget()}；输出形态默认跟随输入；
 * 默认不覆盖已存在的输出。路径的有效性在 {@link ViaResourcePack#convert(UpgradeRequest)}
 * 时检查。
 */
public final class UpgradeRequest {

    /** 默认压缩等级（-1，使用 JDK 默认等级）。 */
    public static final int DEFAULT_COMPRESSION = ZipTool.DEFAULT_COMPRESSION;
    /** 不压缩输出 ZIP（0，条目使用 STORED）。 */
    public static final int NO_COMPRESSION = ZipTool.NO_COMPRESSION;
    /** 最高压缩等级（9）。 */
    public static final int BEST_COMPRESSION = ZipTool.BEST_COMPRESSION;

    private final Path source;
    private final Path output;
    private final PackFormat target;
    private final PackFileKind outputKind;
    private final boolean overwrite;
    private final int compressionLevel;

    private UpgradeRequest(Builder builder) {
        this.source = builder.source;
        this.output = builder.output;
        this.target = builder.target;
        this.outputKind = builder.outputKind;
        this.overwrite = builder.overwrite;
        this.compressionLevel = builder.compressionLevel;
    }

    /** 以必填的源与输出路径创建请求构造器。 */
    public static Builder builder(Path source, Path output) {
        return new Builder(source, output);
    }

    /** 源资源包路径（文件或目录）。 */
    public Path source() {
        return source;
    }

    /** 输出路径（文件或目录）。 */
    public Path output() {
        return output;
    }

    /** 目标资源包格式，默认是当前构建的最高支持版本。 */
    public PackFormat target() {
        return target;
    }

    /** 请求的输出形态；{@code null} 表示跟随输入形态。 */
    public PackFileKind outputKind() {
        return outputKind;
    }

    /** 输出已存在时是否允许替换。 */
    public boolean overwrite() {
        return overwrite;
    }

    /** 输出 ZIP 的压缩等级：-1（默认）、0（不压缩）到 9。 */
    public int compressionLevel() {
        return compressionLevel;
    }

    /** {@link UpgradeRequest} 的链式构造器。 */
    public static final class Builder {

        private final Path source;
        private final Path output;
        private PackFormat target = ViaResourcePack.latestTarget();
        private PackFileKind outputKind;
        private boolean overwrite;
        private int compressionLevel = DEFAULT_COMPRESSION;

        private Builder(Path source, Path output) {
            this.source = Objects.requireNonNull(source, "source");
            this.output = Objects.requireNonNull(output, "output");
        }

        /** 设置目标格式；必须是不高于 {@link ViaResourcePack#latestTarget()} 的已发行官方格式。 */
        public Builder target(PackFormat target) {
            this.target = Objects.requireNonNull(target, "target");
            return this;
        }

        /** 设置输出形态；传 {@code null} 恢复为跟随输入形态。 */
        public Builder outputKind(PackFileKind outputKind) {
            this.outputKind = outputKind;
            return this;
        }

        /** 是否允许替换已存在的输出路径（默认否）。 */
        public Builder overwrite(boolean overwrite) {
            this.overwrite = overwrite;
            return this;
        }

        /**
         * 设置输出 ZIP 的压缩等级：0 为不压缩（STORED），1–9 为 DEFLATE 等级，-1 为默认等级。
         * 输出目录时不生效。
         */
        public Builder compressionLevel(int compressionLevel) {
            this.compressionLevel = compressionLevel;
            return this;
        }

        public UpgradeRequest build() {
            return new UpgradeRequest(this);
        }
    }
}
