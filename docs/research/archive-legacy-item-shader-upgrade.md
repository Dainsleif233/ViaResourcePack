# 归档：历史旧版原版 Item 顶点着色器迁移实现（LegacyItemShaderUpgrade）

> 归档说明：本项目原在现代升级组中探索了针对 `assets/minecraft/shaders/core/item.vsh` 的 GLSL 接口 ABI 自动移植算法。为恪守红线 12 规范（不篡改着色器物理算法、防止非标 GLSL 导致图形驱动编译崩溃）并保持主干升级管线的纯净与稳定性，该迁移逻辑已从主转换管线中正式下线，全量源码与完整测试用例于本文档中永久归档备查。

---

## 一、设计背景与解决的问题

在 Minecraft 26.2 至 26.3 期间（快照 26.3 Snapshot 5 起，资源包格式从 `88.0 <= pack_format < 93.0` 升至 `97.1`），官方对图形渲染后端进行了 ShaderC 重构：
1. **显式 Location 绑定**：强制要求所有的顶点输入属性显式声明 `layout(location = ...) in ...`；
2. **导入语法由 `#moj_import` 变为 `#include`**：且要求按全限定资源 ID（如 `<minecraft:light.glsl>`）查找，不再基于引用文件目录相对路径；
3. **接口管线重组**：引入 `DynamicTransforms`、`Lighting`、`OIT` 通道，废除了旧的 `sample_lightmap`、`minecraft_mix_light` 等函数调用。

原方案设计了一套专用的 GLSL 词法分词器与 AST 白名单校验器，在确保着色器仅包含标准原版派生逻辑的前提下，将用户的顶点着色与光照代码安全注入到新版 97.1 接口契约中。

---

## 二、下线原因

1. **红线 12 原则一致性**：着色器属于高度敏感的底层图形管线代码，任何形式的文本重写若遇到非标语法、定制 include 宏或变体驱动黑魔法，极易引起着色器编译失败导致客户端黑屏或崩溃；
2. **诊断优于盲改**：对于着色器接口断裂，统一采用 `ShaderBoundaryDiagnostics.java` 报告明确的保留诊断与人工迁移指导，绝不自动篡改用户文件；
3. **主线架构解耦**：移除重型 GLSL Lexer 与 AST 状态机，减轻核心转换器的维护负担。

---

## 三、归档全量实现源码（`LegacyItemShaderUpgrade.java`）

