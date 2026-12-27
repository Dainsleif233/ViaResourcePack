package top.syshub.viarp.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.api.ErrorCode;
import top.syshub.viarp.api.UpgradeRequest;
import top.syshub.viarp.api.ViaResourcePack;
import top.syshub.viarp.io.PathIo;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

/** CLI 对外契约：命令、文本/JSON 输出、默认值、错误分类与退出码。 */
@SuppressWarnings("unchecked")
class MainTest {

    private static final String BLIT = "assets/minecraft/shaders/core/blit_screen";
    private static final String NL = System.lineSeparator();

    @TempDir
    Path temp;

    @Test
    void printsGeneralHelpWithoutArguments() throws IOException {
        Result result = run();
        assertThat(result.code).isEqualTo(Main.EXIT_OK);
        assertThat(result.out).contains("Usage:", "viarp <command> [options]", "inspect <source>",
                "convert <source> <output>", "targets [--json]", "version [--json]", "Exit codes:");
        assertThat(result.err).isEmpty();
    }

    @Test
    void printsHelpForTopLevelAndEachCommand() throws IOException {
        for (String option : new String[]{"--help", "-h"}) {
            Result result = run(option);
            assertThat(result.code).isEqualTo(Main.EXIT_OK);
            assertThat(result.out).contains("Usage:" + NL + "  viarp <command> [options]");
            assertThat(result.err).isEmpty();
        }
        Result help = run("help");
        assertThat(help.code).isEqualTo(Main.EXIT_OK);
        assertThat(help.out).isEqualTo(run("--help").out);

        Result inspect = run("help", "inspect");
        assertThat(inspect.code).isEqualTo(Main.EXIT_OK);
        assertThat(inspect.out).startsWith("Usage: viarp inspect <source>");
        assertThat(inspect.out).contains("--target <format>", "--json");

        Result convert = run("convert", "--help");
        assertThat(convert.code).isEqualTo(Main.EXIT_OK);
        assertThat(convert.out).startsWith("Usage: viarp convert <source> <output>");
        assertThat(convert.out).contains("--output-kind <zip|directory>", "--compression-level <level>",
                "--overwrite", "must not overlap <source>");

        Result targets = run("targets", "-h");
        assertThat(targets.code).isEqualTo(Main.EXIT_OK);
        assertThat(targets.out).startsWith("Usage: viarp targets [--json]");

        Result version = run("version", "--help");
        assertThat(version.code).isEqualTo(Main.EXIT_OK);
        assertThat(version.out).startsWith("Usage: viarp version [--json]");
    }

    @Test
    void printsVersionFromBundledApi() throws IOException {
        String expected = "ViaResourcePack " + ViaResourcePack.version() + NL;
        for (String[] args : new String[][]{{"version"}, {"--version"}, {"-V"}}) {
            Result result = run(args);
            assertThat(result.code).isEqualTo(Main.EXIT_OK);
            assertThat(result.out).isEqualTo(expected);
            assertThat(result.err).isEmpty();
        }
        Map<String, Object> json = object(run("version", "--json").out);
        assertThat(json.get("version")).isEqualTo(ViaResourcePack.version());
    }

    @Test
    void listsSupportedTargets() throws IOException {
        List<PackFormat> supported = ViaResourcePack.supportedTargets();
        Result text = run("targets");
        assertThat(text.code).isEqualTo(Main.EXIT_OK);
        assertThat(text.out).startsWith("latest: " + ViaResourcePack.latestTarget() + NL);
        assertThat(text.out).contains("targets: " + supported.size() + NL);
        assertThat(text.out).contains("  - 1" + NL, "  - 65.1" + NL, "  - 104" + NL);
        assertThat(text.err).isEmpty();

        Map<String, Object> json = object(run("targets", "--json").out);
        assertThat(json.get("latest")).isEqualTo(ViaResourcePack.latestTarget().toString());
        List<Object> targets = (List<Object>) json.get("targets");
        assertThat(targets).hasSize(supported.size());
        assertThat(targets.get(0)).isEqualTo("1");
        assertThat(targets).contains("34", "65.1", "104");
        assertThat(targets.get(targets.size() - 1)).isEqualTo(ViaResourcePack.latestTarget().toString());
    }

