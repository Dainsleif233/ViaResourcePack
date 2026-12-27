package top.syshub.viarp.convert;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 一次建立的资源路径索引；只保存路径，不把资源内容载入内存。
 *
 * <p>索引是迁移工作区的候选筛选层。读取文件内容仍由工作区负责，
 * 这样路径匹配可以复用而不会改变资源读取的惰性语义。</p>
 */
public final class ResourceIndex {

    private final Path root;
    private List<String> files;
    private Set<String> foldedFiles;

    public ResourceIndex(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    /** 返回排序后的逻辑路径快照；快照失效后在本次调用中重新建立。 */
    public List<String> files() throws IOException {
        return new ArrayList<String>(snapshot());
    }

    /** O(log n) exact membership test without copying the indexed list. */
    public boolean contains(String relative) throws IOException {
        return Collections.binarySearch(snapshot(), relative) >= 0;
    }

    /** Filesystem-aware case-folded membership used to preserve Windows lookup behavior. */
    public boolean containsCaseInsensitive(String relative) throws IOException {
        snapshot();
        return foldedFiles.contains(relative.toLowerCase(Locale.ROOT));
    }

    /** 丢弃路径快照；下一次查询时重新扫描。 */
    public void invalidate() {
        files = null;
        foldedFiles = null;
    }

    public void refresh() throws IOException {
        final List<String> result = new ArrayList<String>();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            files = result;
            foldedFiles = Collections.emptySet();
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (!attributes.isRegularFile()) {
                    throw new IOException("Not a regular pack resource: " + root.relativize(file));
                }
                result.add(relative(file));
                return FileVisitResult.CONTINUE;
            }
        });
        Collections.sort(result);
        files = result;
        Set<String> folded = new HashSet<String>();
        for (String file : result) {
            folded.add(file.toLowerCase(Locale.ROOT));
        }
        foldedFiles = folded;
    }

    /** 返回同时满足所有非空条件的候选路径。 */
    public List<String> select(Query query) throws IOException {
        if (query == null) {
            throw new IllegalArgumentException("query");
        }
        List<String> indexed = snapshot();
        int start = 0;
        int end = indexed.size();
        String prefix = query.indexPrefix();
        if (prefix != null) {
            start = lowerBound(indexed, prefix);
            end = start;
            while (end < indexed.size() && indexed.get(end).startsWith(prefix)) {
                end++;
            }
        }
        List<String> result = new ArrayList<String>();
        for (int i = start; i < end; i++) {
            String file = indexed.get(i);
            if (query.matches(file)) {
                result.add(file);
            }
        }
        return result;
    }

    private List<String> snapshot() throws IOException {
        if (files == null) {
            refresh();
        }
        return files;
    }

    /** Refreshes the on-disk snapshot before selecting; use at migration rule boundaries. */
    public List<String> selectFresh(final Query query) throws IOException {
        if (query == null) {
            throw new IllegalArgumentException("query");
        }
        // 外部 Files/UpgradePng 写入可能绕过工作区失效钩子；无论查询成功与否都丢弃旧快照。
        files = null;
        foldedFiles = null;
        final String prefix = query.indexPrefix();
        if (prefix == null) {
            refresh();
            return select(query);
        }
        final List<String> result = new ArrayList<String>();
        Path scope = root.resolve(prefix.replace('/', java.io.File.separatorChar));
        if (!Files.exists(scope, LinkOption.NOFOLLOW_LINKS)) {
            files = null;
            return result;
        }
        Files.walkFileTree(scope, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (!attributes.isRegularFile()) {
                    throw new IOException("Not a regular pack resource: " + root.relativize(file));
                }
                String relative = relative(file);
                if (relative.startsWith(prefix) && query.matches(relative)) {
                    result.add(relative);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        Collections.sort(result);
        files = null;
        foldedFiles = null;
        return result;
    }

    private static int lowerBound(List<String> values, String key) {
        int low = 0;
        int high = values.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (values.get(middle).compareTo(key) < 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    private String relative(Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    /** 资源路径查询条件；未设置的条件不参与筛选。 */
    public static final class Query {
        private final Set<String> exact = new LinkedHashSet<String>();
        private final List<String> prefixes = new ArrayList<String>();
        private final List<String> suffixes = new ArrayList<String>();
        private String namespace;

        public Query exact(String path) {
            exact.add(normalize(path));
            return this;
        }

        public Query prefix(String path) {
            prefixes.add(normalize(path));
            return this;
        }

        public Query suffix(String value) {
            suffixes.add(value);
            return this;
        }

        /** 按 assets/<namespace>/ 前缀限定命名空间。 */
        public Query namespace(String value) {
            if (value == null || value.isEmpty() || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
                throw new IllegalArgumentException("Invalid namespace: " + value);
            }
            namespace = "assets/" + value + "/";
            return this;
        }

        boolean matches(String path) {
            if (!exact.isEmpty() && !exact.contains(path)) {
                return false;
            }
            for (String prefix : prefixes) {
                if (!path.startsWith(prefix)) {
                    return false;
                }
            }
            for (String suffix : suffixes) {
                if (!path.endsWith(suffix)) {
                    return false;
                }
            }
            return namespace == null || path.startsWith(namespace);
        }

        private String indexPrefix() {
            String result = namespace;
            for (String prefix : prefixes) {
                if (result == null || prefix.length() > result.length()) {
                    result = prefix;
                }
            }
            return result;
        }

        private static String normalize(String path) {
            if (path == null || path.isEmpty() || path.indexOf('\\') >= 0 || path.startsWith("/") || path.contains("//")) {
                throw new IllegalArgumentException("Invalid resource path: " + path);
            }
            String normalized = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
            if (normalized.contains("/../") || normalized.startsWith("../") || normalized.endsWith("/..")
                    || normalized.contains("/./") || normalized.startsWith("./") || normalized.endsWith("/.")) {
                throw new IllegalArgumentException("Invalid resource path: " + path);
            }
            return normalized;
        }
    }
}
