package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradeWorkspace;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 93.0 起所有渲染后端都用 ShaderC 编译 GLSL：包含指令从 #moj_import 改为 #include，
 * 且输入输出必须在源码中声明位置。旧包里的着色器按原版 93.0 的接口补全位置；
 * #include 改名、include 中的 #version、内建变量与宏改名是语义等价的纯语法变化，
 * 因此对所有命名空间执行，而位置只对 assets/minecraft 的原版阶段补全。
 */
final class Shader93Upgrades {
    private static final String MINECRAFT_STAGES = "assets/minecraft/shaders/";
    private static final String EXTENSION = "#extension GL_ARB_separate_shader_objects : require";
    private static final int SCAN_FILES = 512;
    private static final long SCAN_BYTES = 32L * 1024 * 1024;
    private static final int UNKNOWN_LOCATION = 8;
    private static final Pattern IMPORT = Pattern.compile("^(\\s*)#\\s*moj_import(\\s+.*)$");
    private static final Pattern VERSION = Pattern.compile("^\\s*#\\s*version\\b");
    private static final Pattern DECLARATION = Pattern.compile(
            "^(\\s*)(?:(layout\\s*\\(([^)]*)\\))\\s*)?"
                    + "((?:(?:flat|smooth|noperspective|centroid|sample|invariant)\\s+)*)"
                    + "(in|out)\\s+(\\w+)\\s+(\\w+)\\s*(?:\\[[^\\]]*\\])?\\s*;\\s*$");
    private static final Pattern LOCATION = Pattern.compile("location\\s*=\\s*(\\d+)");

