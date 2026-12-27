package top.syshub.viarp.api;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import top.syshub.viarp.convert.PackFormatHistory;
import top.syshub.viarp.convert.PackInput;
import top.syshub.viarp.convert.ResourcePackUpgrader;
import top.syshub.viarp.io.PathIo;
import top.syshub.viarp.io.ResourceFileView;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackFormat;

/** {@link ViaResourcePack} 的实现：在临时工作树中复制、升级和发布，源包始终只读。 */
final class ApiConversion {

    private ApiConversion() {
        throw new UnsupportedOperationException();
    }

    static PackInspection inspect(Path source, PackFormat target) throws UpgradeException {
        Path normalized = normalizeSource(source);
        validateTarget(target);
        PackFileKind kind = kindOf(normalized);
        PackInput input = readInput(normalized, kind);
        PackFormat format = input.format();
        boolean recognized = format.isKnown();
        boolean legacy = input.isLegacyTexturePack();
        boolean upgradable = recognized && input.canUpgradeTo(target)
                && ResourcePackUpgrader.canUpgrade(format, target);
        return new PackInspection(normalized, kind, recognized, legacy, format, target, upgradable);
    }

    static UpgradeResult convert(UpgradeRequest request) throws UpgradeException {
        if (request == null) {
            throw new UpgradeException(ErrorCode.INVALID_ARGUMENT, "request must not be null");
        }
        if (!ZipTool.isValidCompressionLevel(request.compressionLevel())) {
            throw new UpgradeException(ErrorCode.INVALID_ARGUMENT,
                    "compressionLevel must be -1 (default), 0 (stored), or 1..9: "
                            + request.compressionLevel());
        }
        Path source = normalizeSource(request.source());
        Path output = normalizeOutput(request.output());
        PackFormat target = request.target();
        validateTarget(target);
        if (overlaps(source, output)) {
            throw new UpgradeException(ErrorCode.INVALID_ARGUMENT,
                    "Output path must not be the same as, inside, or contain the source path: "
                            + source + " -> " + output);
        }
        PackFileKind inputKind = kindOf(source);
        PackInput input = readInput(source, inputKind);
        PackFormat from = input.format();
        if (!from.isKnown()) {
            throw new UpgradeException(ErrorCode.UNRECOGNIZED_PACK,
                    "Cannot recognize the resource pack format of " + source
                            + " as a released format known to this build");
        }
        if (!input.canUpgradeTo(target) || !ResourcePackUpgrader.canUpgrade(from, target)) {
            throw new UpgradeException(ErrorCode.NO_UPGRADE_ROUTE,
                    "Cannot upgrade resource pack from format " + from + " to " + target
                            + "; target must be newer than the source format and no newer than "
                            + ViaResourcePack.latestTarget());
        }
        if (!request.overwrite() && Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
            throw new UpgradeException(ErrorCode.OUTPUT_EXISTS,
                    "Output already exists: " + output + " (enable overwrite to replace it)");
        }
        PackFileKind outputKind = request.outputKind() == null ? inputKind : request.outputKind();

        Path workDir = null;
        ResourcePackUpgrader.UpgradeSession session = null;
        try {
            workDir = Files.createTempDirectory("viarp-api-");
            Path packDir = workDir.resolve("pack");
            String sourceHash = PathIo.sha1(source);
            PackInput snapshot;
            Map<String, String> before;
            if (inputKind == PackFileKind.ZIP) {
                ZipTool.extract(source, packDir);
                if (!sourceHash.equals(PathIo.sha1(source))) {
                    throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                            "Resource pack changed while being read: " + source);
                }
                snapshot = readConversionSnapshot(packDir, source);
                before = fingerprint(packDir);
            } else {
                snapshot = readConversionSnapshot(source, source);
                before = fingerprint(source);
            }
            if (!from.equals(snapshot.format()) || !snapshot.canUpgradeTo(target)) {
                throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                        "Resource pack changed while being read: " + source);
            }

            try {
                session = inputKind == PackFileKind.ZIP
                        ? ResourcePackUpgrader.prepare(packDir, snapshot, target, false)
                        : ResourcePackUpgrader.prepareDirectory(source, packDir, snapshot, target, false);
            } catch (IOException | RuntimeException e) {
                throw new UpgradeException(ErrorCode.CONVERSION_FAILED,
                        "Resource pack conversion failed: " + messageOf(e), e);
            }
            Map<String, String> after = fingerprint(session.resources());
            List<String> changed = changedFiles(before, after);

