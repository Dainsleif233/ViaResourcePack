package top.syshub.viarp.api;

/** 纯转换 API 支持的资源包容器形态。 */
public enum PackFileKind {
    /** 单个 ZIP 文件，含 .zip 后缀或任意合法的 ZIP 资源包文件。 */
    ZIP,
    /** 已解开的资源包目录，根目录下有 pack.mcmeta 或旧纹理布局。 */
    DIRECTORY
}
