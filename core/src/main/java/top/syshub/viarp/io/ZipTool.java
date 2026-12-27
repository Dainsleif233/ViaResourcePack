package top.syshub.viarp.io;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** 仅用 JDK 解压和生成资源包 ZIP。 */
public final class ZipTool {

    /** 使用 JDK 默认压缩等级（当前为 6）；对应 {@link Deflater#DEFAULT_COMPRESSION}。 */
    public static final int DEFAULT_COMPRESSION = Deflater.DEFAULT_COMPRESSION;
    /** 不压缩，条目以 {@link ZipEntry#STORED} 写入。 */
    public static final int NO_COMPRESSION = Deflater.NO_COMPRESSION;
    /** 最高 DEFLATE 压缩等级。 */
    public static final int BEST_COMPRESSION = Deflater.BEST_COMPRESSION;

    private static final int MAX_ENTRIES = 200_000;
    private static final int MAX_PATH_LENGTH = 1024;
    private static final int MAX_PATH_NODES = 2 * MAX_ENTRIES;
    private static final long MAX_ENTRY_BYTES = 256L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int MAX_BUFFERED_STORED_BYTES = 1024 * 1024;

    private ZipTool() {
        throw new UnsupportedOperationException();
    }

    /** Opens an indexed, read-only ZIP view without extracting its entries. */
    public static ZipResourceView openResourceView(Path zip) throws IOException {
        return new ZipResourceView(zip);
    }

    /** Read-only central-directory index with verified, bounded entry streams. */
    public static final class ZipResourceView implements ResourceFileView, Closeable {
        private final ZipFile archive;
        private final Map<String, ZipEntry> entries = new HashMap<String, ZipEntry>();
        private final List<String> files;
        private final List<String> directories;

        private ZipResourceView(Path zip) throws IOException {
            this.archive = new ZipFile(zip.toFile());
            List<String> fileNames = new ArrayList<String>();
            Set<String> directoryNames = new TreeSet<String>();
            try {
                if (archive.size() > MAX_ENTRIES) {
                    throw new IOException("Too many ZIP entries: " + archive.size());
                }
                Path validationRoot = zip.toAbsolutePath().normalize().getParent();
                ZipLayout layout = new ZipLayout();
                Enumeration<? extends ZipEntry> declared = archive.entries();
                long declaredTotal = 0;
                while (declared.hasMoreElements()) {
                    ZipEntry entry = declared.nextElement();
                    String name = relative(entry);
                    layout.add(validationRoot, name, entry.isDirectory());
                    addParentDirectories(name, directoryNames);
                    if (entry.isDirectory()) {
                        directoryNames.add(name + '/');
                    } else {
                        long size = entry.getSize();
                        if (size < 0 || size > MAX_ENTRY_BYTES || size > MAX_TOTAL_BYTES - declaredTotal) {
                            throw new IOException("ZIP data exceeds resource view budget: " + entry.getName());
                        }
                        declaredTotal += size;
                        fileNames.add(name);
                        entries.put(name, entry);
                    }
                }
                Collections.sort(fileNames);
                this.files = Collections.unmodifiableList(fileNames);
                this.directories = Collections.unmodifiableList(new ArrayList<String>(directoryNames));
            } catch (IOException | RuntimeException failure) {
                try {
                    archive.close();
                } catch (IOException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
                throw failure;
            }
        }

        @Override
        public List<String> files() {
            return files;
        }

        public List<String> directories() {
            return directories;
        }

        public boolean hasFile(String relative) {
            return entries.containsKey(relative);
        }

        public boolean hasDirectory(String relative) {
            return Collections.binarySearch(directories, relative.endsWith("/") ? relative : relative + '/') >= 0;
        }

        @Override
        public long size(String relative) throws IOException {
            ZipEntry entry = entries.get(relative);
            if (entry == null) {
                throw new IOException("ZIP resource does not exist: " + relative);
            }
            return entry.getSize();
        }

        @Override
        public InputStream openInputStream(final String relative) throws IOException {
            final ZipEntry entry = entries.get(relative);
            if (entry == null) {
                throw new IOException("ZIP resource does not exist: " + relative);
            }
            return new FilterInputStream(archive.getInputStream(entry)) {
                private final CRC32 crc = new CRC32();
                private long count;
                private boolean verified;

                @Override
                public int read() throws IOException {
                    int value = super.read();
                    if (value < 0) {
                        verify();
                    } else {
                        crc.update(value);
                        checkCount(1);
                    }
                    return value;
                }

                @Override
                public int read(byte[] buffer, int offset, int length) throws IOException {
                    int read = super.read(buffer, offset, length);
                    if (read < 0) {
                        verify();
                    } else if (read > 0) {
                        crc.update(buffer, offset, read);
                        checkCount(read);
                    }
                    return read;
                }

                private void checkCount(int amount) throws IOException {
                    count += amount;
                    if (count > MAX_ENTRY_BYTES || count > MAX_TOTAL_BYTES) {
                        throw new IOException("ZIP data exceeds resource view budget: " + entry.getName());
                    }
                    if (entry.getSize() >= 0 && count > entry.getSize()) {
                        throw badEntry(entry);
                    }
                }

                private void verify() throws IOException {
                    if (verified) {
                        return;
                    }
                    if (entry.getSize() != count || entry.getCrc() != crc.getValue()) {
                        throw badEntry(entry);
                    }
                    verified = true;
                }
            };
        }

        @Override
        public void close() throws IOException {
            archive.close();
        }

        private static void addParentDirectories(String path, Set<String> directories) {
            int slash = path.indexOf('/');
            while (slash >= 0) {
                directories.add(path.substring(0, slash + 1));
                slash = path.indexOf('/', slash + 1);
            }
        }
    }

