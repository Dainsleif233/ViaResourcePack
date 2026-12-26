package top.syshub.viarp.json;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 JSON 读写器。
 *
 * <p>为什么不用 Gson：core 要在 MC 1.14.4（gson 2.8.0）到 26.4.1（gson 2.15.0）之间
 * 通用，而这段区间里 Gson 的静态入口有过增删（{@code JsonParser.parseString} 直到
 * 2.8.6 才有，实例方法 {@code parse} 长期处于 deprecated 状态）。资源包元数据的
 * JSON 读写不依赖不同客户端所携带的 Gson 版本。
 *
 * <p>解析是**宽松**的：允许 UTF-8 BOM、{@code //} 与 {@code /* *\/} 注释、以及
 * 对象/数组末尾多余的逗号——现实里的资源包 {@code pack.mcmeta} 常有这些毛病，而
 * 原版自己也用 lenient 模式读它。
 *
 * <p>值的 Java 映射：对象 → {@link LinkedHashMap}，数组 → {@link ArrayList}，
 * 字符串 → {@link String}，数字 → {@link Long}、{@link Double} 或 {@link BigDecimal}，
 * 布尔 → {@link Boolean}，null → {@code null}。
 */
public final class Json {

    /** 输入文本上限；超出时解析直接拒绝，迁移侧据此区分「解析器预算」与「语法非法」。 */
    public static final int MAX_INPUT_CHARS = 4 * 1024 * 1024;
    private static final int MAX_CONTAINER_DEPTH = 96;
    private static final int MAX_NUMBER_LENGTH = 512;
    private static final int MAX_PRETTY_DEPTH = 16;
    private static final int MAX_PRETTY_CHARS = 1024 * 1024;
    private static final int MAX_OUTPUT_CHARS = 32 * 1024 * 1024;

    private final String text;
    private final boolean rejectDuplicateKeys;
    private final boolean strict;
    private int pos;

    private Json(String text, boolean rejectDuplicateKeys, boolean strict) {
        this.text = text;
        this.rejectDuplicateKeys = rejectDuplicateKeys;
        this.strict = strict;
    }

    /** 解析一段 JSON 文本。 */
    public static Object parse(String raw) throws JsonException {
        return parse(raw, false, false);
    }

    /** 严格解析：在 {@link #parse} 的语法校验之外再拒绝 BOM、注释与对象/数组的尾逗号（RFC 8259）。 */
    public static Object parseStrict(String raw) throws JsonException {
        return parse(raw, false, true);
    }

    private static Object parse(String raw, boolean rejectDuplicateKeys, boolean strict) throws JsonException {
        if (raw == null) {
            throw new JsonException("input is null");
        }
        String text = raw;
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            if (strict) {
                throw new JsonException("UTF-8 BOM is not allowed in strict JSON");
            }
            text = text.substring(1);
        }
        if (text.length() > MAX_INPUT_CHARS) {
            throw new JsonException("JSON input exceeds " + MAX_INPUT_CHARS + " characters");
        }
        Json json = new Json(text, rejectDuplicateKeys, strict);
        json.skipWhitespace();
        Object value = json.readValue(0);
        json.skipWhitespace();
        if (json.pos < json.text.length()) {
            throw json.error("trailing content");
        }
        return value;
    }

    /** 解析并要求顶层是对象。 */
    public static Map<String, Object> parseObject(String raw) throws JsonException {
        return requireObject(parse(raw));
    }

    /** 内容改写要求唯一键和精确数值，但仍接受注释和尾逗号。 */
    public static Map<String, Object> parseObjectRejectingDuplicateKeys(String raw) throws JsonException {
        return requireObject(parse(raw, true, false));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requireObject(Object value) throws JsonException {
        if (!(value instanceof Map)) {
            throw new JsonException("expected a JSON object at top level, got "
                    + (value == null ? "null" : value.getClass().getSimpleName()));
        }
        return (Map<String, Object>) value;
    }

    // ────────────────────────────── 读取 ──────────────────────────────

    private Object readValue(int depth) throws JsonException {
        if (pos >= text.length()) {
            throw error("unexpected end of input");
        }
        char c = text.charAt(pos);
        switch (c) {
            case '{':
                checkContainerDepth(depth);
                return readObject(depth + 1);
            case '[':
                checkContainerDepth(depth);
                return readArray(depth + 1);
            case '"':
                return readString();
            case 't':
                expect("true");
                return Boolean.TRUE;
            case 'f':
                expect("false");
                return Boolean.FALSE;
            case 'n':
                expect("null");
                return null;
            default:
                return readNumber();
        }
    }

    private void checkContainerDepth(int depth) throws JsonException {
        if (depth >= MAX_CONTAINER_DEPTH) {
            throw error("JSON nesting exceeds " + MAX_CONTAINER_DEPTH + " containers");
        }
    }

    private Map<String, Object> readObject(int depth) throws JsonException {
        pos++; // '{'
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        skipWhitespace();
        if (peek() == '}') {
            pos++;
            return map;
        }
        while (true) {
            skipWhitespace();
            if (peek() == '}') { // 容忍末尾逗号
                if (strict) {
                    throw error("trailing comma is not allowed in strict JSON");
                }
                pos++;
                return map;
            }
            if (peek() != '"') {
                throw error("expected a quoted object key");
            }
            String key = readString();
            if (rejectDuplicateKeys && map.containsKey(key)) {
                throw error("duplicate object key: " + key);
            }
            skipWhitespace();
            if (peek() != ':') {
                throw error("expected ':' after object key");
            }
            pos++;
            skipWhitespace();
            map.put(key, readValue(depth));
            skipWhitespace();
            char c = peek();
            if (c == ',') {
                pos++;
            } else if (c == '}') {
                pos++;
                return map;
            } else {
                throw error("expected ',' or '}' in object");
            }
        }
    }

    private List<Object> readArray(int depth) throws JsonException {
        pos++; // '['
        List<Object> list = new ArrayList<Object>();
        skipWhitespace();
        if (peek() == ']') {
            pos++;
            return list;
        }
        while (true) {
            skipWhitespace();
            if (peek() == ']') { // 容忍末尾逗号
                if (strict) {
                    throw error("trailing comma is not allowed in strict JSON");
                }
                pos++;
                return list;
            }
            list.add(readValue(depth));
            skipWhitespace();
            char c = peek();
            if (c == ',') {
                pos++;
            } else if (c == ']') {
                pos++;
                return list;
            } else {
                throw error("expected ',' or ']' in array");
            }
        }
    }

    private String readString() throws JsonException {
        pos++; // opening quote
        StringBuilder out = new StringBuilder();
        while (true) {
            if (pos >= text.length()) {
                throw error("unterminated string");
            }
            char c = text.charAt(pos++);
            if (c == '"') {
                return out.toString();
            }
            if (c != '\\') {
                if (c < 0x20) {
                    pos--;
                    throw error("unescaped control character in string");
                }
                out.append(c);
                continue;
            }
            if (pos >= text.length()) {
                throw error("unterminated escape sequence");
            }
            char esc = text.charAt(pos++);
            switch (esc) {
                case '"':
                    out.append('"');
                    break;
                case '\\':
                    out.append('\\');
                    break;
                case '/':
                    out.append('/');
                    break;
                case 'b':
                    out.append('\b');
                    break;
                case 'f':
                    out.append('\f');
                    break;
                case 'n':
                    out.append('\n');
                    break;
                case 'r':
                    out.append('\r');
                    break;
                case 't':
                    out.append('\t');
                    break;
                case 'u':
                    if (pos + 4 > text.length()) {
                        throw error("truncated \\u escape");
                    }
                    int code = 0;
                    for (int i = 0; i < 4; i++) {
                        int digit = hexDigit(text.charAt(pos + i));
                        if (digit < 0) {
                            throw error("invalid \\u escape: " + text.substring(pos, pos + 4));
                        }
                        code = (code << 4) | digit;
                    }
                    pos += 4;
                    out.append((char) code);
                    break;
                default:
                    throw error("invalid escape: \\" + esc);
            }
        }
    }

    private Object readNumber() throws JsonException {
        int start = pos;
        if (peek() == '-') {
            pos++;
        }
        if (pos >= text.length()) {
            throw error("expected a value");
        }
        char first = text.charAt(pos);
        if (first == '0') {
            pos++;
            if (pos < text.length() && isDigit(text.charAt(pos))) {
                throw error("leading zero in number");
            }
        } else if (first >= '1' && first <= '9') {
            pos++;
            while (pos < text.length() && isDigit(text.charAt(pos))) {
                pos++;
            }
        } else {
            throw error(pos == start ? "expected a value" : "invalid number");
        }

        boolean floating = false;
        if (pos < text.length() && text.charAt(pos) == '.') {
            floating = true;
            pos++;
            int fracStart = pos;
            while (pos < text.length() && isDigit(text.charAt(pos))) {
                pos++;
            }
            if (pos == fracStart) {
                throw error("missing fraction digits in number");
            }
        }
        if (pos < text.length() && (text.charAt(pos) == 'e' || text.charAt(pos) == 'E')) {
            floating = true;
            pos++;
            if (pos < text.length() && (text.charAt(pos) == '+' || text.charAt(pos) == '-')) {
                pos++;
            }
            int expStart = pos;
            while (pos < text.length() && isDigit(text.charAt(pos))) {
                pos++;
            }
            if (pos == expStart) {
                throw error("missing exponent digits in number");
            }
        }
        if (pos - start > MAX_NUMBER_LENGTH) {
            throw error("number exceeds " + MAX_NUMBER_LENGTH + " characters");
        }
        String token = text.substring(start, pos);
        if (rejectDuplicateKeys) {
            return exactNumber(token, floating);
        }
        if (!floating && !"-0".equals(token)) {
            try {
                return Long.valueOf(token);
            } catch (NumberFormatException ignored) {
                // 超出 long 范围的整数回落为 double。
            }
        }
        try {
            double parsed = Double.parseDouble(token);
            if (Double.isInfinite(parsed) || Double.isNaN(parsed)) {
                throw error("number out of double range: " + token);
            }
            return Double.valueOf(parsed);
        } catch (NumberFormatException e) {
            throw error("invalid number: " + token);
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private Number exactNumber(String token, boolean floating) throws JsonException {
        if (!floating && !"-0".equals(token)) {
            try {
                return Long.valueOf(token);
            } catch (NumberFormatException ignored) {
                // 大整数也要保留精度，不能通过 double 受舍入影响。
            }
        }
        try {
            BigDecimal number = new BigDecimal(token);
            if (number.signum() == 0 && token.charAt(0) == '-') {
                return Double.valueOf(-0.0d);
            }
            return number;
        } catch (NumberFormatException e) {
            throw error("invalid exact number: " + token);
        }
    }

    private void expect(String literal) throws JsonException {
        if (!text.startsWith(literal, pos)) {
            throw error("expected '" + literal + "'");
        }
        pos += literal.length();
    }

    private char peek() throws JsonException {
        if (pos >= text.length()) {
            throw error("unexpected end of input");
        }
        return text.charAt(pos);
    }

    private void skipWhitespace() throws JsonException {
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else if (c == '/' && pos + 1 < text.length() && text.charAt(pos + 1) == '/') {
                if (strict) {
                    throw error("comments are not allowed in strict JSON");
                }
                pos += 2;
                while (pos < text.length() && text.charAt(pos) != '\n') {
                    pos++;
                }
            } else if (c == '/' && pos + 1 < text.length() && text.charAt(pos + 1) == '*') {
                if (strict) {
                    throw error("comments are not allowed in strict JSON");
                }
                int commentStart = pos;
                pos += 2;
                boolean closed = false;
                while (pos + 1 < text.length()) {
                    if (text.charAt(pos) == '*' && text.charAt(pos + 1) == '/') {
                        pos += 2;
                        closed = true;
                        break;
                    }
                    pos++;
                }
                if (!closed) {
                    pos = commentStart;
                    throw error("unterminated block comment");
                }
            } else {
                break;
            }
        }
    }

    private JsonException error(String reason) {
        int line = 1;
        int col = 1;
        for (int i = 0; i < pos && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
                col = 1;
            } else {
                col++;
            }
        }
        return new JsonException(reason + " (line " + line + ", column " + col + ")");
    }

    // ────────────────────────────── 写出 ──────────────────────────────

    /** 把 {@link #parse} 支持的值结构写回 JSON 文本（默认两空格缩进；深层或大体积起切换紧凑格式防放大）。 */
    public static String write(Object value) {
        StringBuilder out = new StringBuilder();
        IdentityHashMap<Object, Boolean> active = new IdentityHashMap<Object, Boolean>();
        writeValue(out, value, 0, active);
        append(out, '\n');
        return out.toString();
    }

    private static void writeValue(StringBuilder out, Object value, int indent,
                                   IdentityHashMap<Object, Boolean> active) {
        if (value == null) {
            append(out, "null");
        } else if (value instanceof Map) {
            writeObject(out, (Map<?, ?>) value, indent, active);
        } else if (value instanceof List) {
            writeArray(out, (List<?>) value, indent, active);
        } else if (value instanceof String) {
            writeString(out, (String) value);
        } else if (value instanceof Boolean) {
            append(out, value.toString());
        } else if (value instanceof Number) {
            writeNumber(out, (Number) value);
        } else {
            writeString(out, value.toString());
        }
    }

    private static void writeObject(StringBuilder out, Map<?, ?> map, int indent,
                                    IdentityHashMap<Object, Boolean> active) {
        if (indent >= MAX_CONTAINER_DEPTH) {
            throw new IllegalArgumentException("JSON nesting exceeds " + MAX_CONTAINER_DEPTH + " containers");
        }
        if (map.isEmpty()) {
            append(out, "{}");
            return;
        }
        if (active.put(map, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("Cyclic JSON object");
        }
        try {
            boolean startedPretty = shouldPretty(out, indent);
            append(out, startedPretty ? "{\n" : "{");
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                boolean pretty = shouldPretty(out, indent);
                if (!first) {
                    append(out, pretty ? ",\n" : ",");
                }
                first = false;
                if (pretty) {
                    indent(out, indent + 1);
                }
                writeString(out, String.valueOf(entry.getKey()));
                append(out, pretty ? ": " : ":");
                writeValue(out, entry.getValue(), indent + 1, active);
            }
            if (startedPretty && shouldPretty(out, indent)) {
                append(out, '\n');
                indent(out, indent);
            }
            append(out, '}');
        } finally {
            active.remove(map);
        }
    }

    private static void writeArray(StringBuilder out, List<?> list, int indent,
                                   IdentityHashMap<Object, Boolean> active) {
        if (indent >= MAX_CONTAINER_DEPTH) {
            throw new IllegalArgumentException("JSON nesting exceeds " + MAX_CONTAINER_DEPTH + " containers");
        }
        if (list.isEmpty()) {
            append(out, "[]");
            return;
        }
        if (active.put(list, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("Cyclic JSON array");
        }
        try {
            boolean startedPretty = shouldPretty(out, indent);
            append(out, startedPretty ? "[\n" : "[");
            for (int i = 0; i < list.size(); i++) {
                boolean pretty = shouldPretty(out, indent);
                if (i > 0) {
                    append(out, pretty ? ",\n" : ",");
                }
                if (pretty) {
                    indent(out, indent + 1);
                }
                writeValue(out, list.get(i), indent + 1, active);
            }
            if (startedPretty && shouldPretty(out, indent)) {
                append(out, '\n');
                indent(out, indent);
            }
            append(out, ']');
        } finally {
            active.remove(list);
        }
    }

    private static void writeNumber(StringBuilder out, Number number) {
        if (number instanceof Double || number instanceof Float) {
            double d = number.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new IllegalArgumentException("Non-finite JSON number: " + d);
            }
            // (double) Long.MAX_VALUE 会舍入到 2^63；用上界开区间避免饱和截断，也不要把负零写成整数。
            if (d >= -0x1.0p63 && d < 0x1.0p63 && d == Math.rint(d)
                    && Double.doubleToRawLongBits(d) != Long.MIN_VALUE) {
                append(out, Long.toString((long) d));
                return;
            }
        }
        append(out, number.toString());
    }

    private static void writeString(StringBuilder out, String value) {
        append(out, '"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    append(out, "\\\"");
                    break;
                case '\\':
                    append(out, "\\\\");
                    break;
                case '\b':
                    append(out, "\\b");
                    break;
                case '\f':
                    append(out, "\\f");
                    break;
                case '\n':
                    append(out, "\\n");
                    break;
                case '\r':
                    append(out, "\\r");
                    break;
                case '\t':
                    append(out, "\\t");
                    break;
                default:
                    if (c < 0x20) {
                        append(out, String.format("\\u%04x", (int) c));
                    } else {
                        append(out, c);
                    }
            }
        }
        append(out, '"');
    }

    private static boolean shouldPretty(StringBuilder out, int indent) {
        return indent < MAX_PRETTY_DEPTH && out.length() < MAX_PRETTY_CHARS;
    }

    private static void indent(StringBuilder out, int level) {
        checkOutputBudget(out, level * 2);
        for (int i = 0; i < level; i++) {
            out.append("  ");
        }
    }

    private static void append(StringBuilder out, char c) {
        checkOutputBudget(out, 1);
        out.append(c);
    }

    private static void append(StringBuilder out, String s) {
        checkOutputBudget(out, s.length());
        out.append(s);
    }

    private static void checkOutputBudget(StringBuilder out, int extra) {
        if (extra > MAX_OUTPUT_CHARS - out.length()) {
            throw new IllegalArgumentException("JSON output exceeds " + MAX_OUTPUT_CHARS + " characters");
        }
    }
}