    @Test
    void inspectsDirectoryWithExplicitTargetAndReportsText() throws IOException {
        Path source = temp.resolve("dir-pack");
        createPlainPack(source, 33);
        String before = PathIo.sha1(source);

        Result result = run("inspect", source.toString(), "--target", "34");
        assertThat(result.code).isEqualTo(Main.EXIT_OK);
        assertThat(result.out).isEqualTo(String.join(NL,
                "source: " + source.toAbsolutePath().normalize(),
                "input_kind: DIRECTORY",
                "recognized: true",
                "legacy_texture_pack: false",
                "format: 33",
                "target: 34",
                "upgradable: true") + NL);
        assertThat(result.err).isEmpty();
        assertThat(PathIo.sha1(source)).isEqualTo(before);

        Result equalTarget = run("inspect", source.toString(), "--target=33");
        assertThat(equalTarget.code).isEqualTo(Main.EXIT_OK);
        assertThat(equalTarget.out).contains("format: 33" + NL, "target: 33" + NL, "upgradable: false" + NL);

        Result minorSyntax = run("inspect", source.toString(), "--target=104.0");
        assertThat(minorSyntax.code).isEqualTo(Main.EXIT_OK);
        assertThat(minorSyntax.out).contains("target: 104" + NL, "upgradable: true" + NL);
    }

    @Test
    void inspectsZipAndLegacyTexturePack() throws IOException {
        Path dir = temp.resolve("pack-dir");
        createPlainPack(dir, 33);
        Path zip = temp.resolve("pack.zip");
        ZipTool.pack(dir, zip);

        Map<String, Object> zipped = object(run("inspect", zip.toString(), "--json").out);
        assertThat(zipped.get("source")).isEqualTo(zip.toAbsolutePath().normalize().toString());
        assertThat(zipped.get("inputKind")).isEqualTo("ZIP");
        assertThat(zipped.get("recognized")).isEqualTo(true);
        assertThat(zipped.get("legacyTexturePack")).isEqualTo(false);
        assertThat(zipped.get("format")).isEqualTo("33");
        assertThat(zipped.get("target")).isEqualTo(ViaResourcePack.latestTarget().toString());
        assertThat(zipped.get("upgradable")).isEqualTo(true);

        Path legacy = temp.resolve("legacy");
        write(legacy.resolve("terrain.png"), "legacy atlas bytes");
        Result legacyText = run("inspect", legacy.toString());
        assertThat(legacyText.code).isEqualTo(Main.EXIT_OK);
        assertThat(legacyText.out).contains("input_kind: DIRECTORY", "recognized: true",
                "legacy_texture_pack: true", "format: 0", "upgradable: true");

        Map<String, Object> legacyJson = object(run("inspect", legacy.toString(), "--json").out);
        assertThat(legacyJson.get("legacyTexturePack")).isEqualTo(true);
        assertThat(legacyJson.get("format")).isEqualTo("0");
        assertThat(legacyJson.get("upgradable")).isEqualTo(true);
    }

    @Test
    void reportsUnrecognizedPackWithoutFailing() throws IOException {
        Path empty = temp.resolve("empty");
        Files.createDirectories(empty);
        Result text = run("inspect", empty.toString());
        assertThat(text.code).isEqualTo(Main.EXIT_OK);
        assertThat(text.out).contains("recognized: false", "legacy_texture_pack: false",
                "format: unknown", "upgradable: false");
        assertThat(text.err).isEmpty();

        Map<String, Object> json = object(run("inspect", empty.toString(), "--json").out);
        assertThat(json.get("recognized")).isEqualTo(false);
        assertThat(json.get("format")).isEqualTo("unknown");
        assertThat(json.get("upgradable")).isEqualTo(false);

        Path future = temp.resolve("future");
        write(future.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":999}}");
        Result futureText = run("inspect", future.toString());
        assertThat(futureText.code).isEqualTo(Main.EXIT_OK);
        assertThat(futureText.out).contains("recognized: false", "format: unknown", "upgradable: false");
    }