```java
package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.pack.PackFormat;

/** 移植符合旧版原版 item ABI 的顶点着色及光照逻辑，不改写任意 GLSL。 */
final class LegacyItemShaderUpgrade {
    static final String ITEM = "assets/minecraft/shaders/core/item.vsh";
    private static final String INCLUDE = "assets/minecraft/shaders/include/";
    private static final List<String> IMPORTS = Arrays.asList("light", "fog", "dynamictransforms",
            "projection", "sample_lightmap");
    private static final List<String> INPUTS = Arrays.asList("vec3 Position", "vec4 Color", "vec2 UV0",
            "ivec2 UV1", "ivec2 UV2", "vec2 UV3", "vec3 Normal");
    private static final List<String> OUTPUTS = Arrays.asList("float sphericalVertexDistance",
            "float cylindricalVertexDistance", "vec4 vertexColor", "vec4 lightMapColor", "vec4 overlayColor",
            "vec2 texCoord0", "vec2 texCoordGlint");
    private static final String SAMPLERS = "uniform sampler2D Sampler1;\nuniform sampler2D Sampler2;\n";
    private static final String ID = "[A-Za-z_][A-Za-z0-9_]*";
    private static final Pattern NAME = Pattern.compile(ID);
    private static final Pattern SWIZZLE = Pattern.compile("[xyzw]{1,4}|[rgba]{1,4}|[stpq]{1,4}");
    private static final Pattern LEXER = Pattern.compile("(?<skip>//[^\n]*|/\\*[\\s\\S]*?\\*/|[ \t\n]+)"
            + "|(?<directive>#[^\n]*)|(?<name>" + ID + ")"
            + "|(?<number>(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?[fFuU]?)"
            + "|==|!=|<=|>=|&&|\\|\\||\\+\\+|--|[{}()=;,.+*/%!?<>:\\-]");
    private static final Set<String> TYPES = words("bool int uint float vec2 vec3 vec4 ivec2 ivec3 ivec4"
            + " uvec2 uvec3 uvec4 bvec2 bvec3 bvec4");
    private static final Set<String> PURE = words("abs min max clamp mix step smoothstep dot length normalize"
            + " pow sqrt floor ceil fract round sign any all not lessThan lessThanEqual greaterThan greaterThanEqual"
            + " equal notEqual");
    private static final Set<String> ITEM_VALUES = words("Position Color UV0 UV1 UV2 Normal Light0_Direction Light1_Direction");
    private static final Set<String> RESERVED = words("UV3 texCoordGlint GLINT GLINT_SPECIAL OIT_ALPHA_ONLY"
            + " OIT_ACCUMULATE ALPHA_CUTOUT Sampler1 Sampler2 main void return if else const uniform in out layout"
            + " ModelViewMat TextureMat ColorModulator ModelOffset ProjMat Fog Projection DynamicTransforms Lighting"
            + " FogColor FogEnvironmentalStart FogEnvironmentalEnd FogRenderDistanceStart FogRenderDistanceEnd"
            + " FogSkyEnd FogCloudsEnd fog_spherical_distance fog_cylindrical_distance apply_fog linear_fog_value"
            + " minecraft_mix_light minecraft_compute_light minecraft_mix_light_separate sample_lightmap texelFetch"
            + " sphericalVertexDistance cylindricalVertexDistance vertexColor lightMapColor overlayColor texCoord0 true false");
    private static final Set<String> BINARY = words("+ - * / % < <= > >= == != && ||");
    private static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_TOKENS = 4096;

    private LegacyItemShaderUpgrade() {
    }

    static boolean apply(PackFormat source, UpgradeWorkspace workspace) throws IOException {
        if (source.compareTo(PackFormat.of(88)) < 0 || source.compareTo(PackFormat.of(93)) >= 0
                || !workspace.hasFile(ITEM)) {
            return false;
        }
        try {
            checkDependencies(workspace);
            if (Files.size(workspace.path(ITEM)) > MAX_BYTES) {
                throw new UnsupportedShader("超过着色器迁移读取上限");
            }
            String text = workspace.readText(ITEM, "93.0 item 着色器迁移");
            if (text == null) {
                return false;
            }
            String migrated = new Stage(text.replace("\r\n", "\n").replace('\r', '\n')).migrate();
            workspace.writeText(ITEM, migrated);
            return true;
        } catch (UnsupportedShader e) {
            workspace.warn("93.0 [" + ITEM + "] 未自动迁移：" + e.getMessage() + "；原文件保留。");
            return false;
        }
    }

    private static void checkDependencies(UpgradeWorkspace workspace) throws IOException, UnsupportedShader {
        List<String> paths = new ArrayList<String>(Arrays.asList("assets/minecraft/shaders/core/item.fsh",
                "assets/minecraft/shaders/core/item.json", INCLUDE + "globals.glsl", INCLUDE + "oit.glsl"));
        for (String name : IMPORTS) {
            paths.add(INCLUDE + name + ".glsl");
        }
        for (String path : paths) {
            if (workspace.hasFile(path)) {
                throw new UnsupportedShader("同包覆盖配套资源 " + path);
            }
        }
        Map<String, Object> metadata = workspace.readObject("pack.mcmeta", "93.0 item 着色器迁移");
        if (metadata == null || metadata.containsKey("filter")) {
            throw new UnsupportedShader("无法排除资源包过滤规则对配套资源的影响");
        }
    }

    // location 取自 26.3 的固定接口，不从用户声明顺序推断。
    private static String targetHeader() {
        StringBuilder out = new StringBuilder("#version 330\n#extension GL_ARB_separate_shader_objects : require\n\n");
        for (String name : IMPORTS) {
            out.append("#include <minecraft:").append(name).append(".glsl>\n");
        }
        out.append('\n');
        for (int i = 0; i < INPUTS.size(); i++) {
            if (i == 5) {
                out.append("#ifdef GLINT_SPECIAL\n");
            }
            declaration(out, i, "in", INPUTS.get(i));
            if (i == 5) {
                out.append("#endif\n");
            }
        }
        out.append("\n#ifndef OIT_ALPHA_ONLY\n").append(SAMPLERS).append('\n');
        declaration(out, 0, "out", OUTPUTS.get(0));
        declaration(out, 1, "out", OUTPUTS.get(1));
        out.append("#endif\n");
        declaration(out, 2, "out", OUTPUTS.get(2));
        out.append("#ifndef OIT_ALPHA_ONLY\n");
        declaration(out, 3, "out", OUTPUTS.get(3));
        declaration(out, 4, "out", OUTPUTS.get(4));
        out.append("#endif\n\n");
        declaration(out, 5, "out", OUTPUTS.get(5));
        out.append("#ifdef GLINT\n");
        declaration(out, 6, "out", OUTPUTS.get(6));
        return out.append("#endif\n").toString();
    }

    private static void declaration(StringBuilder out, int location, String direction, String declaration) {
        out.append("layout(location = ").append(location).append(") ").append(direction).append(' ')
                .append(declaration).append(";\n");
    }

    private static Set<String> words(String text) {
        return new HashSet<String>(Arrays.asList(text.split(" ")));
    }

    /** 源码经结构及依赖检查后只做区间修改，保留用户实际表达式和控制流。 */
    private static final class Stage {
        private final String source;
        private final List<Token> tokens = new ArrayList<Token>();
        private final StringBuilder output = new StringBuilder();
        private final Set<String> constants = new HashSet<String>();
        private final Set<String> functions = new HashSet<String>();
        private int cursor;
        private int copiedThrough;

        Stage(String source) throws UnsupportedShader {
            this.source = source;
            if (source.indexOf('\\') >= 0) {
                throw new UnsupportedShader("不支持 GLSL 续行");
            }
            Matcher lexer = LEXER.matcher(source);
            for (int offset = 0; offset < source.length();) {
                lexer.region(offset, source.length());
                if (!lexer.lookingAt() || tokens.size() >= MAX_TOKENS) {
                    throw new UnsupportedShader("无法在预算内识别 GLSL token");
                }
                if (lexer.group("skip") == null) {
                    String text = lexer.group();
                    if (lexer.group("directive") != null) {
                        int lineStart = source.lastIndexOf('\n', offset - 1) + 1;
                        if (!source.substring(lineStart, offset).trim().isEmpty()) {
                            throw new UnsupportedShader("存在行内预处理指令");
                        }
                        text = text.replaceFirst("//.*$", "").trim().replaceFirst("^#[ \t]*", "#")
                                .replaceAll("[ \t]+", " ");
                    }
                    tokens.add(new Token(text, offset, lexer.end(), lexer.group("number") != null));
                }
                offset = lexer.end();
            }
        }

        String migrate() throws UnsupportedShader {
            expect("#version 330", "需要 GLSL 330 版本声明");
            Set<String> imports = new HashSet<String>();
            for (String name : IMPORTS) {
                imports.add("#moj_import <minecraft:" + name + ".glsl>");
            }
            for (int i = 0; i < IMPORTS.size(); i++) {
                if (!imports.remove(next())) {
                    throw new UnsupportedShader("未支持的导入或预处理指令");
                }
            }
            for (int i = 0; i < INPUTS.size(); i++) {
                if (i != 5) {
                    expectTokens("in " + INPUTS.get(i) + " ;", "顶点输入接口与原版不符");
                }
            }
            expectTokens("uniform sampler2D Sampler1 ; uniform sampler2D Sampler2 ;", "采样器接口与原版不符");
            for (int i = 0; i < OUTPUTS.size() - 1; i++) {
                expectTokens("out " + OUTPUTS.get(i) + " ;", "顶点输出接口与原版不符");
            }
            replace(tokens.get(0).start, previous().end, targetHeader());
            while (!peek().equals("void")) {
                helper();
            }
            expectTokens("void main ( ) {", "需要唯一的标准 main 函数");
            expectTokens("gl_Position = ProjMat * ModelViewMat * vec4 ( Position , 1.0 ) ;", "顶点坐标计算偏离原版");
            guardVanilla("sphericalVertexDistance = fog_spherical_distance ( Position ) ;"
                    + " cylindricalVertexDistance = fog_cylindrical_distance ( Position ) ;", "雾坐标计算偏离原版");
            if (take("if")) {
                expect("(", "颜色分支条件不完整");
                expression(")", ITEM_VALUES, true, false);
                expectTokens(") {", "颜色分支需要显式代码块");
                colors();
                expectTokens("} else {", "颜色分支必须同时覆盖 if/else");
                colors();
                expect("}", "颜色分支结构不符");
            } else {
                colors();
            }
            guardVanilla("overlayColor = texelFetch ( Sampler1 , UV1 , 0 ) ;", "叠加层计算偏离原版");
            expectTokens("texCoord0 = UV0 ;", "纹理坐标计算偏离原版");
            int close = start();
            expect("}", "main 含额外语句或未结束");
            if (cursor != tokens.size()) {
                throw new UnsupportedShader("main 后存在无法核实的代码");
            }
            replace(close, close, "\n    #ifdef GLINT\n    #ifdef GLINT_SPECIAL\n"
                    + "    texCoordGlint = (TextureMat * vec4(UV3, 0.0, 1.0)).xy;\n    #else\n"
                    + "    texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;\n    #endif\n    #endif\n");
            return output.append(source, copiedThrough, source.length()).toString();
        }

        private void helper() throws UnsupportedShader {
            boolean constant = take("const");
            type();
            String name = newName();
            if (constant) {
                expect("=", "仅支持有初始化值的纯常量");
                expression(";", Collections.<String>emptySet(), false, false);
                expect(";", "常量不完整");
                constants.add(name);
                return;
            }
            expect("(", "仅支持纯常量和单 return 辅助函数");
            Set<String> parameters = new HashSet<String>();
            if (!peek().equals(")")) {
                do {
                    type();
                    String parameter = newName();
                    if (!parameters.add(parameter) || name.equals(parameter)) {
                        throw new UnsupportedShader("辅助函数参数名冲突");
                    }
                } while (take(","));
            }
            expectTokens(") { return", "辅助函数仅支持无副作用的单一返回表达式");
            expression(";", parameters, false, false);
            expectTokens("; }", "辅助函数存在无法核实的额外语句");
            functions.add(name);
        }

        private void type() throws UnsupportedShader {
            if (!TYPES.contains(next())) {
                throw new UnsupportedShader("仅支持已知的标量和向量类型");
            }
        }

        private String newName() throws UnsupportedShader {
            String name = next();
            if (!NAME.matcher(name).matches() || name.startsWith("gl_") || name.startsWith("GL_")
                    || name.startsWith("MINECRAFT_") || name.startsWith("minecraft_") || name.contains("__")
                    || RESERVED.contains(name) || TYPES.contains(name) || PURE.contains(name)
                    || ITEM_VALUES.contains(name) || constants.contains(name) || functions.contains(name)) {
                throw new UnsupportedShader("自定义符号与原版着色器接口冲突或无法核实");
            }
            return name;
        }

        private void colors() throws UnsupportedShader {
            assignment("vertexColor", false);
            assignment("lightMapColor", true);
        }

        private void assignment(String name, boolean lightMap) throws UnsupportedShader {
            int start = start();
            expectTokens(name + " =", "需要独立的顶点颜色和光照图赋值");
            expression(";", ITEM_VALUES, true, lightMap);
            expect(";", "颜色赋值不完整");
            if (lightMap) {
                guard(start);
            }
        }

        /** 仅验证无副作用的表达式形状与依赖；不重排运算符，类型仍由游戏编译器验证。 */
        private void expression(String end, Set<String> inputs, boolean item, boolean lightMap) throws UnsupportedShader {
            Expression expr = new Expression(inputs, item, lightMap);
            expr.read(0);
            if (!end.equals(peek())) {
                throw expr.unsupported();
            }
        }

        private final class Expression {
            private final Set<String> inputs;
            private final boolean item;
            private final boolean lightMap;

            Expression(Set<String> inputs, boolean item, boolean lightMap) {
                this.inputs = inputs;
                this.item = item;
                this.lightMap = lightMap;
            }

            void read(int depth) throws UnsupportedShader {
                if (depth > 32) {
                    throw unsupported();
                }
                atom(depth);
                while (BINARY.contains(peek())) {
                    next();
                    atom(depth);
                }
                if (take("?")) {
                    read(depth + 1);
                    expect(":", "条件表达式缺少 :");
                    read(depth + 1);
                }
            }

            private void atom(int depth) throws UnsupportedShader {
                while (take("+") || take("-") || take("!")) {
                    // 一元运算只读取原 token，不变换表达式。
                }
                if (take("(")) {
                    read(depth + 1);
                    expect(")", "表达式括号不完整");
                } else {
                    String text = next();
                    if (text.isEmpty()) {
                        throw unsupported();
                    }
                    if (take("(")) {
                        if (!(TYPES.contains(text) || PURE.contains(text) || functions.contains(text)
                                || (item && text.equals("minecraft_mix_light"))
                                || (lightMap && text.equals("sample_lightmap")))) {
                            throw unsupported();
                        }
                        if (!take(")")) {
                            do {
                                read(depth + 1);
                            } while (take(","));
                            expect(")", "函数调用括号不完整");
                        }
                    } else if (!(previous().number || inputs.contains(text) || constants.contains(text)
                            || text.equals("true") || text.equals("false") || (lightMap && text.equals("Sampler2")))) {
                        throw unsupported();
                    }
                }
                while (take(".")) {
                    if (!SWIZZLE.matcher(next()).matches()) {
                        throw unsupported();
                    }
                }
            }

            UnsupportedShader unsupported() {
                return new UnsupportedShader("颜色表达式依赖未知符号、输出或不受支持的语法");
            }
        }

        private void guardVanilla(String sequence, String reason) throws UnsupportedShader {
            int start = start();
            expectTokens(sequence, reason);
            guard(start);
        }

        private void guard(int start) {
            // 不让 OIT alpha-only 引用原版该变体未绑定的采样器及输出；普通分支保留原式。
            int lineStart = source.lastIndexOf('\n', start - 1) + 1;
            String indent = source.substring(lineStart, start);
            boolean standalone = indent.trim().isEmpty();
            int insertion = standalone ? lineStart : start;
            replace(insertion, insertion, (standalone ? indent : "\n    ") + "#ifndef OIT_ALPHA_ONLY\n"
                    + (standalone ? "" : "    "));
            int end = previous().end;
            replace(end, end, "\n" + (standalone ? indent : "    ") + "#endif\n");
        }

        private void replace(int start, int end, String replacement) {
            output.append(source, copiedThrough, start).append(replacement);
            copiedThrough = end;
        }

        private void expectTokens(String sequence, String reason) throws UnsupportedShader {
            for (String token : sequence.split(" ")) {
                expect(token, reason);
            }
        }

        private void expect(String text, String reason) throws UnsupportedShader {
            if (!take(text)) {
                throw new UnsupportedShader(reason);
            }
        }

        private boolean take(String text) {
            if (!peek().equals(text)) {
                return false;
            }
            cursor++;
            return true;
        }

        private String peek() {
            return cursor < tokens.size() ? tokens.get(cursor).text : "";
        }

        private String next() {
            return cursor < tokens.size() ? tokens.get(cursor++).text : "";
        }

        private int start() {
            return cursor < tokens.size() ? tokens.get(cursor).start : source.length();
        }

        private Token previous() {
            return tokens.get(cursor - 1);
        }
    }

    private static final class Token {
        private final String text;
        private final int start;
        private final int end;
        private final boolean number;

        Token(String text, int start, int end, boolean number) {
            this.text = text;
            this.start = start;
            this.end = end;
            this.number = number;
        }
    }

    private static final class UnsupportedShader extends Exception {
        UnsupportedShader(String message) {
            super(message);
        }
    }
}
```

