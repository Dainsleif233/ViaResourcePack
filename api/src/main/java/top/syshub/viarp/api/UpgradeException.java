package top.syshub.viarp.api;

import java.io.IOException;

/** 纯转换 API 的失败结果；{@link #code()} 标出失败类别，底层原因保存在 cause 中。 */
public class UpgradeException extends IOException {

    private static final long serialVersionUID = 1L;

    private final ErrorCode code;

    public UpgradeException(ErrorCode code, String message) {
        super(message);
        if (code == null) {
            throw new NullPointerException("code");
        }
        this.code = code;
    }

    public UpgradeException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        if (code == null) {
            throw new NullPointerException("code");
        }
        this.code = code;
    }

    /** 稳定的错误分类。 */
    public ErrorCode code() {
        return code;
    }
}
