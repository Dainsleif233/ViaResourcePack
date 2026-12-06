package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 85.0 的两处着色器接口变化。item 程序的顶点/片元跨阶段接口被拆开：光照贴图与 overlay
 * 不再折进 vertexColor，而是新增 lightMapColor / overlayColor 与 Sampler1；只换一侧的包会
 * 链接失败（item 属 required pipeline，重载直接失败）或丢掉光照。同一节点深度缓冲改为反向
 * Z，transparency 后处理链的图层排序比较随之翻转。
 */
final class Shader85Upgrades {
    private static final int FORMAT = 85;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String POST = UpgradeWorkspace.VANILLA + "shaders/post/";
    private static final String ITEM_VSH = CORE + "item.vsh";
    private static final String ITEM_FSH = CORE + "item.fsh";
    private static final String TRANSPARENCY_FSH = POST + "transparency.fsh";
    private static final String CONTEXT = "Format 85 shader";

    /** 84 的顶点光照写法：光照贴图被乘进 vertexColor。 */
    private static final Pattern LIT_VERTEX_COLOR = Pattern.compile(
            "vertexColor\\s*=\\s*(minecraft_mix_light\\([^;]*?\\))\\s*\\*\\s*sample_lightmap\\(Sampler2,\\s*UV2\\);");

    private static final String VERTEX_COLOR_OUT = "out vec4 vertexColor;";
    private static final String LIGHTMAP_OUT = "out vec4 lightMapColor;";
    private static final String OVERLAY_OUT = "out vec4 overlayColor;";
    private static final String SAMPLER2_UNIFORM = "uniform sampler2D Sampler2;";
    private static final String SAMPLER1_UNIFORM = "uniform sampler2D Sampler1;";
    private static final String UV1_IN = "in ivec2 UV1;";
    private static final String VERTEX_COLOR_IN = "in vec4 vertexColor;";
    private static final String LIGHTMAP_IN = "in vec4 lightMapColor;";
    private static final String OVERLAY_IN = "in vec4 overlayColor;";

    private static final String FRAGMENT_ANCHOR = "color *= vertexColor * ColorModulator;";
    private static final String FRAGMENT_INSERT =
            "\n    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);\n    color *= lightMapColor;";

    private static final String OLD_SORT = "depth_layers[jj] > depth_layers[ii]";
    private static final String NEW_SORT = "depth_layers[jj] < depth_layers[ii]";