    @Test
    void convertsWithDefaultsAndReportsText() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        Path output = temp.resolve("output");

        Result result = run("convert", source.toString(), output.toString());
        assertThat(result.code).isEqualTo(Main.EXIT_OK);
        assertThat(result.err).isEmpty();
        assertThat(result.out).isEqualTo(String.join(NL,
                "source: " + source.toAbsolutePath().normalize(),
                "output: " + output.toAbsolutePath().normalize(),
                "output_kind: DIRECTORY",
                "source_format: 33",
                "target_format: " + ViaResourcePack.latestTarget(),
                "files_changed: 1",
                "changed_files:",
                "  - pack.mcmeta",
                "warnings: 0") + NL);
        assertThat(output).isDirectory();
        assertThat(output.resolve("assets/demo/textures/item/x.png")).exists();

        Result after = run("inspect", output.toString());
        assertThat(after.code).isEqualTo(Main.EXIT_OK);
        assertThat(after.out).contains("format: " + ViaResourcePack.latestTarget() + NL, "upgradable: false" + NL);
        Result original = run("inspect", source.toString());
        assertThat(original.out).contains("format: 33" + NL);
    }

    @Test
    void convertsToZipWithExplicitTargetAndJsonReport() throws IOException {
        Path source = temp.resolve("shady");
        createShadyPack(source, 33);
        Path output = temp.resolve("out.zip");

        Result result = run("convert", source.toString(), output.toString(),
                "--target", "34", "--output-kind", "zip", "--json");
        assertThat(result.code).isEqualTo(Main.EXIT_OK);
        assertThat(result.err).isEmpty();
        Map<String, Object> json = object(result.out);
        assertThat(json.get("source")).isEqualTo(source.toAbsolutePath().normalize().toString());
        assertThat(json.get("output")).isEqualTo(output.toAbsolutePath().normalize().toString());
        assertThat(json.get("outputKind")).isEqualTo("ZIP");
        assertThat(json.get("sourceFormat")).isEqualTo("33");
        assertThat(json.get("targetFormat")).isEqualTo("34");
        assertThat(((Number) json.get("filesChanged")).intValue()).isEqualTo(4);
        assertThat((List<Object>) json.get("changedFiles")).containsExactly(
                BLIT + ".fsh", BLIT + ".json", BLIT + ".vsh", "pack.mcmeta");
        List<Object> warnings = (List<Object>) json.get("warnings");
        assertThat(warnings).isNotEmpty();
        assertThat(warnings.stream().map(String::valueOf)).anyMatch(w -> w.contains("blit_screen"));

        assertThat(output).isRegularFile();
        try (ZipFile zip = new ZipFile(output.toFile())) {
            assertThat(zip.getEntry("pack.mcmeta")).isNotNull();
            assertThat(zip.getEntry(BLIT + ".vsh")).isNull();
            assertThat(zip.getEntry(BLIT + ".fsh")).isNull();
            assertThat(zip.getEntry(BLIT + ".json")).isNull();
        }
        assertThat(source.resolve(BLIT + ".vsh")).exists();
        assertThat(run("inspect", output.toString(), "--target", "34").out)
                .contains("input_kind: ZIP" + NL, "format: 34" + NL, "upgradable: false" + NL);
    }

    @Test
    void convertsZipToDirectoryWithEqualsSyntax() throws IOException {
        Path dir = temp.resolve("source-dir");
        createPlainPack(dir, 33);
        Path inputZip = temp.resolve("source.zip");
        ZipTool.pack(dir, inputZip);
        Path output = temp.resolve("output-dir");

        Result result = run("convert", inputZip.toString(), output.toString(),
                "--target=34", "--output-kind=directory");
        assertThat(result.code).isEqualTo(Main.EXIT_OK);
        assertThat(result.out).contains("output_kind: DIRECTORY" + NL, "source_format: 33" + NL,
                "target_format: 34" + NL, "files_changed: 1" + NL);
        assertThat(output).isDirectory();
        assertThat(output.resolve("pack.mcmeta")).exists();
    }

    @Test
    void appliesCompressionLevelToZipOutput() throws IOException {
        Path source = temp.resolve("compressible");
        createPlainPack(source, 33);
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 10000; i++) {
            content.append("abcdefghij");
        }
        write(source.resolve("assets/demo/data.txt"), content.toString());
        Path inputZip = temp.resolve("stored-input.zip");
        ZipTool.pack(source, inputZip, UpgradeRequest.NO_COMPRESSION);
        Path stored = temp.resolve("stored.zip");
        Path best = temp.resolve("best.zip");

        Result storedResult = run("convert", inputZip.toString(), stored.toString(),
                "--target", "34", "--output-kind", "zip", "--compression-level", "0");
        assertThat(storedResult.code).isEqualTo(Main.EXIT_OK);
        assertThat(storedResult.err).isEmpty();
        try (ZipFile archive = new ZipFile(stored.toFile())) {
            assertThat(archive.size()).isGreaterThan(0);
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
                assertThat(entry.getCompressedSize()).isEqualTo(entry.getSize());
            }
        }

        Result bestResult = run("convert", inputZip.toString(), best.toString(),
                "--target", "34", "--output-kind", "zip", "--compression-level=9");
        assertThat(bestResult.code).isEqualTo(Main.EXIT_OK);
        assertThat(bestResult.err).isEmpty();
        try (ZipFile archive = new ZipFile(best.toFile())) {
            assertThat(archive.size()).isGreaterThan(0);
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                assertThat(entries.nextElement().getMethod()).isEqualTo(ZipEntry.DEFLATED);
            }
        }
        assertThat(Files.size(best)).isLessThan(Files.size(stored));
    }

    @Test
    void refusesExistingOutputUnlessOverwriteIsGiven() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        Path output = temp.resolve("existing-dir");
        write(output.resolve("sentinel.txt"), "keep me");

        Result refused = run("convert", source.toString(), output.toString(), "--target", "34");
        assertThat(refused.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(refused.out).isEmpty();
        assertThat(refused.err).contains("error: OUTPUT_EXISTS:", "enable overwrite");
        assertThat(output.resolve("sentinel.txt")).exists();
        assertThat(output.resolve("pack.mcmeta")).doesNotExist();

        Result refusedJson = run("convert", source.toString(), output.toString(), "--target", "34", "--json");
        assertThat(refusedJson.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(refusedJson.out).isEmpty();
        Map<String, Object> error = errorObject(refusedJson.err);
        assertThat(error.get("code")).isEqualTo(ErrorCode.OUTPUT_EXISTS.name());
        assertThat(String.valueOf(error.get("message"))).contains("Output already exists");

        Result overwritten = run("convert", source.toString(), output.toString(),
                "--target", "34", "--overwrite");
        assertThat(overwritten.code).isEqualTo(Main.EXIT_OK);
        assertThat(overwritten.err).isEmpty();
        assertThat(output.resolve("sentinel.txt")).doesNotExist();
        assertThat(output.resolve("pack.mcmeta")).exists();
    }

    @Test
    void reportsApiErrorsWithExitCodeOne() throws IOException {
        Path missing = temp.resolve("missing-pack");
        Result missingText = run("inspect", missing.toString());
        assertThat(missingText.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(missingText.out).isEmpty();
        assertThat(missingText.err).startsWith("error: INVALID_SOURCE: ");
        assertThat(missingText.err).contains("does not exist");

        Result missingJson = run("inspect", missing.toString(), "--json");
        assertThat(missingJson.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(missingJson.out).isEmpty();
        Map<String, Object> missingError = errorObject(missingJson.err);
        assertThat(missingError.get("code")).isEqualTo(ErrorCode.INVALID_SOURCE.name());
        assertThat(String.valueOf(missingError.get("message"))).contains("does not exist");

        Path source = temp.resolve("source");
        createPlainPack(source, 34);
        Path output = temp.resolve("out");

        Result noRoute = run("convert", source.toString(), output.toString(), "--target", "34");
        assertThat(noRoute.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(noRoute.err).startsWith("error: NO_UPGRADE_ROUTE: ");
        assertThat(output).doesNotExist();

        Result unsupported = run("inspect", source.toString(), "--target", "999");
        assertThat(unsupported.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(unsupported.err).startsWith("error: INVALID_ARGUMENT: ");
        assertThat(unsupported.err).contains("Unsupported target format 999");

        Files.createDirectories(temp.resolve("empty"));
        Result unknown = run("convert", temp.resolve("empty").toString(), output.toString());
        assertThat(unknown.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(unknown.err).startsWith("error: UNRECOGNIZED_PACK: ");

        Result overlap = run("convert", source.toString(), source.toString(), "--target", "104");
        assertThat(overlap.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(overlap.err).startsWith("error: INVALID_ARGUMENT: ");
    }

    @Test
    void reportsUsageErrorsWithExitCodeTwo() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        Path output = temp.resolve("out");

        assertUsage(run("bogus"), "Unknown command: bogus");
        assertUsage(run("inspect"), "Missing <source>");
        assertUsage(run("inspect", source.toString(), "extra"), "Unexpected argument: extra");
        assertUsage(run("convert", source.toString()), "Missing <output>");
        assertUsage(run("inspect", source.toString(), "--bogus"), "Unknown option: --bogus");
        assertUsage(run("inspect", source.toString(), "-x"), "Unknown option: -x");
        assertUsage(run("inspect", source.toString(), "--target"), "Option --target requires a value");
        assertUsage(run("inspect", source.toString(), "--target", "abc"), "Invalid target format: 'abc'");
        assertUsage(run("inspect", source.toString(), "--target", "104.0.1"), "Invalid target format: '104.0.1'");
        assertUsage(run("inspect", source.toString(), "--target", "-1"), "Invalid target format: '-1'");
        assertUsage(run("convert", source.toString(), output.toString(), "--output-kind", "tar"),
                "Invalid output kind: 'tar'");
        assertUsage(run("convert", source.toString(), output.toString(), "--compression-level", "abc"),
                "Invalid compression level: 'abc'");
        assertUsage(run("convert", source.toString(), output.toString(), "--compression-level", "10"),
                "Invalid compression level: '10'");
        assertUsage(run("convert", source.toString(), output.toString(), "--compression-level", "-2"),
                "Invalid compression level: '-2'");
        assertUsage(run("convert", source.toString(), output.toString(), "--compression-level"),
                "Option --compression-level requires a value");
        assertUsage(run("convert", source.toString(), output.toString(), "--overwrite=yes"),
                "Option --overwrite does not take a value");
        assertUsage(run("inspect", source.toString(), "--target", "34", "--target", "35"),
                "Option --target specified more than once");
        assertUsage(run("targets", "extra"), "Unexpected argument: extra");

        Result duplicateJson = run("inspect", source.toString(), "--json", "--json");
        assertThat(duplicateJson.code).isEqualTo(Main.EXIT_USAGE);
        assertThat(duplicateJson.out).isEmpty();
        Map<String, Object> duplicateError = errorObject(duplicateJson.err);
        assertThat(duplicateError.get("code")).isEqualTo("USAGE");
        assertThat(duplicateError.get("message")).isEqualTo("Option --json specified more than once");
        assertUsage(run("help", "bogus"), "Unknown command: bogus");
        assertUsage(run("help", "convert", "extra"), "Too many arguments for help");

        Result json = run("inspect", "--json");
        assertThat(json.code).isEqualTo(Main.EXIT_USAGE);
        assertThat(json.out).isEmpty();
        Map<String, Object> error = errorObject(json.err);
        assertThat(error.get("code")).isEqualTo("USAGE");
        assertThat(error.get("message")).isEqualTo("Missing <source>");
        assertThat(output).doesNotExist();
    }

    @Test
    void supportsTheOptionTerminatorForPaths() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);

        Result afterTerminator = run("inspect", "--", source.toString());
        assertThat(afterTerminator.code).isEqualTo(Main.EXIT_OK);
        assertThat(afterTerminator.out).contains("input_kind: DIRECTORY", "format: 33");

        // 没有 -- 时以 - 开头的参数是未知选项；加上 -- 后作为路径交给 API（不存在的相对路径报 INVALID_SOURCE）。
        assertUsage(run("inspect", "-dash-pack"), "Unknown option: -dash-pack");
        Result treatedAsPath = run("inspect", "--", "-dash-pack");
        assertThat(treatedAsPath.code).isEqualTo(Main.EXIT_FAILURE);
        assertThat(treatedAsPath.err).startsWith("error: INVALID_SOURCE: ");
    }

    @Test
    void preservesNonAsciiAndSpecialCharactersInJson() throws IOException {
        Path source = temp.resolve("中文 资源包");
        createPlainPack(source, 33);
        String warningLike = "quote \" backslash \\ newline\n tab\t control\u0001 中文";
        String quoted = Reports.quote(warningLike);
        assertThat(quoted).startsWith("\"").endsWith("\"");
        assertThat(Json.parse(quoted)).isEqualTo(warningLike);
        assertThat(Json.parse(Reports.quote(null))).isNull();

        Result result = run("inspect", source.toString(), "--json");
        assertThat(result.code).isEqualTo(Main.EXIT_OK);
        Map<String, Object> json = object(result.out);
        assertThat(json.get("source")).isEqualTo(source.toAbsolutePath().normalize().toString());
    }

    @Test
    void formatsKnownAndUnknownPackFormats() {
        assertThat(Reports.format(PackFormat.of(33))).isEqualTo("33");
        assertThat(Reports.format(PackFormat.of(65, 1))).isEqualTo("65.1");
        assertThat(Reports.format(PackFormat.of(104, 0))).isEqualTo("104");
        assertThat(Reports.format(PackFormat.UNKNOWN)).isEqualTo("unknown");
        assertThat(Reports.format(null)).isEqualTo("unknown");
    }

    private void assertUsage(Result result, String message) {
        assertThat(result.code).isEqualTo(Main.EXIT_USAGE);
        assertThat(result.out).isEmpty();
        assertThat(result.err).startsWith("error: ").contains(message);
        assertThat(result.err).endsWith("Run 'viarp help' for usage." + NL);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(String json) throws IOException {
        return (Map<String, Object>) Json.parse(json.trim());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> errorObject(String json) throws IOException {
        Map<String, Object> root = (Map<String, Object>) Json.parse(json.trim());
        return (Map<String, Object>) root.get("error");
    }

    private static void createPlainPack(Path dir, int format) throws IOException {
        write(dir.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":" + format
                + ",\"description\":\"CLI test\"}}\n");
        write(dir.resolve("assets/demo/textures/item/x.png"), "custom namespace bytes");
    }

    private static void createShadyPack(Path dir, int format) throws IOException {
        write(dir.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":" + format
                + ",\"description\":\"CLI test\"}}\n");
        write(dir.resolve(BLIT + ".json"), "{}");
        write(dir.resolve(BLIT + ".vsh"), "// old blit vertex shader");
        write(dir.resolve(BLIT + ".fsh"), "// old blit fragment shader");
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private Result run(String... args) throws IOException {
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(outBytes, true, "UTF-8");
        PrintStream err = new PrintStream(errBytes, true, "UTF-8");
        int code;
        try {
            code = Main.run(args, out, err);
        } finally {
            out.flush();
            err.flush();
        }
        return new Result(code,
                new String(outBytes.toByteArray(), StandardCharsets.UTF_8),
                new String(errBytes.toByteArray(), StandardCharsets.UTF_8));
    }

    private static final class Result {
        final int code;
        final String out;
        final String err;

        Result(int code, String out, String err) {
            this.code = code;
            this.out = out;
            this.err = err;
        }
    }
}