    /** 原版 93.0 每个阶段的接口：路径|in:名字=位置,...|out:名字=位置,...。 */
    private static final String[] VANILLA_INTERFACES = {
            "core/animate_sprite.vsh|out:fAnimationProgress=0,texCoord0=1",
            "core/animate_sprite_blit.fsh|in:texCoord0=1|out:fragColor=0",
            "core/animate_sprite_interpolate.fsh|in:fAnimationProgress=0,texCoord0=1|out:fragColor=0",
            "core/blit_screen.fsh|in:texCoord=0|out:fragColor=0",
            "core/block.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/block.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/clouds.fsh|in:vertexDistance=0,vertexColor=1|out:fragColor=0",
            "core/clouds.vsh|out:vertexDistance=0,vertexColor=1",
            "core/debug_point.vsh|in:Position=0,Color=1,LineWidth=2|out:vertexColor=0",
            "core/entity.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexPerFaceColorBack=2,vertexPerFaceColorFront=3,vertexColor=2,lightMapColor=4,overlayColor=5,texCoord0=6,texCoordGlint=7|out:fragColor=0",
            "core/entity.vsh|in:Position=0,Color=1,UV0=2,UV1=3,UV2=4,Normal=5|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexPerFaceColorBack=2,vertexPerFaceColorFront=3,vertexColor=2,lightMapColor=4,overlayColor=5,texCoord0=6,texCoordGlint=7",
            "core/glint.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2|out:fragColor=0",
            "core/glint.vsh|in:Position=0,UV0=1|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2",
            "core/gui.fsh|in:vertexColor=0|out:fragColor=0",
            "core/gui.vsh|in:Position=0,Color=1|out:vertexColor=0",
            "core/integrate_depth.fsh|in:texCoord=0",
            "core/item.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,lightMapColor=3,overlayColor=4,texCoord0=5,texCoordGlint=6|out:fragColor=0",
            "core/item.vsh|in:Position=0,Color=1,UV0=2,UV1=3,UV2=4,UV3=5,Normal=6|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,lightMapColor=3,overlayColor=4,texCoord0=5,texCoordGlint=6",
            "core/lightmap.fsh|in:texCoord=0|out:fragColor=0",
            "core/oit_composite.fsh|in:texCoord=0|out:fragColor=0",
            "core/oit_depth_bounds_cull.fsh|in:texCoord=0|out:fragColor=0",
            "core/panorama.fsh|in:texCoord0=0|out:fragColor=0",
            "core/panorama.vsh|in:Position=0|out:texCoord0=0",
            "core/particle.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2,vertexColor=3|out:fragColor=0",
            "core/particle.vsh|in:Position=0,UV0=1,Color=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2,vertexColor=3",
            "core/position.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1|out:fragColor=0",
            "core/position.vsh|in:Position=0|out:sphericalVertexDistance=0,cylindricalVertexDistance=1",
            "core/position_color.fsh|in:vertexColor=0|out:fragColor=0",
            "core/position_color.vsh|in:Position=0,Color=1|out:vertexColor=0",
            "core/position_tex.fsh|in:texCoord0=0|out:fragColor=0",
            "core/position_tex.vsh|in:Position=0,UV0=1|out:texCoord0=0",
            "core/position_tex_color.fsh|in:texCoord0=0,vertexColor=1|out:fragColor=0",
            "core/position_tex_color.vsh|in:Position=0,UV0=1,Color=2|out:texCoord0=0,vertexColor=1",
            "core/rendertype_beacon_beam.fsh|in:vertexColor=0,texCoord0=1|out:fragColor=0",
            "core/rendertype_beacon_beam.vsh|in:Position=0,Color=1,UV0=2|out:vertexColor=0,texCoord0=1",
            "core/rendertype_crumbling.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/rendertype_crumbling.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/rendertype_end_portal.fsh|in:texProj0=0,sphericalVertexDistance=1,cylindricalVertexDistance=2|out:fragColor=0",
            "core/rendertype_end_portal.vsh|in:Position=0|out:texProj0=0,sphericalVertexDistance=1,cylindricalVertexDistance=2",
            "core/rendertype_entity_shadow.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/rendertype_entity_shadow.vsh|in:Position=0,Color=1,UV0=2|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/rendertype_leash.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/rendertype_leash.vsh|in:Position=0,Color=1,UV2=2|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/rendertype_lightning.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/rendertype_lightning.vsh|in:Position=0,Color=1|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/rendertype_lines.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/rendertype_lines.vsh|in:Position=0,Color=1,Normal=2,LineWidth=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/rendertype_outline.fsh|in:vertexColor=0,texCoord0=1|out:fragColor=0",
            "core/rendertype_outline.vsh|in:Position=0,Color=1,UV0=2|out:vertexColor=0,texCoord0=1",
            "core/rendertype_water_mask.fsh|out:fragColor=0",
            "core/rendertype_water_mask.vsh|in:Position=0",
            "core/screenquad.vsh|out:texCoord=0",
            "core/sky.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1|out:fragColor=0",
            "core/sky.vsh|in:Position=0|out:sphericalVertexDistance=0,cylindricalVertexDistance=1",
            "core/stars.fsh|out:fragColor=0",
            "core/stars.vsh|in:Position=0",
            "core/terrain.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/terrain.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/text.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/text.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/text_background.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/text_background.vsh|in:Position=0,Color=1,UV2=2|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/world_border.fsh|in:texCoord0=0|out:fragColor=0",
            "core/world_border.vsh|in:Position=0,UV0=1|out:texCoord0=0",
            "post/bits.fsh|in:texCoord=0",
            "post/blit.fsh|in:texCoord=0|out:fragColor=0",
            "post/box_blur.fsh|in:texCoord=0|out:fragColor=0",
            "post/color_convolve.fsh|in:texCoord=0|out:fragColor=0",
            "post/entity_outline_box_blur.fsh|in:texCoord=0|out:fragColor=0",
            "post/entity_sobel.fsh|in:texCoord=0|out:fragColor=0",
            "post/invert.fsh|in:texCoord=0|out:fragColor=0",
            "post/rotscale.vsh|out:texCoord=0,scaledCoord=1",
            "post/spiderclip.fsh|in:texCoord=0,scaledCoord=2|out:fragColor=0",
    };

    private static final Map<String, Interface> INTERFACES = parseInterfaces();

