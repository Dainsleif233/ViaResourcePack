package top.syshub.viarp.pack;

/** 一个闭区间 pack_format 范围（两端都含）。 */
public final class PackFormatRange {

    private final PackFormat min;
    private final PackFormat max;

    public PackFormatRange(PackFormat min, PackFormat max) {
        this.min = min;
        this.max = max;
    }

    public static PackFormatRange single(PackFormat format) {
        return new PackFormatRange(format, format);
    }

    public PackFormat min() {
        return min;
    }

    public PackFormat max() {
        return max;
    }

    /** 用完整 major/minor 判断闭区间；未知格式不参与兼容判断。 */
    public boolean contains(PackFormat format) {
        return format.isKnown() && min.isKnown() && max.isKnown()
                && format.compareTo(min) >= 0 && format.compareTo(max) <= 0;
    }

    @Override
    public String toString() {
        return min.equals(max) ? min.toString() : min + "-" + max;
    }
}
