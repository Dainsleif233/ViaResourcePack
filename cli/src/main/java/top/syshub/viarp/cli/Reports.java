package top.syshub.viarp.cli;

import java.io.PrintStream;
import java.util.List;

import top.syshub.viarp.api.PackInspection;
import top.syshub.viarp.api.UpgradeException;
import top.syshub.viarp.api.UpgradeResult;
import top.syshub.viarp.api.ViaResourcePack;
import top.syshub.viarp.pack.PackFormat;

/** 文本与 JSON 输出；所有路径与消息都经 {@link #quote(String)} 转义。 */
final class Reports {

    private Reports() {
        throw new UnsupportedOperationException();
    }

    /** 与 core 的 PackFormat.toString() 一致；未识别格式显示 unknown。 */
    static String format(PackFormat format) {
        return format == null || !format.isKnown() ? "unknown" : format.toString();
    }

    static void inspectText(PrintStream out, PackInspection inspection) {
        out.println("source: " + inspection.source());
        out.println("input_kind: " + inspection.inputKind());
        out.println("recognized: " + inspection.isRecognized());
        out.println("legacy_texture_pack: " + inspection.isLegacyTexturePack());
        out.println("format: " + format(inspection.format()));
        out.println("target: " + format(inspection.target()));
        out.println("upgradable: " + inspection.isUpgradable());
    }

    static void inspectJson(PrintStream out, PackInspection inspection) {
        StringBuilder json = new StringBuilder();
        json.append('{');
        json.append("\"source\":").append(quote(inspection.source().toString()));
        json.append(",\"inputKind\":").append(quote(inspection.inputKind().name()));
        json.append(",\"recognized\":").append(inspection.isRecognized());
        json.append(",\"legacyTexturePack\":").append(inspection.isLegacyTexturePack());
        json.append(",\"format\":").append(quote(format(inspection.format())));
        json.append(",\"target\":").append(quote(format(inspection.target())));
        json.append(",\"upgradable\":").append(inspection.isUpgradable());
        json.append('}');
        out.println(json);
    }

    static void convertText(PrintStream out, UpgradeResult result) {
        out.println("source: " + result.source());
        out.println("output: " + result.output());
        out.println("output_kind: " + result.outputKind());
        out.println("source_format: " + format(result.sourceFormat()));
        out.println("target_format: " + format(result.targetFormat()));
        out.println("files_changed: " + result.filesChanged());
        out.println("changed_files:");
        for (String file : result.changedFiles()) {
            out.println("  - " + file);
        }
        out.println("warnings: " + result.warnings().size());
        for (String warning : result.warnings()) {
            out.println("  - " + warning);
        }
    }

    static void convertJson(PrintStream out, UpgradeResult result) {
        StringBuilder json = new StringBuilder();
        json.append('{');
        json.append("\"source\":").append(quote(result.source().toString()));
        json.append(",\"output\":").append(quote(result.output().toString()));
        json.append(",\"outputKind\":").append(quote(result.outputKind().name()));
        json.append(",\"sourceFormat\":").append(quote(format(result.sourceFormat())));
        json.append(",\"targetFormat\":").append(quote(format(result.targetFormat())));
        json.append(",\"filesChanged\":").append(result.filesChanged());
        json.append(",\"changedFiles\":");
        appendStringArray(json, result.changedFiles());
        json.append(",\"warnings\":");
        appendStringArray(json, result.warnings());
        json.append('}');
        out.println(json);
    }

    static void targetsText(PrintStream out) {
        List<PackFormat> targets = ViaResourcePack.supportedTargets();
        out.println("latest: " + format(ViaResourcePack.latestTarget()));
        out.println("targets: " + targets.size());
        for (PackFormat target : targets) {
            out.println("  - " + format(target));
        }
    }

    static void targetsJson(PrintStream out) {
        List<PackFormat> targets = ViaResourcePack.supportedTargets();
        StringBuilder json = new StringBuilder();
        json.append('{');
        json.append("\"latest\":").append(quote(format(ViaResourcePack.latestTarget())));
        json.append(",\"targets\":[");
        for (int i = 0; i < targets.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(quote(format(targets.get(i))));
        }
        json.append("]}");
        out.println(json);
    }

    static void versionText(PrintStream out) {
        out.println("ViaResourcePack " + ViaResourcePack.version());
    }

    static void versionJson(PrintStream out) {
        out.println("{\"version\":" + quote(ViaResourcePack.version()) + "}");
    }

    static void usageError(PrintStream err, boolean json, String message) {
        if (json) {
            writeError(err, "USAGE", message);
        } else {
            err.println("error: " + message);
            err.println("Run 'viarp help' for usage.");
        }
    }

    static void apiError(PrintStream err, boolean json, UpgradeException failure) {
        String message = textOf(failure.getMessage(), failure.getClass().getSimpleName());
        if (json) {
            writeError(err, failure.code().name(), message);
        } else {
            err.println("error: " + failure.code().name() + ": " + message);
        }
    }

    static void internalError(PrintStream err, boolean json, RuntimeException failure) {
        String message = textOf(failure.getMessage(), failure.getClass().getSimpleName());
        if (json) {
            writeError(err, "INTERNAL", message);
        } else {
            err.println("error: INTERNAL: " + message);
        }
    }

    private static void writeError(PrintStream err, String code, String message) {
        err.println("{\"error\":{\"code\":" + quote(code) + ",\"message\":" + quote(message) + "}}");
    }

    private static String textOf(String message, String fallback) {
        return message == null || message.isEmpty() ? fallback : message;
    }

    private static void appendStringArray(StringBuilder json, List<String> values) {
        json.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(quote(values.get(i)));
        }
        json.append(']');
    }

    /** 最小但完整的 JSON 字符串转义（引号、反斜杠、控制字符）；非 ASCII 字符按 UTF-8 原样输出。 */
    static String quote(String text) {
        if (text == null) {
            return "null";
        }
        StringBuilder quoted = new StringBuilder(text.length() + 2);
        quoted.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"':
                    quoted.append("\\\"");
                    break;
                case '\\':
                    quoted.append("\\\\");
                    break;
                case '\b':
                    quoted.append("\\b");
                    break;
                case '\f':
                    quoted.append("\\f");
                    break;
                case '\n':
                    quoted.append("\\n");
                    break;
                case '\r':
                    quoted.append("\\r");
                    break;
                case '\t':
                    quoted.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        quoted.append("\\u");
                        String hex = Integer.toHexString(c);
                        for (int pad = hex.length(); pad < 4; pad++) {
                            quoted.append('0');
                        }
                        quoted.append(hex);
                    } else {
                        quoted.append(c);
                    }
                    break;
            }
        }
        quoted.append('"');
        return quoted.toString();
    }
}
