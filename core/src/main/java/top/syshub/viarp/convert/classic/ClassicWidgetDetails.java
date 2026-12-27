package top.syshub.viarp.convert.classic;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;

import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.WritableRaster;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** 补拆原版 GUI 小部件；不为原版旧渲染中没有纹理的部件合成图像。 */
final class ClassicWidgetDetails {

    private static final String GUI = "assets/minecraft/textures/gui/";
    private static final String REALMS_GUI = "assets/realms/textures/gui/realms/";
    private static final String WIDGET = GUI + "sprites/widget/";
    private static final String TAB_BORDER = "{\"left\":2,\"top\":2,\"right\":2,\"bottom\":0}";
    private static final String COMPACT_HANDLE_BORDER = "{\"left\":2,\"top\":2,\"right\":2,\"bottom\":3}";

    // 旧 UV、首个独立 ID 和官方 PNG 像素对照见 docs/research/classic-widget-details.md。
    private static final Sheet[] SHEETS = {
        new Sheet(GUI + "widgets.png", 256, 256,
                new Sprite("locked_button", 0, 146, 20, 20),
                new Sprite("locked_button_highlighted", 0, 166, 20, 20),
                new Sprite("locked_button_disabled", 0, 186, 20, 20),
                new Sprite("unlocked_button", 20, 146, 20, 20),
                new Sprite("unlocked_button_highlighted", 20, 166, 20, 20),
                new Sprite("unlocked_button_disabled", 20, 186, 20, 20)),
        new Sheet(GUI + "checkbox.png", 64, 64,
                new Sprite("checkbox", 0, 0, 20, 20),
                new Sprite("checkbox_highlighted", 20, 0, 20, 20),
                new Sprite("checkbox_selected", 0, 20, 20, 20),
                new Sprite("checkbox_selected_highlighted", 20, 20, 20, 20)),
        new Sheet(GUI + "tab_button.png", 256, 256,
                new Sprite("tab_selected", 0, 0, 130, 24, TAB_BORDER),
                new Sprite("tab_selected_highlighted", 0, 24, 130, 24, TAB_BORDER),
                new Sprite("tab", 0, 48, 130, 24, TAB_BORDER),
                new Sprite("tab_highlighted", 0, 72, 130, 24, TAB_BORDER)),
        new Sheet(GUI + "book.png", 256, 256,
                new Sprite("page_forward", 0, 192, 23, 13),
                new Sprite("page_forward_highlighted", 23, 192, 23, 13),
                new Sprite("page_backward", 0, 205, 23, 13),
                new Sprite("page_backward_highlighted", 23, 205, 23, 13)),
        new Sheet(REALMS_GUI + "cross_icon.png", 14, 28,
                new Sprite("cross_button", 0, 0, 14, 14),
                new Sprite("cross_button_highlighted", 0, 14, 14, 14)),
        new Sheet(REALMS_GUI + "slot_frame.png", 80, 80,
                new Sprite("slot_frame", 0, 0, 80, 80)),
        new Sheet(GUI + "slider.png", 256, 256,
                new Sprite("slider", 0, 0, 200, 20, "1"),
                new Sprite("slider_highlighted", 0, 20, 200, 20, "1"),
                new Sprite("slider_handle", 0, 40, 200, 20, "3"),
                new Sprite("slider_handle_highlighted", 0, 60, 200, 20, "3"))
    };

    private ClassicWidgetDetails() {
    }

    /**
     * 提取格式 16 经典控件精灵（滑杆手柄为 16 规范的 200x20 宽版）；后续格式 17 由 compactSliderHandles 升级为 8x20。
     * 返回本次已保证全部产出精灵存在的源大图路径，调用方据此删除零引用旧图。
     */
    static Set<String> apply(UpgradeWorkspace workspace) throws IOException {
        boolean present = false;
        for (Sheet sheet : SHEETS) {
            if (workspace.hasFile(sheet.path)) {
                present = true;
                break;
            }
        }
        Set<String> ensured = new HashSet<String>();
        if (!present) {
            return ensured;
        }
        Set<String> files = new HashSet<String>(workspace.files());
        Set<String> occupied = new HashSet<String>();
        Set<String> ambiguous = new HashSet<String>();
        for (String file : files) {
            String folded = UpgradeWorkspace.fold(file);
            if (!occupied.add(folded)) {
                ambiguous.add(folded);
            }
        }
        for (Sheet sheet : SHEETS) {
            if (writeMissingSprites(workspace, files, occupied, ambiguous, sheet)) {
                ensured.add(sheet.path);
            }
        }
        return ensured;
    }

    /**
     * 将格式 16 原版宽版滑杆手柄（200x20 及其等比缩放）升级为 17 规范的 8x20 紧凑九宫格手柄。
     * 仅处理原版命名空间：1.20.3 滑杆渲染只读取 minecraft:widget/slider_handle；
     * 自定义命名空间的手柄贴图归属其自定义界面，不随原版规范演进。
     */
    static void compactSliderHandles(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        for (String file : files) {
            if (isSliderHandle(file)) {
                compactHandle(workspace, file);
            }
        }
    }

    private static boolean isSliderHandle(String file) {
        return file.equals(WIDGET + "slider_handle.png")
                || file.equals(WIDGET + "slider_handle_highlighted.png");
    }

