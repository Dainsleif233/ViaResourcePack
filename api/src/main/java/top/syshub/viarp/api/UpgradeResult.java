package top.syshub.viarp.api;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import top.syshub.viarp.pack.PackFormat;

/** 一次成功转换的结果摘要；转换产物已经写入 {@link #output()}。 */
public final class UpgradeResult {

    private final Path source;
    private final Path output;
    private final PackFileKind outputKind;
    private final PackFormat sourceFormat;
    private final PackFormat targetFormat;
    private final List<String> changedFiles;
    private final List<String> warnings;

    UpgradeResult(Path source, Path output, PackFileKind outputKind, PackFormat sourceFormat,
                   PackFormat targetFormat, List<String> changedFiles, List<String> warnings) {
        this.source = source;
        this.output = output;
        this.outputKind = outputKind;
        this.sourceFormat = sourceFormat;
        this.targetFormat = targetFormat;
        this.changedFiles = Collections.unmodifiableList(new ArrayList<String>(changedFiles));
        this.warnings = Collections.unmodifiableList(new ArrayList<String>(warnings));
    }

    /** 规范化后的绝对源路径。 */
    public Path source() {
        return source;
    }

    /** 规范化后的绝对输出路径。 */
    public Path output() {
        return output;
    }

    /** 实际写出的产物形态。 */
    public PackFileKind outputKind() {
        return outputKind;
    }

    /** 识别出的源格式。 */
    public PackFormat sourceFormat() {
        return sourceFormat;
    }

    /** 实际写入的目标格式。 */
    public PackFormat targetFormat() {
        return targetFormat;
    }

    /** 改动文件数，等于 {@link #changedFiles()} 的大小。 */
    public int filesChanged() {
        return changedFiles.size();
    }

    /**
     * 相对资源包根目录的改动路径，按字典序排列。
     *
     * <p>包含新增、内容变化及被删除的文件；被删除的路径在输出中不再存在。
     */
    public List<String> changedFiles() {
        return changedFiles;
    }

    /** 迁移过程中产生的告警，顺序与核心迁移报告一致；没有告警时为空列表。 */
    public List<String> warnings() {
        return warnings;
    }
}
