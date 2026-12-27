package top.syshub.viarp.convert.intermediate;

import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.io.PathIo;

/** 60.0：25w19a 改用 GPU 立方体贴图，六个面必须是同一尺寸的正方形。 */
final class PanoramaCubeMapUpgrade {
    private static final String FACE_PREFIX = "assets/minecraft/textures/gui/title/background/panorama_";
    private static final int FACE_COUNT = 6;

    private PanoramaCubeMapUpgrade() {
    }

    static void upgrade(UpgradeWorkspace workspace) throws IOException {
        String[] names = new String[FACE_COUNT];
        boolean anyFace = false;
        for (int i = 0; i < FACE_COUNT; i++) {
            names[i] = FACE_PREFIX + i + ".png";
            anyFace |= workspace.hasFile(names[i]);
        }
        if (!anyFace) {
            return;
        }

        // 仅处理已投影到根层的有效路径，不遍历其他 overlay 的副本来补面。
        // Windows 的 Files.isRegularFile 本身不区分大小写，再核对实际路径拼写。
        Set<String> entries = new HashSet<String>(workspace.files());
        Path[] faces = new Path[FACE_COUNT];
        int found = 0;
        for (int i = 0; i < FACE_COUNT; i++) {
            if (entries.contains(names[i])) {
                faces[i] = workspace.path(names[i]);
                found++;
            }
        }
        if (found == 0) {
            return;
        }
        if (found != FACE_COUNT) {
            discard(workspace, "incomplete panorama faces (" + found + "/" + FACE_COUNT + "); will not infer faces from other packs or vanilla");
            return;
        }

        int width = 0;
        int height = 0;
        for (int i = 0; i < FACE_COUNT; i++) {
            UpgradePng.Png image;
            try {
                image = UpgradePng.dimensions(faces[i]);
            } catch (IOException e) {
                discard(workspace, names[i] + ": failed to verify PNG: " + e.getMessage());
                return;
            }
            if (i == 0) {
                width = image.width;
                height = image.height;
            } else if (image.width != width || image.height != height) {
                discard(workspace, "inconsistent face dimensions (panorama_0.png is " + width + "x" + height
                        + ", panorama_" + i + ".png is " + image.width + "x" + image.height + "); will not infer common dimension");
                return;
            }
        }
        if (width == height) {
            return;
        }
        for (String name : names) {
            String blocked = blockingSidecar(workspace, name);
            if (blocked != null) {
                discard(workspace, blocked);
                return;
            }
        }

        // 旧版把每个 PNG 独立铺满一张立方体面，UV 四角都是 0/1。
        // 保留长轴的采样密度，短轴按完整 UV 最近点取样；不裁去任何内容，不添边。
        int side = Math.max(width, height);
        Path staging = Files.createTempDirectory(faces[0].getParent(), ".viarp-panorama-");
        try {
            for (int i = 0; i < FACE_COUNT; i++) {
                BufferedImage image;
                try {
                    image = UpgradePng.atlas(faces[i], 1, 1);
                } catch (IOException e) {
                    discard(workspace, names[i] + ": failed to read PNG: " + e.getMessage());
                    return;
                }
                try {
                    if (image.getWidth() != width || image.getHeight() != height || !hasRgb8Samples(image)) {
                        discard(workspace, names[i] + ": not an 8-bit sRGB image that can be converted losslessly");
                        return;
                    }
                    BufferedImage square = resample(image, side);
                    try {
                        UpgradePng.writeNew(stagedFace(staging, i), square);
                    } finally {
                        square.flush();
                    }
                } finally {
                    image.flush();
                }
            }
            // 六面全部成功编码方可替换。I/O 失败向上传播，转换不发布不完整的工作树。
            for (int i = 0; i < FACE_COUNT; i++) {
                workspace.moveStagedFile(stagedFace(staging, i), names[i], StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            PathIo.deleteRecursively(staging);
        }
    }

    private static Path stagedFace(Path staging, int face) {
        return staging.resolve(Integer.toString(face) + ".png");
    }

    /** 60 的 CubeMapTexture 硬编码 blur/clamp 元数据（TextureMetadataSection(true, false)），静态边车不再生效；
     *  只有 animation 会改变 PNG 的帧布局，无法当作单张图重采样。返回阻止迁移的原因，null 表示可以继续。 */
    private static String blockingSidecar(UpgradeWorkspace workspace, String name) throws IOException {
        String sidecar = name + ".mcmeta";
        if (!Files.exists(workspace.path(sidecar), LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        Map<String, Object> metadata = workspace.readObject(sidecar, "Format 60");
        if (metadata == null) {
            return name + " has an unreadable sidecar; frame layout not inferred";
        }
        return metadata.containsKey("animation")
                ? name + " has animation metadata; frames cannot be resampled as one image" : null;
    }

    private static boolean hasRgb8Samples(BufferedImage image) {
        ColorModel model = image.getColorModel();
        if (!model.getColorSpace().isCS_sRGB() || model.getNumColorComponents() != 3 || model.isAlphaPremultiplied()) {
            return false;
        }
        for (int bits : model.getComponentSize()) {
            if (bits != 8) {
                return false;
            }
        }
        return true;
    }

    private static BufferedImage resample(BufferedImage source, int side) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage square = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        int[] sourceRow = new int[width];
        int[] targetRow = new int[side];
        for (int y = 0; y < side; y++) {
            int inputY = sample(y, height, side);
            source.getRGB(0, inputY, width, 1, sourceRow, 0, width);
            for (int x = 0; x < side; x++) {
                targetRow[x] = sourceRow[sample(x, width, side)];
            }
            square.setRGB(0, y, side, 1, targetRow, 0, side);
        }
        return square;
    }

    private static int sample(int coordinate, int oldLength, int newLength) {
        // 以目标 texel 中心的 (coordinate + 0.5) / newLength 映射回旧面；边长由 UpgradePng 限定。
        return (2 * coordinate + 1) * oldLength / (2 * newLength);
    }

    /** 60 之后旧全景面必须同尺寸正方形才能被 GPU 立方体贴图消费；无法重采样时删除，避免不可用的影子贴图。 */
    private static void discard(UpgradeWorkspace workspace, String reason) throws IOException {
        for (int i = 0; i < FACE_COUNT; i++) {
            String name = FACE_PREFIX + i + ".png";
            workspace.deleteFile(name);
            workspace.deleteFile(name + ".mcmeta");
        }
        workspace.warn("Format 60: removed the vanilla title panorama faces; " + reason + ".");
    }
}