    private static void compactHandle(UpgradeWorkspace workspace, String file) throws IOException {
        Path path = workspace.path(file);
        UpgradePng.Png info;
        try {
            info = UpgradePng.dimensions(path);
        } catch (IOException ex) {
            workspace.warnFormatFile(17, file, "Cannot read slider handle image (" + ex.getMessage() + "); retaining image");
            return;
        }
        int width = info.width;
        int height = info.height;
        if (width % 200 != 0 || height != width / 200 * 20) {
            return;
        }
        BufferedImage image;
        try {
            image = UpgradePng.scaledSheet(path, 200, 20);
        } catch (IOException ex) {
            workspace.warnFormatFile(17, file, "Cannot read slider handle image (" + ex.getMessage() + "); retaining image");
            return;
        }
        int scale = width / 200;
        int half = 4 * scale;
        int newWidth = 8 * scale;
        int newHeight = 20 * scale;
        ColorModel color = image.getColorModel();
        WritableRaster compact = color.createCompatibleWritableRaster(newWidth, newHeight);
        compact.setRect(image.getSubimage(0, 0, half, newHeight).getRaster());
        compact.setRect(half, 0, image.getSubimage(width - half, 0, half, newHeight).getRaster());
        BufferedImage result = new BufferedImage(color, compact, color.isAlphaPremultiplied(), null);
        try {
            UpgradePng.write(workspace, file, result);
            writeCompactHandleMcmeta(workspace, file);
        } finally {
            result.flush();
            image.flush();
        }
    }

    private static void writeCompactHandleMcmeta(UpgradeWorkspace workspace, String file) throws IOException {
        String mcmetaPath = file + ".mcmeta";
        if (workspace.hasFile(mcmetaPath)) {
            Map<String, Object> existing = workspace.readObject(mcmetaPath, "Format 17 slider handle");
            if (existing != null && !(existing.size() == 1 && existing.containsKey("gui"))) {
                Map<String, Object> border = new LinkedHashMap<String, Object>();
                border.put("left", 2);
                border.put("top", 2);
                border.put("right", 2);
                border.put("bottom", 3);
                Map<String, Object> scaling = new LinkedHashMap<String, Object>();
                scaling.put("type", "nine_slice");
                scaling.put("width", 8);
                scaling.put("height", 20);
                scaling.put("border", border);
                Map<String, Object> gui = new LinkedHashMap<String, Object>();
                gui.put("scaling", scaling);
                existing.put("gui", gui);
                workspace.writeText(mcmetaPath, Json.write(existing) + "\n");
                return;
            }
        }
        String metadata = "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":8,\"height\":20,\"border\":"
                + COMPACT_HANDLE_BORDER + "}}}\n";
        workspace.writeText(mcmetaPath, metadata);
    }

    /** true = 该源图的全部产出精灵已保证存在（源缺失或早已切齐也算），调用方可以删除源图。 */
    private static boolean writeMissingSprites(UpgradeWorkspace workspace, Set<String> files, Set<String> occupied,
                                            Set<String> ambiguous, Sheet sheet) throws IOException {
        if (!files.contains(sheet.path) || ambiguous.contains(UpgradeWorkspace.fold(sheet.path))) {
            return false;
        }
        List<Sprite> missing = new ArrayList<Sprite>();
        for (Sprite sprite : sheet.sprites) {
            String target = WIDGET + sprite.id + ".png";
            if (workspace.isPresent(occupied, target) || workspace.isPresent(occupied, target + ".mcmeta")) {
                continue;
            }
            if (workspace.hasBlockedParent(occupied, target)) {
                workspace.warn("GUI widget [" + sheet.path + "] target directory occupied by a file; retaining legacy image");
                return false;
            }
            missing.add(sprite);
        }
        if (missing.isEmpty()) {
            return true;
        }
        if (workspace.isPresent(occupied, sheet.path + ".mcmeta")) {
            workspace.warn("GUI widget [" + sheet.path + "] cannot safely allocate legacy sidecar; retaining legacy PNG and sidecar");
            return false;
        }
        BufferedImage image;
        try {
            image = UpgradePng.scaledSheet(workspace, sheet.path, sheet.width, sheet.height);
        } catch (IOException e) {
            workspace.warn("GUI widget [" + sheet.path + "] cannot split legacy PNG; retaining legacy image (" + e.getMessage() + ")");
            return false;
        }
        try {
            int scale = image.getWidth() / sheet.width;
            for (Sprite sprite : missing) {
                String target = WIDGET + sprite.id + ".png";
                UpgradePng.writeNew(workspace, target, sprite.crop(image, scale));
                if (sprite.border != null) {
                    // GUI 元数据采用逻辑尺寸，高清包只缩放像素矩形。
                    String metadata = "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":" + sprite.width
                            + ",\"height\":" + sprite.height + ",\"border\":" + sprite.border + "}}}\n";
                    workspace.writeNewText(target + ".mcmeta", metadata);
                }
            }
        } finally {
            image.flush();
        }
        return true;
    }

    private static final class Sheet {
        final String path;
        final int width;
        final int height;
        final Sprite[] sprites;

        Sheet(String path, int width, int height, Sprite... sprites) {
            this.path = path;
            this.width = width;
            this.height = height;
            this.sprites = sprites;
        }
    }

    private static final class Sprite {
        final String id;
        final int x;
        final int y;
        final int width;
        final int height;
        final String border;

        Sprite(String id, int x, int y, int width, int height) {
            this(id, x, y, width, height, null);
        }

        Sprite(String id, int x, int y, int width, int height, String border) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.border = border;
        }

        BufferedImage crop(BufferedImage image, int scale) {
            return image.getSubimage(x * scale, y * scale, width * scale, height * scale);
        }
    }
}
