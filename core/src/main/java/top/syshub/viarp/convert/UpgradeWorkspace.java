package top.syshub.viarp.convert;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.io.PathIo;
import top.syshub.viarp.io.ResourceFileView;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonException;

/** 迁移只能修改已隔离的工作树；逻辑路径统一用 '/'，不得隐式覆盖其他资源。 */
public final class UpgradeWorkspace implements ResourceFileView {

    public static final String VANILLA = "assets/minecraft/";
    private static final int MAX_TEXT_BYTES = 4 * 1024 * 1024;
    private static final int MAX_CACHED_TEXT_BYTES = 8 * 1024 * 1024;
    private static final int MAX_PENDING_TEXT_BYTES = 8 * 1024 * 1024;
    private static final int MAX_WARNINGS = 256;
    private static final int MAX_WARNING_LENGTH = 2048;

    private final Path root;
    private final ResourceIndex resourceIndex;
    private final WorkspaceSource source;
    private final Set<String> tombstones = new HashSet<String>();
    private List<String> mergedFiles;
    private final boolean bufferTextWrites;
    private final Map<String, CachedText> cachedText = new LinkedHashMap<String, CachedText>(16, 0.75f, true);
    private final Map<String, PendingText> pendingText = new LinkedHashMap<String, PendingText>(16, 0.75f, true);
    private int cachedTextBytes;
    private int pendingTextBytes;
    private final Set<String> warnings = new LinkedHashSet<String>();
    private boolean warningsTruncated;

    public UpgradeWorkspace(Path root) {
        this(root, null, false);
    }

    UpgradeWorkspace(Path root, boolean bufferTextWrites) {
        this(root, null, bufferTextWrites);
    }

    UpgradeWorkspace(Path root, WorkspaceSource source, boolean bufferTextWrites) {
        this.root = root.toAbsolutePath().normalize();
        this.resourceIndex = new ResourceIndex(this.root);
        this.source = source;
        this.bufferTextWrites = bufferTextWrites;
    }

    public Path path(String name) throws IOException {
        return path(name, true);
    }

