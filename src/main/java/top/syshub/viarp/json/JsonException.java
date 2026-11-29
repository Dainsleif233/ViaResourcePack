package top.syshub.viarp.json;

import java.io.IOException;

/** JSON 解析失败。继承 {@link IOException} 以便与文件读写的错误处理合流。 */
public class JsonException extends IOException {

    private static final long serialVersionUID = 1L;

    public JsonException(String message) {
        super(message);
    }

    public JsonException(String message, Throwable cause) {
        super(message, cause);
    }
}