    /** 解压到空的工作树；拒绝歧义路径、覆盖条目和超出解压预算的输入。 */
    public static void extract(Path zip, Path target) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        Files.createDirectories(root);
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("ZIP extraction target is not a directory");
        }
        try (DirectoryStream<Path> contents = Files.newDirectoryStream(root)) {
            if (contents.iterator().hasNext()) {
                throw new IOException("ZIP extraction target must be empty");
            }
        }
        try (ZipFile file = new ZipFile(zip.toFile())) {
            if (file.size() > MAX_ENTRIES) {
                throw new IOException("Too many ZIP entries: " + file.size());
            }
            ZipLayout layout = new ZipLayout();
            Enumeration<? extends ZipEntry> declared = file.entries();
            while (declared.hasMoreElements()) {
                ZipEntry entry = declared.nextElement();
                layout.add(root, relative(entry), entry.isDirectory());
            }
            long total = 0;
            byte[] buffer = new byte[65536];
            CRC32 crc = new CRC32();
            Set<Path> directories = new HashSet<Path>();
            directories.add(root);
            Enumeration<? extends ZipEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                Path out = root.resolve(relative(entry));
                if (entry.isDirectory()) {
                    createOnce(out, directories);
                    continue;
                }
                long limit = Math.min(MAX_ENTRY_BYTES, MAX_TOTAL_BYTES - total);
                if (entry.getSize() > limit) {
                    throw new IOException("ZIP data exceeds extraction budget: " + name);
                }
                createOnce(out.getParent(), directories);
                crc.reset();
                long written;
                try (InputStream input = file.getInputStream(entry)) {
                    long size = entry.getSize();
                    if (size >= 0 && size <= buffer.length) {
                        // 小条目复用同一个缓冲区；校验后只写一次，不为每个文件新建缓冲流。
                        int count = 0;
                        while (count < size) {
                            int read = input.read(buffer, count, (int) size - count);
                            if (read == -1) {
                                break;
                            }
                            count += read;
                        }
                        if (count != size || input.read() != -1) {
                            throw badEntry(entry);
                        }
                        crc.update(buffer, 0, count);
                        verifyEntry(entry, count, crc);
                        try (OutputStream output = newEntryOutput(out)) {
                            output.write(buffer, 0, count);
                        }
                        written = count;
                    } else {
                        written = extractLargeEntry(input, out, entry, buffer, crc, limit);
                    }
                } catch (ZipException e) {
                    String label = name.replaceAll("\\p{Cntrl}", "?");
                    throw new IOException("Cannot read ZIP entry " + label + ": " + e.getMessage(), e);
                }
                total += written;
            }
        }
    }

    private static void createOnce(Path directory, Set<Path> directories) throws IOException {
        if (directories.add(directory)) {
            Files.createDirectories(directory);
        }
    }

    private static OutputStream newEntryOutput(Path path) throws IOException {
        return Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private static long extractLargeEntry(InputStream input, Path path, ZipEntry entry, byte[] buffer,
                                          CRC32 crc, long limit) throws IOException {
        long written = 0;
        try (OutputStream output = new BufferedOutputStream(newEntryOutput(path))) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                written += count;
                if (written > limit) {
                    throw new IOException("ZIP data exceeds extraction budget: " + entry.getName());
                }
                crc.update(buffer, 0, count);
                output.write(buffer, 0, count);
            }
        }
        verifyEntry(entry, written, crc);
        return written;
    }

    private static void verifyEntry(ZipEntry entry, long size, CRC32 crc) throws IOException {
        if (entry.getSize() != size || entry.getCrc() != crc.getValue()) {
            throw badEntry(entry);
        }
    }

    private static IOException badEntry(ZipEntry entry) {
        return new IOException("ZIP entry size or checksum does not match its contents: " + entry.getName());
    }

    private static String relative(ZipEntry entry) {
        String name = entry.getName();
        return entry.isDirectory() ? name.substring(0, name.length() - 1) : name;
    }

    /** 在开始写入前检查完整布局，包括 ZIP 中没有单独条目的隐含父目录。 */
    private static final class ZipLayout {
        private final ZipNode root = new ZipNode("", true);
        private int remaining = MAX_PATH_NODES;

        void add(Path destination, String relative, boolean isDirectory) throws IOException {
            if (relative.length() > MAX_PATH_LENGTH || relative.indexOf('\\') >= 0 || relative.indexOf(':') >= 0) {
                throw new IOException("Invalid ZIP entry path: " + relative);
            }
            String[] segments = relative.split("/", -1);
            ZipNode node = root;
            for (int i = 0; i < segments.length; i++) {
                String part = segments[i];
                if (part.isEmpty() || ".".equals(part) || "..".equals(part)
                        || part.endsWith(".") || part.endsWith(" ")) {
                    throw new IOException("Invalid ZIP entry path: " + relative);
                }
                boolean directory = isDirectory || i < segments.length - 1;
                if (node.children == null) {
                    node.children = new HashMap<String, ZipNode>();
                }
                String key = part.toLowerCase(Locale.ROOT);
                ZipNode child = node.children.get(key);
                if (child == null) {
                    if (remaining-- <= 0) {
                        throw new IOException("Too many distinct ZIP paths and implicit directories");
                    }
                    child = new ZipNode(part, directory);
                    node.children.put(key, child);
                } else if (!child.spelling.equals(part) || child.directory != directory) {
                    throw new IOException("Conflicting ZIP entry path: " + relative);
                }
                node = child;
            }
            if (node.listed) {
                throw new IOException("Duplicate ZIP entry: " + relative);
            }
            node.listed = true;
            // 还要让当前平台解析一次，例如 Windows 下不能使用某些字符。
            if (!destination.resolve(relative).startsWith(destination)) {
                throw new IOException("ZIP entry escapes the target directory: " + relative);
            }
        }
    }

    private static final class ZipNode {
        private final String spelling;
        private final boolean directory;
        private boolean listed;
        private Map<String, ZipNode> children;

        ZipNode(String spelling, boolean directory) {
            this.spelling = spelling;
            this.directory = directory;
        }
    }

    /**
     * 把 [source] 目录打包成 [zip]（不含根目录本身）。
     *
     * <p>条目按路径排序、时间戳固定为 0，让同样的输入产出逐字节相同的 zip——
     * 这样服务器包的 SHA-1 校验与我们自己的缓存键都是稳定的。
     */
    public static void pack(final Path source, Path zip) throws IOException {
        pack(source, zip, DEFAULT_COMPRESSION);
    }

    /**
     * 把 [source] 目录打包成 [zip]，并指定压缩等级。
     *
     * <p>{@code compressionLevel} 为 0 时所有条目使用 {@link ZipEntry#STORED}（不压缩）；
     * 1–9 使用 DEFLATE 对应等级；{@code -1}（{@link #DEFAULT_COMPRESSION}）使用 JDK 默认等级。
     * 条目仍按路径排序、时间戳固定为 0。
     */
    public static void pack(final Path source, Path zip, int compressionLevel) throws IOException {
        requireValidCompressionLevel(compressionLevel);
        packInternal(source, zip, compressionLevel);
    }

    /** 按当前逻辑资源视图写 ZIP，暂存改动直接流入归档，不必先冲刷到工作树。 */
    public static void pack(ResourceFileView source, Path zip, int compressionLevel) throws IOException {
        requireValidCompressionLevel(compressionLevel);
        Path absoluteZip = zip.toAbsolutePath().normalize();
        Path parent = absoluteZip.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        List<String> names = source.files();
        if (names.size() > MAX_ENTRIES) {
            throw new IOException("Too many resource files: " + names.size());
        }
        Path validationRoot = parent == null ? absoluteZip.getRoot() : parent;
        ZipLayout layout = new ZipLayout();
        List<PackEntry> files = new ArrayList<PackEntry>(names.size());
        for (String name : names) {
            layout.add(validationRoot, name, false);
            files.add(new PackEntry(source, name));
        }
        sortEntries(files);
        writeEntries(files, zip, compressionLevel);
    }

    /** 判断压缩等级是否合法：-1（默认）、0（不压缩）到 9。 */
    public static boolean isValidCompressionLevel(int compressionLevel) {
        return compressionLevel >= DEFAULT_COMPRESSION && compressionLevel <= BEST_COMPRESSION;
    }

    private static void requireValidCompressionLevel(int compressionLevel) {
        if (!isValidCompressionLevel(compressionLevel)) {
            throw new IllegalArgumentException("compressionLevel must be -1 (default), 0 (stored), or 1..9: "
                    + compressionLevel);
        }
    }

    private static void packInternal(final Path source, Path zip, int compressionLevel) throws IOException {
        Path parent = zip.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final List<PackEntry> files = new ArrayList<PackEntry>();
        Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!attrs.isRegularFile() || attrs.isSymbolicLink()) {
                    throw new IOException("Not a regular pack resource: " + file);
                }
                files.add(new PackEntry(file, relative(source, file)));
                return FileVisitResult.CONTINUE;
            }
        });
        sortEntries(files);
        writeEntries(files, zip, compressionLevel);
    }

    private static void sortEntries(List<PackEntry> files) {
        Collections.sort(files, new Comparator<PackEntry>() {
            @Override
            public int compare(PackEntry a, PackEntry b) {
                return a.name.compareTo(b.name);
            }
        });
    }

    private static void writeEntries(List<PackEntry> files, Path zip, int compressionLevel) throws IOException {
        Path parent = zip.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(zip)));
        if (compressionLevel > NO_COMPRESSION) {
            out.setLevel(compressionLevel);
        }
        try {
            for (PackEntry packedFile : files) {
                ZipEntry entry = new ZipEntry(packedFile.name);
                entry.setTime(0L);
                byte[] buffered = null;
                if (compressionLevel == NO_COMPRESSION) {
                    long length = packedFile.size();
                    entry.setMethod(ZipEntry.STORED);
                    if (length <= MAX_BUFFERED_STORED_BYTES) {
                        buffered = readSmallEntry(packedFile, (int) length);
                        length = buffered.length;
                        CRC32 crc = new CRC32();
                        crc.update(buffered);
                        entry.setCrc(crc.getValue());
                    } else {
                        entry.setCrc(crc32(packedFile));
                    }
                    entry.setSize(length);
                    entry.setCompressedSize(length);
                }
                out.putNextEntry(entry);
                if (buffered != null) {
                    out.write(buffered);
                } else {
                    try (InputStream in = packedFile.openInputStream()) {
                        PathIo.copyStream(in, out);
                    }
                }
                out.closeEntry();
            }
        } finally {
            out.close();
        }
    }

    private static byte[] readSmallEntry(PackEntry file, int expectedSize) throws IOException {
        if (file.path != null) {
            return Files.readAllBytes(file.path);
        }
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream(expectedSize);
        try (InputStream input = file.openInputStream()) {
            PathIo.copyStream(input, bytes);
        }
        byte[] result = bytes.toByteArray();
        if (result.length != expectedSize) {
            throw new IOException("Resource changed while packaging ZIP entry: " + file.name);
        }
        return result;
    }

    private static long crc32(PackEntry file) throws IOException {
        CRC32 crc = new CRC32();
        try (InputStream in = file.openInputStream()) {
            byte[] buffer = new byte[65536];
            for (int count; (count = in.read(buffer)) != -1;) {
                crc.update(buffer, 0, count);
            }
        }
        return crc.getValue();
    }

    private static final class PackEntry {
        private final Path path;
        private final ResourceFileView view;
        private final String name;

        PackEntry(Path path, String name) {
            this.path = path;
            this.view = null;
            this.name = name;
        }

        PackEntry(ResourceFileView view, String name) {
            this.path = null;
            this.view = view;
            this.name = name;
        }

        long size() throws IOException {
            return path == null ? view.size(name) : Files.size(path);
        }

        InputStream openInputStream() throws IOException {
            return path == null ? view.openInputStream(name) : Files.newInputStream(path);
        }
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }
}
