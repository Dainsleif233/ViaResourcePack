package top.syshub.viarp.cli;

import java.io.PrintStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import top.syshub.viarp.api.PackFileKind;
import top.syshub.viarp.api.PackInspection;
import top.syshub.viarp.api.UpgradeException;
import top.syshub.viarp.api.UpgradeRequest;
import top.syshub.viarp.api.UpgradeResult;
import top.syshub.viarp.api.ViaResourcePack;
import top.syshub.viarp.pack.PackFormat;

/**
 * ViaResourcePack 命令行入口：只调用 top.syshub.viarp.api 的公开 API，不访问游戏目录、配置或缓存。
 *
 * <p>退出码：0 成功；1 API/转换错误；2 命令行用法错误。
 */
public final class Main {

    public static final int EXIT_OK = 0;
    public static final int EXIT_FAILURE = 1;
    public static final int EXIT_USAGE = 2;

    private static final Set<String> NO_OPTIONS = Collections.emptySet();

    private Main() {
        throw new UnsupportedOperationException();
    }

    public static void main(String[] args) {
        int exitCode = run(args, System.out, System.err);
        if (exitCode != EXIT_OK) {
            System.exit(exitCode);
        }
    }

    /** 在给定的输出流上执行一次 CLI，返回退出码；便于测试和嵌入，不会调用 System.exit。 */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        if (out == null) {
            throw new NullPointerException("out");
        }
        if (err == null) {
            throw new NullPointerException("err");
        }
        String[] arguments = args == null ? new String[0] : args;
        boolean jsonRequested = wantsJson(arguments);
        try {
            return dispatch(arguments, out);
        } catch (UsageException e) {
            Reports.usageError(err, jsonRequested, e.getMessage());
            return EXIT_USAGE;
        } catch (UpgradeException e) {
            Reports.apiError(err, jsonRequested, e);
            return EXIT_FAILURE;
        } catch (RuntimeException e) {
            Reports.internalError(err, jsonRequested, e);
            return EXIT_FAILURE;
        }
    }

    private static int dispatch(String[] args, PrintStream out) throws UsageException, UpgradeException {
        if (args.length == 0) {
            Help.printGeneral(out);
            return EXIT_OK;
        }
        String command = args[0];
        if ("-h".equals(command) || "--help".equals(command)) {
            Help.printGeneral(out);
            return EXIT_OK;
        }
        if ("-V".equals(command) || "--version".equals(command)) {
            Reports.versionText(out);
            return EXIT_OK;
        }
        if ("inspect".equals(command)) {
            return inspect(args, out);
        }
        if ("convert".equals(command)) {
            return convert(args, out);
        }
        if ("targets".equals(command)) {
            return targets(args, out);
        }
        if ("version".equals(command)) {
            return version(args, out);
        }
        if ("help".equals(command)) {
            return help(args, out);
        }
        throw new UsageException("Unknown command: " + command);
    }

    private static int help(String[] args, PrintStream out) throws UsageException {
        if (args.length == 1) {
            Help.printGeneral(out);
            return EXIT_OK;
        }
        if (args.length > 2) {
            throw new UsageException("Too many arguments for help");
        }
        String topic = args[1];
        if ("-h".equals(topic) || "--help".equals(topic) || "help".equals(topic)) {
            Help.printGeneral(out);
            return EXIT_OK;
        }
        if (!Help.printCommand(out, topic)) {
            throw new UsageException("Unknown command: " + topic);
        }
        return EXIT_OK;
    }

    private static int inspect(String[] args, PrintStream out) throws UsageException, UpgradeException {
        CliArguments parsed = CliArguments.parse(args, 1, options("target"), options("json", "help"));
        if (parsed.flag("help")) {
            Help.printCommand(out, "inspect");
            return EXIT_OK;
        }
        requirePositionals(parsed, 1, "<source>");
        Path source = parsePath(parsed.positionals().get(0), "source");
        PackFormat target = parsed.value("target") == null ? null : parseTarget(parsed.value("target"));
        PackInspection inspection = target == null ? ViaResourcePack.inspect(source)
                : ViaResourcePack.inspect(source, target);
        if (parsed.flag("json")) {
            Reports.inspectJson(out, inspection);
        } else {
            Reports.inspectText(out, inspection);
        }
        return EXIT_OK;
    }

    private static int convert(String[] args, PrintStream out) throws UsageException, UpgradeException {
        CliArguments parsed = CliArguments.parse(args, 1,
                options("target", "output-kind", "compression-level"),
                options("json", "overwrite", "help"));
        if (parsed.flag("help")) {
            Help.printCommand(out, "convert");
            return EXIT_OK;
        }
        requirePositionals(parsed, 2, "<source>", "<output>");
        Path source = parsePath(parsed.positionals().get(0), "source");
        Path output = parsePath(parsed.positionals().get(1), "output");
        UpgradeRequest.Builder request = UpgradeRequest.builder(source, output);
        String target = parsed.value("target");
        if (target != null) {
            request.target(parseTarget(target));
        }
        String outputKind = parsed.value("output-kind");
        if (outputKind != null) {
            request.outputKind(parseOutputKind(outputKind));
        }
        String compressionLevel = parsed.value("compression-level");
        if (compressionLevel != null) {
            request.compressionLevel(parseCompressionLevel(compressionLevel));
        }
        request.overwrite(parsed.flag("overwrite"));
        UpgradeResult result = ViaResourcePack.convert(request.build());
        if (parsed.flag("json")) {
            Reports.convertJson(out, result);
        } else {
            Reports.convertText(out, result);
        }
        return EXIT_OK;
    }

    private static int targets(String[] args, PrintStream out) throws UsageException {
        CliArguments parsed = CliArguments.parse(args, 1, NO_OPTIONS, options("json", "help"));
        if (parsed.flag("help")) {
            Help.printCommand(out, "targets");
            return EXIT_OK;
        }
        requirePositionals(parsed, 0);
        if (parsed.flag("json")) {
            Reports.targetsJson(out);
        } else {
            Reports.targetsText(out);
        }
        return EXIT_OK;
    }

    private static int version(String[] args, PrintStream out) throws UsageException {
        CliArguments parsed = CliArguments.parse(args, 1, NO_OPTIONS, options("json", "help"));
        if (parsed.flag("help")) {
            Help.printCommand(out, "version");
            return EXIT_OK;
        }
        requirePositionals(parsed, 0);
        if (parsed.flag("json")) {
            Reports.versionJson(out);
        } else {
            Reports.versionText(out);
        }
        return EXIT_OK;
    }

    private static void requirePositionals(CliArguments parsed, int expected, String... names)
            throws UsageException {
        List<String> actual = parsed.positionals();
        if (actual.size() < expected) {
            throw new UsageException("Missing " + names[actual.size()]);
        }
        if (actual.size() > expected) {
            throw new UsageException("Unexpected argument: " + actual.get(expected));
        }
    }

    private static Path parsePath(String raw, String label) throws UsageException {
        try {
            return Paths.get(raw);
        } catch (InvalidPathException e) {
            throw new UsageException("Invalid " + label + " path: " + raw);
        }
    }

    /** 接受 <major> 或 <major>.<minor>，例如 34、104 或 104.0。 */
    static PackFormat parseTarget(String raw) throws UsageException {
        if (raw == null) {
            throw new UsageException("Missing target format");
        }
        String[] parts = raw.split("\\.", -1);
        if (parts.length < 1 || parts.length > 2 || !isDigits(parts[0])) {
            throw invalidTarget(raw);
        }
        int major;
        int minor = 0;
        try {
            major = Integer.parseInt(parts[0]);
            if (parts.length == 2) {
                if (!isDigits(parts[1])) {
                    throw invalidTarget(raw);
                }
                minor = Integer.parseInt(parts[1]);
            }
        } catch (NumberFormatException e) {
            throw invalidTarget(raw);
        }
        return PackFormat.of(major, minor);
    }

    private static boolean isDigits(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static UsageException invalidTarget(String raw) {
        return new UsageException("Invalid target format: '" + raw
                + "' (expected <major> or <major>.<minor>, for example 34 or 104.0)");
    }

    private static PackFileKind parseOutputKind(String raw) throws UsageException {
        String normalized = raw.toLowerCase(Locale.ROOT);
        if ("zip".equals(normalized)) {
            return PackFileKind.ZIP;
        }
        if ("directory".equals(normalized) || "dir".equals(normalized)) {
            return PackFileKind.DIRECTORY;
        }
        throw new UsageException("Invalid output kind: '" + raw + "' (expected zip or directory)");
    }

    static int parseCompressionLevel(String raw) throws UsageException {
        if (raw == null || raw.isEmpty()) {
            throw new UsageException("Missing compression level");
        }
        try {
            int level = Integer.parseInt(raw);
            if (level >= UpgradeRequest.DEFAULT_COMPRESSION && level <= UpgradeRequest.BEST_COMPRESSION) {
                return level;
            }
        } catch (NumberFormatException ignored) {
            // 统一走下面的用法错误提示。
        }
        throw new UsageException("Invalid compression level: '" + raw
                + "' (expected 0-9, or -1 for default)");
    }

    private static boolean wantsJson(String[] args) {
        for (String arg : args) {
            if ("--".equals(arg)) {
                break;
            }
            if ("--json".equals(arg)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> options(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }
}