            publish(workDir, packDir, session, source, sourceHash, output, outputKind, request.overwrite(),
                    request.compressionLevel());
            return new UpgradeResult(source, output, outputKind, from, target, changed, session.warnings());
        } catch (UpgradeException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new UpgradeException(ErrorCode.CONVERSION_FAILED,
                    "Cannot prepare resource pack conversion: " + messageOf(e), e);
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (IOException ignored) {
                    // Temporary work is removed below; do not mask the primary conversion outcome.
                }
            }
            if (workDir != null) {
                PathIo.deleteQuietly(workDir);
            }
        }
    }

    private static Path normalizeSource(Path source) throws UpgradeException {
        if (source == null) {
            throw new UpgradeException(ErrorCode.INVALID_ARGUMENT, "source must not be null");
        }
        Path normalized = source.toAbsolutePath().normalize();
        if (!Files.exists(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                    "Resource pack source does not exist: " + normalized);
        }
        if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)
                && !Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                    "Resource pack source is not a regular file or directory: " + normalized);
        }
        if (!Files.isReadable(normalized)) {
            throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                    "Resource pack source is not readable: " + normalized);
        }
        return normalized;
    }

    private static Path normalizeOutput(Path output) throws UpgradeException {
        if (output == null) {
            throw new UpgradeException(ErrorCode.INVALID_ARGUMENT, "output must not be null");
        }
        return output.toAbsolutePath().normalize();
    }

    private static void validateTarget(PackFormat target) throws UpgradeException {
        if (target == null || !target.isKnown()) {
            throw new UpgradeException(ErrorCode.INVALID_ARGUMENT,
                    "target must be a known resource pack format");
        }
        if (!PackFormatHistory.clientFormats().contains(target)) {
            throw new UpgradeException(ErrorCode.INVALID_ARGUMENT,
                    "Unsupported target format " + target + "; supported targets are the published client formats up to "
                            + ViaResourcePack.latestTarget());
        }
    }

    private static PackFileKind kindOf(Path source) throws UpgradeException {
        if (Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            return PackFileKind.ZIP;
        }
        if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            return PackFileKind.DIRECTORY;
        }
        throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                "Resource pack source is not a regular file or directory: " + source);
    }

    private static PackInput readInput(Path source, PackFileKind kind) throws UpgradeException {
        try {
            return PackInput.inspect(source, kind == PackFileKind.ZIP);
        } catch (IOException e) {
            throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                    "Cannot read resource pack source " + source + ": " + messageOf(e), e);
        }
    }

    private static PackInput readConversionSnapshot(Path snapshotPath, Path source) throws UpgradeException {
        try {
            return PackInput.inspect(snapshotPath, false);
        } catch (IOException e) {
            throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                    "Cannot read the prepared resource pack snapshot from " + source + ": " + messageOf(e), e);
        }
    }

    private static boolean overlaps(Path source, Path output) {
        return source.equals(output) || output.startsWith(source) || source.startsWith(output);
    }

    private static Map<String, String> fingerprint(final Path root) throws UpgradeException {
        final Map<String, String> result = new TreeMap<String, String>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (attrs.isRegularFile()) {
                        String relative = root.relativize(file).toString().replace('\\', '/');
                        result.put(relative, PathIo.sha1(file));
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UpgradeException(ErrorCode.CONVERSION_FAILED,
                    "Cannot read resource pack files in " + root + ": " + messageOf(e), e);
        }
        return result;
    }

    private static Map<String, String> fingerprint(ResourceFileView resources) throws UpgradeException {
        Map<String, String> result = new TreeMap<String, String>();
        try {
            for (String path : resources.files()) {
                try (InputStream input = resources.openInputStream(path)) {
                    result.put(path, PathIo.sha1(input));
                }
            }
        } catch (IOException e) {
            throw new UpgradeException(ErrorCode.CONVERSION_FAILED,
                    "Cannot read resource pack files from the migrated view: " + messageOf(e), e);
        }
        return result;
    }

    private static List<String> changedFiles(Map<String, String> before, Map<String, String> after) {
        TreeSet<String> paths = new TreeSet<String>();
        paths.addAll(before.keySet());
        paths.addAll(after.keySet());
        List<String> changed = new ArrayList<String>();
        for (String path : paths) {
            String oldHash = before.get(path);
            String newHash = after.get(path);
            if (oldHash == null ? newHash != null : !oldHash.equals(newHash)) {
                changed.add(path);
            }
        }
        return changed;
    }

    private static void publish(Path workDir, Path packDir, ResourcePackUpgrader.UpgradeSession session,
                                 Path source, String sourceHash, Path output, PackFileKind outputKind,
                                 boolean overwrite, int compressionLevel) throws UpgradeException {
        try {
            Path parent = output.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (outputKind == PackFileKind.ZIP) {
                Path packed = workDir.resolve("packed.zip");
                ZipTool.pack(session.resources(), packed, compressionLevel);
                ensureSourceUnchanged(source, sourceHash);
                ensureOutputAvailable(output, overwrite);
                PathIo.move(packed, output);
            } else {
                session.materializeAll();
                ensureSourceUnchanged(source, sourceHash);
                ensureOutputAvailable(output, overwrite);
                PathIo.move(packDir, output);
            }
        } catch (UpgradeException e) {
            throw e;
        } catch (IOException e) {
            throw new UpgradeException(ErrorCode.CONVERSION_FAILED,
                    "Failed to write resource pack output " + output + ": " + messageOf(e), e);
        }
    }

    private static void ensureOutputAvailable(Path output, boolean overwrite) throws UpgradeException {
        if (!overwrite && Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
            throw new UpgradeException(ErrorCode.OUTPUT_EXISTS,
                    "Output already exists: " + output + " (enable overwrite to replace it)");
        }
    }

    private static void ensureSourceUnchanged(Path source, String expectedHash) throws UpgradeException {
        try {
            if (!expectedHash.equals(PathIo.sha1(source))) {
                throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                        "Resource pack changed during conversion: " + source);
            }
        } catch (IOException e) {
            throw new UpgradeException(ErrorCode.INVALID_SOURCE,
                    "Cannot verify resource pack after conversion: " + source + ": " + messageOf(e), e);
        }
    }

    private static String messageOf(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isEmpty() ? failure.getClass().getSimpleName() : message;
    }
}