    private Shader93Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        int remainingFiles = SCAN_FILES;
        long remainingBytes = SCAN_BYTES;
        boolean limited = false;
        for (String file : workspace.files()) {
            if (!file.startsWith("assets/")) {
                continue;
            }
            int slash = file.indexOf('/', "assets/".length());
            if (slash < 0 || !file.startsWith("/shaders/", slash)) {
                continue;
            }
            if (!file.endsWith(".vsh") && !file.endsWith(".fsh") && !file.endsWith(".glsl")) {
                continue;
            }
            long bytes = remainingFiles > 0 ? Files.size(workspace.path(file)) : Long.MAX_VALUE;
            if (remainingFiles == 0 || bytes > remainingBytes) {
                limited = true;
                continue;
            }
            remainingFiles--;
            remainingBytes -= bytes;
            migrate(workspace, file);
        }
        if (limited) {
            workspace.warn("Format 93: shader scan budget exceeded; some shaders were not migrated.");
        }
    }

    private static void migrate(UpgradeWorkspace workspace, String file) throws IOException {
        String source = workspace.readText(file, "Format 93 shader");
        if (source == null) {
            return;
        }
        boolean include = file.endsWith(".glsl");
        boolean minecraft = file.startsWith(MINECRAFT_STAGES);
        Interface iface = !include && minecraft ? INTERFACES.get(file.substring(MINECRAFT_STAGES.length())) : null;
        boolean crlf = source.indexOf('\r') >= 0;
        String text = crlf ? source.replace("\r\n", "\n") : source;
        boolean changed = false;
        List<String> lines = new ArrayList<String>();
        for (String line : text.split("\n", -1)) {
            if (include && VERSION.matcher(line).find()) {
                changed = true;
                continue;
            }
            Matcher importer = IMPORT.matcher(line);
            if (importer.matches()) {
                line = importer.group(1) + "#include" + importer.group(2);
                changed = true;
            }
            String replaced = line.replaceAll("\\bgl_VertexID\\b", "gl_VertexIndex")
                    .replaceAll("\\bB3D_DEPTH_IS_ZERO_TO_ONE\\b", "RENDERPEARL_DEPTH_IS_ZERO_TO_ONE");
            if (!replaced.equals(line)) {
                line = replaced;
                changed = true;
            }
            lines.add(line);
        }
        if (iface != null) {
            changed |= completeInterface(workspace, file, lines, iface);
        } else if (!include && minecraft) {
            warnCustomStage(workspace, file, lines);
        }
        if (changed) {
            String migrated = join(lines);
            workspace.writeText(file, crlf ? migrated.replace("\n", "\r\n") : migrated);
        }
    }

    /** 按原版接口补全缺失的 layout(location)，并补上 varying 需要的扩展声明。 */
    private static boolean completeInterface(UpgradeWorkspace workspace, String file, List<String> lines, Interface iface) {
        String[] visible = mask(lines);
        int version = -1;
        boolean extension = false;
        boolean declarations = false;
        for (int i = 0; i < visible.length; i++) {
            if (version < 0 && VERSION.matcher(visible[i]).find()) {
                version = i;
            }
            if (visible[i].contains("GL_ARB_separate_shader_objects")) {
                extension = true;
            }
            if (DECLARATION.matcher(visible[i]).matches()) {
                declarations = true;
            }
        }
        if (!declarations) {
            return false;
        }
        if (version < 0) {
            workspace.warn("Format 93 [" + file + "] stage has no #version directive; explicit locations were not added.");
            return false;
        }
        boolean changed = false;
        Map<String, Integer> unknown = new HashMap<String, Integer>();
        int next = UNKNOWN_LOCATION;
        for (int i = 0; i < visible.length; i++) {
            Matcher declaration = DECLARATION.matcher(visible[i]);
            if (!declaration.matches()) {
                continue;
            }
            String layout = declaration.group(2);
            if (layout != null && LOCATION.matcher(layout).find()) {
                continue;
            }
            String qualifier = declaration.group(5);
            String name = declaration.group(7);
            Integer location = iface.location(qualifier, name);
            if (location == null) {
                String key = qualifier + ":" + name;
                location = unknown.get(key);
                if (location == null) {
                    location = Integer.valueOf(next);
                    next++;
                    unknown.put(key, location);
                }
            }
            String line = lines.get(i);
            if (layout == null) {
                int at = declaration.group(1).length();
                line = line.substring(0, at) + "layout(location = " + location + ") " + line.substring(at);
            } else {
                int at = declaration.start(2) + layout.indexOf('(') + 1;
                line = line.substring(0, at) + "location = " + location + ", " + line.substring(at);
            }
            lines.set(i, line);
            changed = true;
        }
        if (!unknown.isEmpty()) {
            workspace.warn("Format 93 [" + file + "] " + unknown.size()
                    + " custom shader declaration(s) were given locations after the vanilla interface; "
                    + "verify they match the paired stage.");
        }
        if (!extension) {
            lines.add(version + 1, EXTENSION);
            changed = true;
        }
        return changed;
    }

    /** 自定义阶段没有原版接口可对照：只报告无法推导位置，不改动作者的内容。 */
    private static void warnCustomStage(UpgradeWorkspace workspace, String file, List<String> lines) {
        String[] visible = mask(lines);
        for (String line : visible) {
            Matcher declaration = DECLARATION.matcher(line);
            if (declaration.matches()
                    && (declaration.group(2) == null || !LOCATION.matcher(declaration.group(2)).find())) {
                workspace.warn("Format 93 [" + file + "] custom shader stage is not part of the vanilla interface; "
                        + "ShaderC requires explicit locations, which could not be derived without guessing.");
                return;
            }
        }
    }

    /** 注释替换为空格（长度不变），避免把注释里的 in/out 当成声明。 */
    private static String[] mask(List<String> lines) {
        String[] masked = new String[lines.size()];
        boolean block = false;
        for (int i = 0; i < lines.size(); i++) {
            char[] visible = lines.get(i).toCharArray();
            boolean quoted = false;
            for (int j = 0; j < visible.length; j++) {
                char c = visible[j];
                char next = j + 1 < visible.length ? visible[j + 1] : 0;
                if (block) {
                    visible[j] = ' ';
                    if (c == '*' && next == '/') {
                        visible[++j] = ' ';
                        block = false;
                    }
                } else if (quoted && c == '\\' && next != 0) {
                    j++;
                } else if (c == '"') {
                    quoted = !quoted;
                } else if (!quoted && c == '/' && next == '*') {
                    visible[j] = ' ';
                    visible[++j] = ' ';
                    block = true;
                } else if (!quoted && c == '/' && next == '/') {
                    Arrays.fill(visible, j, visible.length, ' ');
                    break;
                }
            }
            masked[i] = new String(visible);
        }
        return masked;
    }

    private static String join(List<String> lines) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                text.append('\n');
            }
            text.append(lines.get(i));
        }
        return text.toString();
    }

    private static Map<String, Interface> parseInterfaces() {
        Map<String, Interface> interfaces = new HashMap<String, Interface>();
        for (String entry : VANILLA_INTERFACES) {
            String[] parts = entry.split("\\|");
            Interface iface = new Interface();
            for (int i = 1; i < parts.length; i++) {
                int colon = parts[i].indexOf(':');
                Map<String, Integer> target = iface.channel(parts[i].substring(0, colon));
                for (String declaration : parts[i].substring(colon + 1).split(",")) {
                    int equals = declaration.indexOf('=');
                    target.put(declaration.substring(0, equals), Integer.valueOf(declaration.substring(equals + 1)));
                }
            }
            interfaces.put(parts[0], iface);
        }
        return interfaces;
    }

    private static final class Interface {
        private final Map<String, Integer> inputs = new LinkedHashMap<String, Integer>();
        private final Map<String, Integer> outputs = new LinkedHashMap<String, Integer>();

        private Map<String, Integer> channel(String qualifier) {
            return "in".equals(qualifier) ? inputs : outputs;
        }

        private Integer location(String qualifier, String name) {
            return channel(qualifier).get(name);
        }
    }
}
