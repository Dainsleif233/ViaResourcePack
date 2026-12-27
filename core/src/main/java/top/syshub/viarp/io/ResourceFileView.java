package top.syshub.viarp.io;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** 按逻辑路径读取当前资源视图，可合并磁盘文件与有界暂存改动。 */
public interface ResourceFileView {
    /** 返回排序无关的全部文件相对路径，不含目录项。 */
    List<String> files() throws IOException;

    /** 返回文件当前字节长度，不应隐式写回暂存内容。 */
    long size(String relative) throws IOException;

    /** 打开文件当前内容；调用方负责关闭流。 */
    InputStream openInputStream(String relative) throws IOException;
}