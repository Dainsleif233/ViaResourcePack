package top.syshub.viarp.api;

/** {@link UpgradeException} 的稳定错误分类，便于调用方不依赖文案而按类型处理。 */
public enum ErrorCode {
    /** 请求参数缺失、目标格式不受支持，或输入输出路径互相包含。 */
    INVALID_ARGUMENT,
    /** 源路径不存在、不可读、不是合法的 ZIP，或 pack.mcmeta 无法解析。 */
    INVALID_SOURCE,
    /** 源既不是已知发行格式的资源包，也不是可识别的旧纹理包。 */
    UNRECOGNIZED_PACK,
    /** 已识别源格式，但没有到目标格式的向上迁移路径（通常因为目标不比源新）。 */
    NO_UPGRADE_ROUTE,
    /** 输出路径已存在，而请求没有允许覆盖。 */
    OUTPUT_EXISTS,
    /** 读取、迁移或写入过程中失败。 */
    CONVERSION_FAILED
}
