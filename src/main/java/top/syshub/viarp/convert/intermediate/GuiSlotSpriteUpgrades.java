package top.syshub.viarp.convert.intermediate;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Set;

/**
 * 42→43（24w44a）：GUI 槽位从「一张合并图」拆成「共享槽底 container/slot.png + 独立图标」。
 *
 * <p>42 的 horse/loom 槽位把槽底和图标画在同一张 16×16/18×18 图里，43 只保留图标，槽底统一由
 * container/slot.png 提供。旧图 = 槽底 ⊕ 不透明图标（槽底内部是纯色，实测 256/256），所以把与
 * 槽底不同的像素抽出来就是图标；抽不出任何像素说明旧图只有共享槽底，直接删。
 *
 * <p>另一处：43 给 4 个 GUI 精灵加了 nine_slice 边车。旧包只覆盖 PNG 时，43 的 nine_slice 会切
 * 作者按 42 整图拉伸画的图；补一个 stretch 边车还原 42 的语义。
 */
final class GuiSlotSpriteUpgrades {

    private static final int FORMAT = 43;
    private static final String GUI = UpgradeWorkspace.VANILLA + "textures/gui/sprites/";

    /** 42 的槽底内部是 18×18 图里 1..16 的纯色区域；没有作者槽底图时按这个值判断背景。 */
    private static final int SLOT_BACKGROUND = 0xFF8B8B8B;

    /** 旧合并图（相对 GUI）→ 43 的独立图标（相对 GUI）。 */
    private static final String[][] COMPOSITES = {
            { "container/horse/armor_slot", "container/slot/horse_armor" },
            { "container/horse/llama_armor_slot", "container/slot/llama_armor" },
            { "container/horse/saddle_slot", "container/slot/saddle" },
            { "container/loom/banner_slot", "container/slot/banner" },
            { "container/loom/dye_slot", "container/slot/dye" },
            { "container/loom/pattern_slot", "container/slot/banner_pattern" }
    };

    /** 43 起这些精灵有 nine_slice 边车。 */
    private static final String[] NINE_SLICE_SPRITES = {
            "advancements/box_obtained",
            "advancements/box_unobtained",
            "toast/system",
            "toast/tutorial"
    };

    private GuiSlotSpriteUpgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Set<String> occupied = workspace.foldedFiles();
        for (String[] pair : COMPOSITES) {
            splitComposite(workspace, occupied, pair[0], pair[1]);
        }
        restoreStretchScaling(workspace);
    }

    private static void splitComposite(UpgradeWorkspace workspace, Set<String> occupied, String from, String to)
            throws IOException {
        String source = GUI + from + ".png";
        String target = GUI + to + ".png";
        boolean png = workspace.hasFile(source);
        boolean meta = workspace.hasFile(source + ".mcmeta");
        if (!png && !meta) {
            return;
        }
        if (!png) {
            // 旧图已不在，孤立边车没有主图可挂，43 也不读这个旧路径。
            workspace.deleteFile(source + ".mcmeta");
            return;
        }
        BufferedImage icon;
        try {
            icon = extractIcon(workspace, source, UpgradePng.image(workspace.path(source)));
        } catch (IOException ex) {
            workspace.warnFormat(FORMAT, source, "cannot read the legacy merged slot sheet (" + ex.getMessage()
                    + "); removed it because 24w44a no longer reads this path");
            workspace.deleteFile(source);
            if (meta) {
                workspace.deleteFile(source + ".mcmeta");
            }
            return;
        }
        boolean targetTaken = workspace.isPresent(occupied, target)
                || workspace.isPresent(occupied, target + ".mcmeta");
        if (icon == null) {
            workspace.warnFormat(FORMAT, source, "the legacy merged slot sheet only carried the shared slot background,"
                    + " which now lives at container/slot.png; removed it");
        } else if (targetTaken) {
            workspace.warnFormat(FORMAT, source, "the pack already ships " + to + ".png, so the author adapted it first;"
                    + " removed the obsolete merged sheet");
        } else {
            UpgradePng.writeNew(workspace.path(target), icon);
            occupied.add(UpgradeWorkspace.fold(target));
            workspace.warnFormat(FORMAT, source, "split the merged slot sheet into the shared background plus " + to
                    + ".png (best effort: kept the pixels that differ from the slot background)");
        }
        workspace.deleteFile(source);
        if (meta) {
            workspace.deleteFile(source + ".mcmeta");
        }
    }

    /** 旧图是 16×16 的槽位内部或 18×18 的整槽；图标区域固定是内部 16×16，缩放过的图不猜。 */
    private static BufferedImage extractIcon(UpgradeWorkspace workspace, String source, BufferedImage merged)
            throws IOException {
        int width = merged.getWidth();
        int height = merged.getHeight();
        int offset;
        if (width == 18 && height == 18) {
            offset = 1;
        } else if (width == 16 && height == 16) {
            offset = 0;
        } else {
            workspace.warnFormat(FORMAT, source, "cannot split a merged slot sheet that is not 16x16 or 18x18 ("
                    + width + "x" + height + "); removed it because 24w44a no longer reads this path");
            return null;
        }
        BufferedImage background = slotBackground(workspace);
        BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        boolean any = false;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int pixel = merged.getRGB(offset + x, offset + y);
                if (pixel != background(background, x, y)) {
                    icon.setRGB(x, y, pixel);
                    any = true;
                }
            }
        }
        return any ? icon : null;
    }

    /** 作者自己的槽底优先：旧合并图若不是叠在原版槽底上，用作者的槽底比对才不会把槽底当图标。 */
    private static BufferedImage slotBackground(UpgradeWorkspace workspace) throws IOException {
        String slot = GUI + "container/slot.png";
        return workspace.hasFile(slot) ? UpgradePng.image(workspace.path(slot)) : null;
    }

    private static int background(BufferedImage slot, int x, int y) {
        if (slot == null) {
            return SLOT_BACKGROUND;
        }
        int bx = Math.min(slot.getWidth() - 1, 1 + x);
        int by = Math.min(slot.getHeight() - 1, 1 + y);
        return bx < 0 || by < 0 ? SLOT_BACKGROUND : slot.getRGB(bx, by);
    }

    private static void restoreStretchScaling(UpgradeWorkspace workspace) throws IOException {
        for (String sprite : NINE_SLICE_SPRITES) {
            String png = GUI + sprite + ".png";
            if (!workspace.hasFile(png) || workspace.hasFile(png + ".mcmeta")) {
                continue;
            }
            workspace.writeText(png + ".mcmeta", "{\"gui\":{\"scaling\":{\"type\":\"stretch\"}}}\n");
            String note = "toast/system".equals(sprite)
                    ? "; the 42 toast stitched three rows, so stretch is only an approximation"
                    : "";
            workspace.warnFormat(FORMAT, png, "43 gives this sprite a nine_slice sidecar that would slice the author's 42-era"
                    + " image; wrote a stretch sidecar to keep the 42 whole-image scaling" + note);
        }
    }
}
