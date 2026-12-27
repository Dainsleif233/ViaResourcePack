package top.syshub.viarp.convert;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import top.syshub.viarp.io.ResourceFileView;
import top.syshub.viarp.io.ZipTool;

/** 不可变的只读源快照；工作区只在 Path 访问或写入时物化源文件。 */
interface WorkspaceSource extends ResourceFileView, Closeable {
    List<String> directories() throws IOException;

    boolean hasFile(String relative);

    boolean hasDirectory(String relative);
}

final class DirectoryWorkspaceSource implements WorkspaceSource {
    private final Path root;
    private final List<String> files;
    private final List<String> directories;
    private final Set<String> fileSet;
    private final Set<String> directorySet;

    DirectoryWorkspaceSource(Path root) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        final List<String> foundFiles = new ArrayList<String>();
        final List<String> foundDirectories = new ArrayList<String>();
        if (!Files.isDirectory(this.root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Resource source is not a directory: " + this.root);
        }
        Files.walkFileTree(this.root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
                if (attributes.isSymbolicLink()) {
                    throw new IOException("Symbolic-link directory in resource source: " + directory);
                }
                if (!root.equals(directory)) {
                    foundDirectories.add(relative(directory) + '/');
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
                    throw new IOException("Not a regular resource source file: " + file);
                }
                foundFiles.add(relative(file));
                return FileVisitResult.CONTINUE;
            }
        });
        Collections.sort(foundFiles);
        Collections.sort(foundDirectories);
        this.files = Collections.unmodifiableList(foundFiles);
        this.directories = Collections.unmodifiableList(foundDirectories);
        this.fileSet = Collections.unmodifiableSet(new HashSet<String>(foundFiles));
        Set<String> dirs = new HashSet<String>();
        for (String directory : foundDirectories) {
            dirs.add(directory.substring(0, directory.length() - 1));
        }
        this.directorySet = Collections.unmodifiableSet(dirs);
    }

    @Override
    public List<String> files() {
        return files;
    }

    @Override
    public List<String> directories() {
        return directories;
    }

    @Override
    public boolean hasFile(String relative) {
        return fileSet.contains(relative);
    }

    @Override
    public boolean hasDirectory(String relative) {
        return directorySet.contains(relative);
    }

    @Override
    public long size(String relative) throws IOException {
        if (!hasFile(relative)) {
            throw new IOException("Resource source file does not exist: " + relative);
        }
        Path file = root.resolve(relative);
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new IOException("Resource source file changed type: " + relative);
        }
        return attributes.size();
    }

    @Override
    public java.io.InputStream openInputStream(String relative) throws IOException {
        if (!hasFile(relative)) {
            throw new IOException("Resource source file does not exist: " + relative);
        }
        return Files.newInputStream(root.resolve(relative), LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public void close() {
        // Directory source owns no persistent handles.
    }

    private String relative(Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }
}

final class ZipWorkspaceSource implements WorkspaceSource {
    private final ZipTool.ZipResourceView view;

    ZipWorkspaceSource(Path archive) throws IOException {
        this.view = ZipTool.openResourceView(archive);
    }

    @Override
    public List<String> files() {
        return view.files();
    }

    @Override
    public List<String> directories() {
        return view.directories();
    }

    @Override
    public boolean hasFile(String relative) {
        return view.hasFile(relative);
    }

    @Override
    public boolean hasDirectory(String relative) {
        return view.hasDirectory(relative);
    }

    @Override
    public long size(String relative) throws IOException {
        return view.size(relative);
    }

    @Override
    public java.io.InputStream openInputStream(String relative) throws IOException {
        return view.openInputStream(relative);
    }

    @Override
    public void close() throws IOException {
        view.close();
    }
}
