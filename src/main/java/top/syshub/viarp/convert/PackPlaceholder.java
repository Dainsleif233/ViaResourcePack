package top.syshub.viarp.convert;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import top.syshub.viarp.ViaRpPaths;
import top.syshub.viarp.io.PathIo;
import top.syshub.viarp.pack.PackFormat;
import top.syshub.viarp.pack.PackMetadata;

/** 只为缺少 pack.mcmeta 的旧纹理包提供可选条目；不会为更高格式的包伪造兼容性。 */
final class PackPlaceholder {

    private final ViaRpPaths paths;

    PackPlaceholder(ViaRpPaths paths) {
        this.paths = paths;
    }

    synchronized Path create(Path source, PackFormat target) throws IOException {
        // 保留原文件名，让老版本按路径文件名生成的 file/ ID 也保持不变。
        Path stub = paths.ensureStubDirectory(source.getFileName());
        Path meta = stub.resolve("pack.mcmeta");
        if (!Files.isRegularFile(meta, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.notExists(meta, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Invalid legacy texture pack placeholder metadata: " + meta);
            }
            Path temporary = Files.createTempFile(stub, ".metadata-", ".tmp");
            try {
                PathIo.writeString(temporary, PackMetadata.minimal(target,
                        "ViaResourcePack: legacy texture pack; upgraded when enabled"));
                Files.move(temporary, meta);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        return stub;
    }
}