    private Path path(String name, boolean flushPending) throws IOException {
        if (name.isEmpty() || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0) {
            throw new IOException("Invalid pack path: " + name);
        }
        Path result = root;
        for (String part : name.split("/", -1)) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IOException("Invalid pack path: " + name);
            }
            result = result.resolve(part);
            if (Files.isSymbolicLink(result)) {
                throw new IOException("Pack path is a symbolic link: " + name);
            }
        }
        if (flushPending) {
            flushPendingText(name, result);
            materializeSourcePath(name, result);
        }
        return result;
    }

    private void materializeSourcePath(String relative, Path destination) throws IOException {
        if (source == null || tombstones.contains(relative) || Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (source.hasFile(relative)) {
            Files.createDirectories(destination.getParent());
            try (InputStream input = source.openInputStream(relative)) {
                Files.copy(input, destination);
            }
        } else if (source.hasDirectory(relative)) {
            Files.createDirectories(destination);
        }
    }

    public boolean hasFile(String name) throws IOException {
        if (pendingText.containsKey(name)) {
            return true;
        }
        if (tombstones.contains(name)) {
            return false;
        }
        boolean inSource = source != null && source.hasFile(name);
        if (inSource && !resourceIndex.contains(name)) {
            return true;
        }
        Path file = path(name, false);
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || inSource;
    }

    public List<String> files() throws IOException {
        if (mergedFiles != null) {
            return mergedFiles;
        }
        Set<String> paths = new java.util.TreeSet<String>(resourceIndex.files());
        if (source != null) {
            paths.addAll(source.files());
        }
        paths.addAll(pendingText.keySet());
        paths.removeAll(tombstones);
        mergedFiles = Collections.unmodifiableList(new ArrayList<String>(paths));
        return mergedFiles;
    }

    /** 完整物化当前逻辑视图；仅用于要求目录产物的调用方。 */
    public void materializeAll() throws IOException {
        if (source != null) {
            for (String directory : source.directories()) {
                String relative = directory.substring(0, directory.length() - 1);
                if (!tombstones.contains(relative)) {
                    Path target = path(relative, false);
                    if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                        Files.createDirectories(target);
                    }
                }
            }
            for (String file : source.files()) {
                if (!tombstones.contains(file) && !pendingText.containsKey(file)) {
                    Path target = path(file, false);
                    if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                        materializeSourcePath(file, target);
                    }
                }
            }
        }
        flushPendingWrites();
    }

    void closeSource() throws IOException {
        if (source != null) {
            source.close();
        }
    }

    @Override
    public long size(String relative) throws IOException {
        PendingText pending = pendingText.get(relative);
        if (pending != null) {
            return pending.text.getBytes(StandardCharsets.UTF_8).length;
        }
        if (tombstones.contains(relative)) {
            throw new IOException("Resource was deleted: " + relative);
        }
        boolean overlayFile = resourceIndex.contains(relative) || resourceIndex.containsCaseInsensitive(relative);
        if (overlayFile) {
            Path file = path(relative, false);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Not a regular pack resource: " + relative);
            }
            return Files.size(file);
        }
        if (source != null && source.hasFile(relative)) {
            return source.size(relative);
        }
        throw new IOException("Not a regular pack resource: " + relative);
    }

    @Override
    public InputStream openInputStream(String relative) throws IOException {
        PendingText pending = pendingText.get(relative);
        if (pending != null) {
            return new ByteArrayInputStream(pending.text.getBytes(StandardCharsets.UTF_8));
        }
        if (tombstones.contains(relative)) {
            throw new IOException("Resource was deleted: " + relative);
        }
        if (resourceIndex.contains(relative) || resourceIndex.containsCaseInsensitive(relative)) {
            Path file = path(relative, false);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Not a regular pack resource: " + relative);
            }
            return Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
        }
        if (source != null && source.hasFile(relative)) {
            return source.openInputStream(relative);
        }
        throw new IOException("Not a regular pack resource: " + relative);
    }

    /** 先冲刷文本增量，再执行必须观察磁盘快照的子树查询。 */
    public List<String> selectFresh(ResourceIndex.Query query) throws IOException {
        flushPendingWrites();
        List<String> overlay = resourceIndex.selectFresh(query);
        Set<String> selected = new java.util.TreeSet<String>();
        if (source != null) {
            for (String file : source.files()) {
                if (query.matches(file) && !tombstones.contains(file)) {
                    selected.add(file);
                }
            }
        }
        for (String file : overlay) {
            if (!tombstones.contains(file)) {
                selected.add(file);
            }
        }
        return new ArrayList<String>(selected);
    }

    /** 返回只保存路径的候选索引；工作区写入方法会自动使其失效。 */
    public ResourceIndex resourceIndex() {
        return resourceIndex;
    }

    /** 返回相对路径；需要目录时用末尾的 '/' 区分目录与文件。 */
    public List<String> entries(final boolean includeDirectories) throws IOException {
        flushPendingWrites();
        final List<String> result = new ArrayList<String>();
        Set<String> all = new java.util.TreeSet<String>();
        if (source != null) {
            all.addAll(source.files());
            if (includeDirectories) {
                all.addAll(source.directories());
            }
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                if (includeDirectories && !root.equals(dir)) {
                    all.add(relative(dir) + '/');
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (!attributes.isRegularFile()) {
                    throw new IOException("Not a regular pack resource: " + root.relativize(file));
                }
                all.add(relative(file));
                return FileVisitResult.CONTINUE;
            }
        });
        all.removeAll(tombstones);
        result.addAll(all);
        Collections.sort(result);
        return result;
    }

    private String relative(Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    /** 批量移动：先检查全集；再暂存，支持只变大小写、以及名称相互占位。 */
    public void moveFiles(Map<String, String> changes) throws IOException {
        Map<String, Path> originals = new LinkedHashMap<String, Path>();
        for (Map.Entry<String, String> change : changes.entrySet()) {
            if (!change.getKey().equals(change.getValue()) && hasFile(change.getKey())) {
                originals.put(change.getKey(), path(change.getKey()));
            }
        }
        if (originals.isEmpty()) {
            return;
        }
        Set<String> destinations = new HashSet<String>();
        Set<String> unchanged = new HashSet<String>();
        for (String file : files()) {
            if (!originals.containsKey(file)) {
                unchanged.add(fold(file));
            }
        }
        for (String original : originals.keySet()) {
            String destination = changes.get(original);
            if (!destinations.add(fold(destination)) || unchanged.contains(fold(destination))
                    || Files.isDirectory(path(destination), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Pack migration path collision: " + original + " -> " + destination);
            }
        }
        beforeDirectWrite();
        Path staging = Files.createTempDirectory(root, ".viarp-move-");
        Map<Path, Path> staged = new LinkedHashMap<Path, Path>();
        for (Map.Entry<String, Path> source : originals.entrySet()) {
            Path file = staging.resolve(Integer.toString(staged.size()));
            Files.move(source.getValue(), file);
            String destination = changes.get(source.getKey());
            staged.put(file, path(destination));
            if (this.source != null && this.source.hasFile(source.getKey())) {
                tombstones.add(source.getKey());
            }
            tombstones.remove(destination);
        }
        for (Path source : originals.values()) {
            Path parent = source.getParent();
            while (!parent.equals(root)) {
                try {
                    Files.deleteIfExists(parent);
                } catch (DirectoryNotEmptyException e) {
                    break;
                }
                parent = parent.getParent();
            }
        }
        for (Map.Entry<Path, Path> file : staged.entrySet()) {
            Files.createDirectories(file.getValue().getParent());
            Files.move(file.getKey(), file.getValue());
        }
        Files.delete(staging);
    }

    public void writeText(String relative, String text) throws IOException {
        Path file = path(relative, false);
        if (!bufferTextWrites) {
            beforeDirectWrite();
            PathIo.writeString(file, text);
            tombstones.remove(relative);
            return;
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        int estimatedBytes = estimatePendingBytes(text, bytes.length);
        if (bytes.length > MAX_TEXT_BYTES || estimatedBytes > MAX_PENDING_TEXT_BYTES) {
            PendingText previous = pendingText.remove(relative);
            if (previous != null) {
                pendingTextBytes -= previous.estimatedBytes;
            }
            beforeDirectWrite();
            PathIo.writeString(file, text);
            tombstones.remove(relative);
            return;
        }
        cachedTextBytes -= removeCachedText(relative);
        tombstones.remove(relative);
        mergedFiles = null;
        PendingText previous = pendingText.put(relative, new PendingText(text, estimatedBytes));
        if (previous != null) {
            pendingTextBytes -= previous.estimatedBytes;
        }
        pendingTextBytes += estimatedBytes;
        while (pendingTextBytes > MAX_PENDING_TEXT_BYTES) {
            String oldest = pendingText.keySet().iterator().next();
            path(oldest);
        }
    }

    public String readText(String relative, String context) throws IOException {
        PendingText pending = pendingText.get(relative);
        if (pending != null) {
            return pending.text;
        }
        CachedText cached = cachedText.get(relative);
        if (cached != null) {
            return cached.text;
        }
        if (!hasFile(relative)) {
            return null;
        }
        long length = size(relative);
        if (length > MAX_TEXT_BYTES) {
            warn(context + " [" + relative + "] Text exceeds migration read limit; retaining original file");
            return null;
        }
        try {
            byte[] bytes;
            try (InputStream input = openInputStream(relative)) {
                java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream((int) length);
                byte[] chunk = new byte[8192];
                int total = 0;
                for (int count; (count = input.read(chunk)) != -1;) {
                    total += count;
                    if (total > MAX_TEXT_BYTES) {
                        warn(context + " [" + relative + "] Text exceeds migration read limit; retaining original file");
                        return null;
                    }
                    buffer.write(chunk, 0, count);
                }
                bytes = buffer.toByteArray();
            }
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            String normalized = text.startsWith("\uFEFF") ? text.substring(1) : text;
            cacheText(relative, new CachedText(normalized, Math.max(256, Math.max(bytes.length, normalized.length() * 2))));
            return normalized;
        } catch (CharacterCodingException ex) {
            warn(context + " [" + relative + "] Invalid UTF-8; retaining raw bytes without replacement");
            return null;
        }
    }

    /** 迁移规则通过已验证 Path 直接修改文件后，显式调用此方法使内容与路径快照一并失效。 */
    public void invalidateReadCache() {
        clearTextCache();
        resourceIndex.invalidate();
        mergedFiles = null;
        if (!tombstones.isEmpty()) {
            java.util.Iterator<String> iterator = tombstones.iterator();
            while (iterator.hasNext()) {
                if (Files.isRegularFile(root.resolve(iterator.next()), LinkOption.NOFOLLOW_LINKS)) {
                    iterator.remove();
                }
            }
        }
    }

    private void clearTextCache() {
        cachedText.clear();
        cachedTextBytes = 0;
    }

    private static int estimatePendingBytes(String text, int utf8Bytes) {
        return Math.max(256, Math.max(utf8Bytes, text.length() * 2));
    }

    private void flushPendingText(String relative, Path file) throws IOException {
        PendingText pending = pendingText.get(relative);
        if (pending == null) {
            return;
        }
        beforeDirectWrite();
        PathIo.writeString(file, pending.text);
        pendingText.remove(relative);
        pendingTextBytes -= pending.estimatedBytes;
    }

    /** 将有界文本增量写入工作树，供转换完成后的校验与 ZIP 发布读取。 */
    public void flushPendingWrites() throws IOException {
        for (String relative : new ArrayList<String>(pendingText.keySet())) {
            path(relative);
        }
    }

    int cachedTextEntries() {
        return cachedText.size();
    }

    int cachedTextBytes() {
        return cachedTextBytes;
    }

    int pendingTextEntries() {
        return pendingText.size();
    }

    int pendingTextBytes() {
        return pendingTextBytes;
    }

    private int removeCachedText(String relative) {
        CachedText removed = cachedText.remove(relative);
        return removed == null ? 0 : removed.estimatedBytes;
    }

    private void cacheText(String relative, CachedText entry) {
        cachedTextBytes -= removeCachedText(relative);
        if (entry.estimatedBytes > MAX_CACHED_TEXT_BYTES) {
            return;
        }
        cachedText.put(relative, entry);
        cachedTextBytes += entry.estimatedBytes;
        java.util.Iterator<Map.Entry<String, CachedText>> iterator = cachedText.entrySet().iterator();
        while (cachedTextBytes > MAX_CACHED_TEXT_BYTES && iterator.hasNext()) {
            CachedText removed = iterator.next().getValue();
            cachedTextBytes -= removed.estimatedBytes;
            iterator.remove();
        }
    }

    private static final class CachedText {
        private final String text;
        private final int estimatedBytes;

        private CachedText(String text, int estimatedBytes) {
            this.text = text;
            this.estimatedBytes = estimatedBytes;
        }
    }

    private static final class PendingText {
        private final String text;
        private final int estimatedBytes;

        private PendingText(String text, int estimatedBytes) {
            this.text = text;
            this.estimatedBytes = estimatedBytes;
        }
    }

    public Map<String, Object> readObject(String relative, String context) throws IOException {
        String text = readText(relative, context);
        if (text == null) {
            return null;
        }
        try {
            return Json.parseObjectRejectingDuplicateKeys(text);
        } catch (JsonException ex) {
            warn(context + " [" + relative + "] JSON could not be safely parsed; retaining raw text without rewriting");
            return null;
        }
    }

    public void warn(String diagnostic) {
        // 文件名可能来自任意输入；限制体积并保证一条诊断只占一行。
        int length = Math.min(MAX_WARNING_LENGTH, diagnostic.length());
        StringBuilder singleLine = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            char c = diagnostic.charAt(i);
            singleLine.append(Character.isISOControl(c) || c == '\u2028' || c == '\u2029' ? ' ' : c);
        }
        if (length < diagnostic.length()) {
            singleLine.append("…");
        }
        String message = singleLine.toString();
        if (warnings.size() < MAX_WARNINGS) {
            warnings.add(message);
        } else if (!warnings.contains(message)) {
            warningsTruncated = true;
        }
    }

    List<String> warnings() {
        List<String> result = new ArrayList<String>(warnings);
        if (warningsTruncated) {
            result.add("Additional migration diagnostics were omitted (limit: " + MAX_WARNINGS + ").");
        }
        return result;
    }

    public static String fold(String path) {
        return path.toLowerCase(Locale.ROOT);
    }

    public Set<String> foldedFiles() throws IOException {
        Set<String> folded = new HashSet<String>();
        for (String file : files()) {
            folded.add(fold(file));
        }
        return folded;
    }

    public boolean isPresent(Set<String> folded, String relative) throws IOException {
        return folded.contains(fold(relative)) || Files.exists(path(relative), LinkOption.NOFOLLOW_LINKS);
    }

    public boolean hasBlockedParent(Set<String> folded, String relative) {
        for (int slash = relative.lastIndexOf('/'); slash >= 0; slash = relative.lastIndexOf('/', slash - 1)) {
            if (folded.contains(fold(relative.substring(0, slash)))) {
                return true;
            }
        }
        return false;
    }

    public boolean isOccupied(Set<String> folded, String relative) throws IOException {
        return isPresent(folded, relative) || hasBlockedParent(folded, relative);
    }

    public void copyFile(String from, String to) throws IOException {
        Path destination = path(to);
        beforeDirectWrite();
        Files.createDirectories(destination.getParent());
        Files.copy(path(from), destination);
        tombstones.remove(to);
    }

    public void copyFileReplacing(String from, String to) throws IOException {
        Path source = path(from);
        Path destination = path(to);
        beforeDirectWrite();
        Files.createDirectories(destination.getParent());
        Files.copy(source, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        tombstones.remove(to);
    }

    public OutputStream newOutputStream(String relative, java.nio.file.OpenOption... options) throws IOException {
        Path file = path(relative);
        beforeDirectWrite();
        Files.createDirectories(file.getParent());
        tombstones.remove(relative);
        return Files.newOutputStream(file, options);
    }

    public void moveStagedFile(Path staged, String destination, CopyOption... options) throws IOException {
        Path target = path(destination);
        beforeDirectWrite();
        Files.createDirectories(target.getParent());
        Files.move(staged, target, options);
        tombstones.remove(destination);
    }

    void beforeDirectWrite() {
        invalidateReadCache();
    }

    public void deleteFile(String relative) throws IOException {
        Path file = path(relative, false);
        boolean inOverlay = Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
        boolean inSource = source != null && source.hasFile(relative) && !tombstones.contains(relative);
        if (!inOverlay && !pendingText.containsKey(relative) && !inSource) {
            return;
        }
        invalidateReadCache();
        resourceIndex.invalidate();
        PendingText removed = pendingText.remove(relative);
        if (removed != null) {
            pendingTextBytes -= removed.estimatedBytes;
        }
        Files.deleteIfExists(file);
        if (inSource) {
            tombstones.add(relative);
        }
        Path parent = file.getParent();
        while (parent != null && !parent.equals(root)) {
            try {
                Files.deleteIfExists(parent);
            } catch (DirectoryNotEmptyException e) {
                break;
            }
            parent = parent.getParent();
        }
    }

    public void writeNewText(String relative, String text) throws IOException {
        Path file = path(relative, false);
        if (pendingText.containsKey(relative) || Files.exists(file, LinkOption.NOFOLLOW_LINKS)
                || (source != null && source.hasFile(relative) && !tombstones.contains(relative))) {
            throw new java.nio.file.FileAlreadyExistsException(file.toString());
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (!bufferTextWrites) {
            beforeDirectWrite();
            Files.createDirectories(file.getParent());
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            tombstones.remove(relative);
            return;
        }
        int estimatedBytes = estimatePendingBytes(text, bytes.length);
        if (bytes.length > MAX_TEXT_BYTES || estimatedBytes > MAX_PENDING_TEXT_BYTES) {
            beforeDirectWrite();
            Files.createDirectories(file.getParent());
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            tombstones.remove(relative);
            return;
        }
        cachedTextBytes -= removeCachedText(relative);
        tombstones.remove(relative);
        mergedFiles = null;
        PendingText previous = pendingText.put(relative, new PendingText(text, estimatedBytes));
        if (previous != null) {
            pendingTextBytes -= previous.estimatedBytes;
        }
        pendingTextBytes += estimatedBytes;
        while (pendingTextBytes > MAX_PENDING_TEXT_BYTES) {
            String oldest = pendingText.keySet().iterator().next();
            path(oldest);
        }
    }

    public void warnFormat(int format, String file, String message) {
        warn("Format " + format + " [" + file + "] " + message);
    }

    public void warnFormatFile(int format, String file, String message) throws IOException {
        if (hasFile(file)) {
            warnFormat(format, file, message + "; retaining original file");
        }
    }
}
