package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Map;
import java.util.Set;

/** 70.0：按原版 4 列 × 2 行的 UV 重用月相像素，原图与显式新图不变。 */
final class CelestialMoonUpgrade {
    private static final String ENVIRONMENT = "assets/minecraft/textures/environment/";
    private static final String SOURCE = ENVIRONMENT + "moon_phases.png";
    private static final String[] PHASES = {
            "full_moon", "waning_gibbous", "third_quarter", "waning_crescent",
            "new_moon", "waxing_crescent", "first_quarter", "waxing_gibbous"
    };

    private CelestialMoonUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(SOURCE)) {
            return;
        }
        Set<String> folded = workspace.foldedFiles();
        String sidecar = SOURCE + ".mcmeta";
        String carried = null;
        boolean mapped = false;
        if (workspace.isPresent(folded, sidecar)) {
            Map<String, Object> metadata = workspace.readObject(sidecar, "Format 70");
            if (metadata == null) {
                workspace.warn("70.0: retained moon_phases.png; the metadata sidecar could not be parsed safely.");
                return;
            }
            if (metadata.containsKey("animation")) {
                workspace.warn("70.0: retained moon_phases.png; an animated metadata sidecar prevents automatic slicing.");
                return;
            }
            carried = metadata.isEmpty() ? null : Json.write(metadata);
            mapped = true;
        }
        BufferedImage moon;
        try {
            moon = UpgradePng.scaledSheet(workspace.path(SOURCE), 128, 64);
        } catch (IOException e) {
            workspace.warn("70.0: retained moon_phases.png; expected a uniformly scaled 128x64 PNG: " + e.getMessage());
            return;
        }
        try {
            int tile = moon.getWidth() / 4;
            for (int i = 0; i < PHASES.length; i++) {
                String target = ENVIRONMENT + "celestial/moon/" + PHASES[i] + ".png";
                if (workspace.isOccupied(folded, target) || workspace.isOccupied(folded, target + ".mcmeta")) {
                    workspace.warn("70.0: kept existing moon sprite or sidecar: " + target);
                    continue;
                }
                UpgradePng.writeNew(workspace.path(target), moon.getSubimage(i % 4 * tile, i / 4 * tile, tile, tile));
                if (carried != null) {
                    workspace.writeNewText(target + ".mcmeta", carried);
                }
            }
        } finally {
            moon.flush();
        }
        if (mapped) {
            workspace.warn("70.0: mapped the moon_phases.png metadata (no animation) to the moon sprites; "
                    + "the sheet and its sidecar were kept as is.");
        }
    }

}