    private Shader85Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateItemPair(workspace);
        flipTransparencySort(workspace);
    }

    /**
     * 只处理不一致的一对：一侧仍是旧接口、另一侧（含原版文件）已是新接口。
     * 两侧都是旧接口时程序自洽（只是没有 overlay 与分离光照），保持作者原样。
     */
    private static void migrateItemPair(UpgradeWorkspace workspace) throws IOException {
        String vsh = workspace.hasFile(ITEM_VSH) ? workspace.readText(ITEM_VSH, CONTEXT) : null;
        String fsh = workspace.hasFile(ITEM_FSH) ? workspace.readText(ITEM_FSH, CONTEXT) : null;
        boolean vertexIsNew = vsh == null || isNewVertexInterface(vsh);
        boolean fragmentIsNew = fsh == null || isNewFragmentInterface(fsh);

        if (vsh != null && !vertexIsNew && fragmentIsNew) {
            String migrated = migrateVertexInterface(vsh);
            if (migrated != null) {
                workspace.writeText(ITEM_VSH, migrated);
            } else {
                workspace.deleteFile(ITEM_VSH);
                workspace.warnFormat(FORMAT, ITEM_VSH, "the vertex stage still writes the pre-85 interface while the fragment stage reads "
                        + "lightMapColor/overlayColor, so the program cannot link and the required item pipeline would fail the reload; "
                        + "removed the stage so the vanilla pair applies");
            }
        } else if (fsh != null && vertexIsNew && !fragmentIsNew) {
            String migrated = migrateFragmentInterface(fsh);
            if (migrated != null) {
                workspace.writeText(ITEM_FSH, migrated);
            } else {
                workspace.deleteFile(ITEM_FSH);
                workspace.warnFormat(FORMAT, ITEM_FSH, "the fragment stage still reads the pre-85 interface and could not be "
                        + "adapted (the expected statements are missing); removed it so the vanilla item pair applies with correct "
                        + "lightmap and overlay");
            }
        }
    }

    private static boolean isNewVertexInterface(String source) {
        return source.contains(LIGHTMAP_OUT) && source.contains(OVERLAY_OUT);
    }

    private static boolean isNewFragmentInterface(String source) {
        return source.contains(LIGHTMAP_IN) && source.contains(OVERLAY_IN);
    }

    /**
     * 把 84 的 {@code vertexColor = mix_light(...) * sample_lightmap(...)} 拆成 85 的三行。
     * 结构不匹配时返回 null，由调用方删除该阶段。
     */
    private static String migrateVertexInterface(String source) {
        if (!source.contains(VERTEX_COLOR_OUT) || source.contains(LIGHTMAP_OUT)) {
            return null;
        }
        boolean overlay = source.contains(UV1_IN);
        if (overlay && !source.contains(SAMPLER2_UNIFORM)) {
            return null;
        }
        Matcher matcher = LIT_VERTEX_COLOR.matcher(source);
        if (!matcher.find()) {
            return null;
        }
        String overlayLine = overlay ? "overlayColor = texelFetch(Sampler1, UV1, 0);" : "overlayColor = vec4(1.0);";
        String replacement = "vertexColor = " + matcher.group(1) + ";\n    "
                + "lightMapColor = sample_lightmap(Sampler2, UV2);\n    " + overlayLine;
        String migrated = source.substring(0, matcher.start()) + replacement + source.substring(matcher.end());
        migrated = migrated.replace(VERTEX_COLOR_OUT, VERTEX_COLOR_OUT + "\n" + LIGHTMAP_OUT + "\n" + OVERLAY_OUT);
        if (overlay) {
            migrated = migrated.replace(SAMPLER2_UNIFORM, SAMPLER1_UNIFORM + "\n" + SAMPLER2_UNIFORM);
        }
        if (!migrated.contains(LIGHTMAP_OUT) || !migrated.contains(OVERLAY_OUT)) {
            return null;
        }
        return migrated;
    }

    /**
     * 把 84 片元的颜色链补齐：overlay 混合与光照贴图乘法。锚点不匹配时返回 null，由调用方告警保留。
     */
    private static String migrateFragmentInterface(String source) {
        if (!source.contains(VERTEX_COLOR_IN) || source.contains(LIGHTMAP_IN)) {
            return null;
        }
        int anchor = source.indexOf(FRAGMENT_ANCHOR);
        if (anchor < 0) {
            return null;
        }
        int end = anchor + FRAGMENT_ANCHOR.length();
        String migrated = source.substring(0, end) + FRAGMENT_INSERT + source.substring(end);
        migrated = migrated.replace(VERTEX_COLOR_IN, VERTEX_COLOR_IN + "\n" + LIGHTMAP_IN + "\n" + OVERLAY_IN);
        if (!migrated.contains(LIGHTMAP_IN) || !migrated.contains(OVERLAY_IN)) {
            return null;
        }
        return migrated;
    }

    /** 反向 Z 后「更远」的深度值更小，旧的升序比较必须翻转。 */
    private static void flipTransparencySort(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(TRANSPARENCY_FSH)) {
            return;
        }
        String source = workspace.readText(TRANSPARENCY_FSH, CONTEXT);
        if (source == null || !source.contains(OLD_SORT)) {
            return;
        }
        workspace.writeText(TRANSPARENCY_FSH, source.replace(OLD_SORT, NEW_SORT));
    }
}