---

## 四、归档全量测试用例（`LegacyItemShaderUpgradeTest.java`）

```java
package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class LegacyItemShaderUpgradeTest {
    private static final String ITEM = "assets/minecraft/shaders/core/item.vsh";
    private static final String SOURCE = String.join("\n",
            "#version 330",
            "#moj_import <minecraft:light.glsl>",
            "#moj_import <minecraft:fog.glsl>",
            "#moj_import <minecraft:dynamictransforms.glsl>",
            "#moj_import <minecraft:projection.glsl>",
            "#moj_import <minecraft:sample_lightmap.glsl>",
            "in vec3 Position;", "in vec4 Color;", "in vec2 UV0;", "in ivec2 UV1;", "in ivec2 UV2;",
            "in vec3 Normal;", "uniform sampler2D Sampler1;", "uniform sampler2D Sampler2;",
            "out float sphericalVertexDistance;", "out float cylindricalVertexDistance;", "out vec4 vertexColor;",
            "out vec4 lightMapColor;", "out vec4 overlayColor;", "out vec2 texCoord0;",
            "const vec3 MARKER = vec3(254.0, 253.0, 252.0) / 255.0;",
            "bool is_unlit(vec4 color) { return all(lessThanEqual(abs(color.rgb - MARKER), vec3(0.5 / 255.0))); }",
            "void main() {", "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
            "    sphericalVertexDistance = fog_spherical_distance(Position);",
            "    cylindricalVertexDistance = fog_cylindrical_distance(Position);",
            "    if (is_unlit(Color)) {", "        vertexColor = vec4(1.0, 1.0, 1.0, Color.a);",
            "        lightMapColor = vec4(1.0);", "    } else {",
            "        vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);",
            "        lightMapColor = sample_lightmap(Sampler2, UV2);", "    }",
            "    overlayColor = texelFetch(Sampler1, UV1, 0);", "    texCoord0 = UV0;", "}", "");

    @TempDir
    Path temp;

    @Test
    void migratesKnownLegacyInterfaceAndPreservesUserLogic() throws IOException {
        workspace(SOURCE);

        List<String> warnings = upgrade();

        String result = Files.readString(temp.resolve(ITEM));
        assertThat(result).contains("#include <minecraft:light.glsl>")
                .contains("layout(location = 0) in vec3 Position;")
                .contains("layout(location = 6) in vec3 Normal;")
                .contains("layout(location = 2) out vec4 vertexColor;")
                .contains("#ifndef OIT_ALPHA_ONLY\nlayout(location = 3) out vec4 lightMapColor;")
                .contains("#ifdef GLINT_SPECIAL\nlayout(location = 5) in vec2 UV3;")
                .contains("layout(location = 6) out vec2 texCoordGlint;")
                .contains("texCoordGlint = (TextureMat * vec4(UV3, 0.0, 1.0)).xy;")
                .contains("if (is_unlit(Color))")
                .contains("vertexColor = vec4(1.0, 1.0, 1.0, Color.a);")
                .contains("lightMapColor = sample_lightmap(Sampler2, UV2);")
                .doesNotContain("#moj_import");
        assertThat(warnings).noneMatch(warning -> warning.contains("着色器") || warning.contains("item.vsh"));
    }

    @Test
    void migratesDifferentUserLogicWithoutMatchingTheObservedColorMarker() throws IOException {
        String source = SOURCE
                .replace("const vec3 MARKER = vec3(254.0, 253.0, 252.0) / 255.0;\n", "")
                .replace("bool is_unlit(vec4 color) { return all(lessThanEqual(abs(color.rgb - MARKER), vec3(0.5 / 255.0))); }\n", "")
                .replace("if (is_unlit(Color))", "if (Color.a < 0.5)")
                .replace("vertexColor = vec4(1.0, 1.0, 1.0, Color.a);", "vertexColor = Color;")
                .replace("lightMapColor = vec4(1.0);", "lightMapColor = vec4(0.5);")
                .replace("vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);",
                        "vertexColor = Color;");
        workspace(source);

        List<String> warnings = upgrade();

        String result = Files.readString(temp.resolve(ITEM));
        assertThat(result).contains("if (Color.a < 0.5)")
                .contains("vertexColor = Color;")
                .contains("lightMapColor = vec4(0.5);")
                .doesNotContain("254.0, 253.0, 252.0");
        assertThat(warnings).noneMatch(warning -> warning.contains("未自动迁移"));
    }

    @Test
    void leavesStagesBeforeTheVerifiedInterfaceEraUnchanged() throws IOException {
        workspace(SOURCE, 85);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(warnings).anyMatch(warning -> warning.contains(ITEM) && warning.contains("#moj_import"));
    }

    @Test
    void doesNotApplyTheNinetySevenOneInterfaceToAnIntermediateTarget() throws IOException {
        workspace(SOURCE);

        List<String> warnings = ResourcePackUpgrader.upgrade(
                temp, PackInput.inspect(temp, false), PackFormat.of(93, 0), false);

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(warnings).anyMatch(warning -> warning.contains(ITEM) && warning.contains("#moj_import"));
    }

    @Test
    void refusesWhenTheActiveOverlaySuppliesAMatchingIncludeOverride() throws IOException {
        UpgradeWorkspace workspace = workspace(SOURCE);
        String include = "assets/minecraft/shaders/include/light.glsl";
        workspace.writeText("live/" + include, "// pack-specific include\n");
        workspace.writeText("pack.mcmeta", "{\"pack\":{\"min_format\":[88,0],\"max_format\":[88,0],\"description\":\"test\"},"
                + "\"overlays\":{\"entries\":[{\"directory\":\"live\",\"min_format\":[88,0],\"max_format\":[88,0]}]}}");

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(Files.readString(temp.resolve(include))).isEqualTo("// pack-specific include\n");
        assertThat(warnings).anyMatch(warning -> warning.contains("未自动迁移") && warning.contains(include));
    }

    @Test
    void retainsShaderWithUnmappedImportByteForByte() throws IOException {
        String source = SOURCE.replace("#moj_import <minecraft:light.glsl>", "#moj_import <custom:light.glsl>");
        workspace(source);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(source);
        assertThat(warnings).anyMatch(warning -> warning.contains("未支持的导入"));
    }

    @Test
    void retainsShaderWithCustomStageInterfaceByteForByte() throws IOException {
        String source = SOURCE.replace("in vec3 Position;", "in vec4 Position;");
        workspace(source);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(source);
        assertThat(warnings).anyMatch(warning -> warning.contains("接口"));
    }

    @Test
    void retainsVertexShaderWhenPackAlsoOverridesFragmentStage() throws IOException {
        UpgradeWorkspace workspace = workspace(SOURCE);
        workspace.writeText("assets/minecraft/shaders/core/item.fsh", "#version 330\n");

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(warnings).anyMatch(warning -> warning.contains("item.fsh"));
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(97, 1), false);
    }

    private UpgradeWorkspace workspace(String source) throws IOException {
        return workspace(source, 88);
    }

    private UpgradeWorkspace workspace(String source, int format) throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        workspace.writeText("pack.mcmeta", "{\"pack\":{\"min_format\":" + format
                + ",\"max_format\":[" + format + ",0],\"description\":\"test\"}}");
        workspace.writeText(ITEM, source);
        return workspace;
    }
}
```
