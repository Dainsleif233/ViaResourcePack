package top.syshub.viarp.cli;

import java.io.PrintStream;

/** 内置帮助文本；不依赖终端宽度或外部资源。 */
final class Help {

    private static final String[] GENERAL = {
        "ViaResourcePack command line tool",
        "",
        "Usage:",
        "  viarp <command> [options]",
        "  viarp <command> --help",
        "",
        "Commands:",
        "  inspect <source> [options]",
        "      Inspect a resource pack without modifying it.",
        "  convert <source> <output> [options]",
        "      Upgrade a resource pack and write the result to a new path.",
        "  targets [--json]",
        "      List the supported target formats.",
        "  version [--json]",
        "      Print the ViaResourcePack version.",
        "  help [command]",
        "      Show this help or the help for one command.",
        "",
        "Options:",
        "  --json                 Print machine-readable JSON (all commands).",
        "  --target <format>     Target format: <major> or <major>.<minor> (inspect, convert).",
        "  --output-kind <kind>  Output kind for convert: zip or directory.",
        "  --compression-level <n>  ZIP compression: 0 (stored) to 9, or -1 for default (convert).",
        "  --overwrite            Allow convert to replace an existing output path.",
        "  -h, --help             Show help.",
        "  -V, --version          Print the ViaResourcePack version (top level).",
        "  --                      Stop option parsing; remaining arguments are paths.",
        "",
        "Exit codes:",
        "  0  success",
        "  1  API or conversion error (the error code is printed)",
        "  2  command-line usage error"
    };

    private static final String[] INSPECT = {
        "Usage: viarp inspect <source> [--target <format>] [--json]",
        "",
        "Inspect a resource pack without modifying it.",
        "",
        "Arguments:",
        "  <source>             Resource pack ZIP file or directory.",
        "",
        "Options:",
        "  --target <format>    Target format: <major> or <major>.<minor> (default: latest).",
        "  --json                 Print machine-readable JSON.",
        "  -h, --help             Show this help."
    };

    private static final String[] CONVERT = {
        "Usage: viarp convert <source> <output> [--target <format>]",
        "                       [--output-kind <zip|directory>] [--compression-level <level>]",
        "                       [--overwrite] [--json]",
        "",
        "Upgrade a resource pack and write the result to <output>. The source is never modified.",
        "",
        "Arguments:",
        "  <source>              Resource pack ZIP file or directory.",
        "  <output>              Destination ZIP file or directory; must not overlap <source>.",
        "",
        "Options:",
        "  --target <format>     Target format: <major> or <major>.<minor> (default: latest).",
        "  --output-kind <kind>  zip or directory (default: same kind as the input).",
        "  --compression-level <level>",
        "                         ZIP compression level: 0 (stored, no compression) to 9;",
        "                         -1 uses the default (default: -1). Ignored for directory output.",
        "  --overwrite            Replace an existing output path.",
        "  --json                 Print machine-readable JSON.",
        "  -h, --help             Show this help."
    };

    private static final String[] TARGETS = {
        "Usage: viarp targets [--json]",
        "",
        "List the official target formats accepted by inspect and convert.",
        "",
        "Options:",
        "  --json      Print machine-readable JSON.",
        "  -h, --help  Show this help."
    };

    private static final String[] VERSION = {
        "Usage: viarp version [--json]",
        "",
        "Print the ViaResourcePack version reported by the bundled API.",
        "",
        "Options:",
        "  --json      Print machine-readable JSON.",
        "  -h, --help  Show this help."
    };

    private Help() {
        throw new UnsupportedOperationException();
    }

    static void printGeneral(PrintStream out) {
        print(out, GENERAL);
    }

    /** 打印指定命令的帮助；未知命令返回 false。 */
    static boolean printCommand(PrintStream out, String command) {
        if ("inspect".equals(command)) {
            print(out, INSPECT);
        } else if ("convert".equals(command)) {
            print(out, CONVERT);
        } else if ("targets".equals(command)) {
            print(out, TARGETS);
        } else if ("version".equals(command)) {
            print(out, VERSION);
        } else {
            return false;
        }
        return true;
    }

    private static void print(PrintStream out, String[] lines) {
        for (String line : lines) {
            out.println(line);
        }
    }
}
