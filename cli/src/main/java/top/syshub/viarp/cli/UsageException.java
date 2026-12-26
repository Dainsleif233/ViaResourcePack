package top.syshub.viarp.cli;

/** 命令行语法或参数错误（退出码 2），与 API 返回的 {@link top.syshub.viarp.api.UpgradeException} 区分。 */
final class UsageException extends Exception {

    private static final long serialVersionUID = 1L;

    UsageException(String message) {
        super(message);
    }
}
