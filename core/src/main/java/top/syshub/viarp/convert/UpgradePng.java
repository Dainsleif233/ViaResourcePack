package top.syshub.viarp.convert;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** 在 JDK PNG 解码前验证文件、尺寸与布局；不重采样图像，也不覆盖目标。 */
public final class UpgradePng {
    private static final int MAX_SIDE = 4096;
    private static final long MAX_PIXELS = (long) MAX_SIDE * MAX_SIDE;
    private static final long MAX_IMAGE_BYTES = 32L * 1024 * 1024;
    private static final long MAX_PNG_AUX_BYTES = 2L * 1024 * 1024;
    private static final int MAX_PNG_CHUNKS = 8192;
    private static final long PNG_SIGNATURE = 0x89504E470D0A1A0AL;
    private static final int PNG_IHDR = 0x49484452;
    private static final int PNG_IDAT = 0x49444154;
    private static final int PNG_IEND = 0x49454E44;

    private UpgradePng() {
    }

    public static Png dimensions(Path path) throws IOException {
        return read(path, null);
    }

    public static Png dimensions(UpgradeWorkspace workspace, String relative) throws IOException {
        return dimensions(workspace.path(relative));
    }

    public static BufferedImage atlas(Path path, int columns, int rows) throws IOException {
        return read(path, (width, height) -> width % columns == 0 && height % rows == 0).image;
    }

    public static BufferedImage atlas(UpgradeWorkspace workspace, String relative, int columns, int rows) throws IOException {
        return atlas(workspace.path(relative), columns, rows);
    }

    public static BufferedImage scaledSheet(Path path, int baseWidth, int baseHeight) throws IOException {
        return read(path, (width, height) -> width % baseWidth == 0 && height == width / baseWidth * baseHeight).image;
    }

    public static BufferedImage scaledSheet(UpgradeWorkspace workspace, String relative, int baseWidth, int baseHeight)
            throws IOException {
        return scaledSheet(workspace.path(relative), baseWidth, baseHeight);
    }

    /** 读取整张图（任意尺寸），仍走统一的 PNG 结构、边数与像素上限校验。 */
    public static BufferedImage image(Path path) throws IOException {
        return read(path, (width, height) -> true).image;
    }

    public static BufferedImage image(UpgradeWorkspace workspace, String relative) throws IOException {
        return image(workspace.path(relative));
    }

    /** ImageReader 只读第零帧；先验证 PNG 文件大小、两个边长与像素乘积，再准许像素解压。 */
    private static Png read(Path path, PixelLayout layout) throws IOException {
        long length = Files.size(path);
        if (length < 33 || length > MAX_IMAGE_BYTES) {
            throw new IOException("PNG 文件长度无效或超过限制");
        }
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("PNG");
        if (!readers.hasNext()) {
            throw new IOException("JDK does not provide a PNG reader");
        }
        ImageReader reader = readers.next();
        try (FileImageInputStream input = new FileImageInputStream(path.toFile())) {
            if (input.readLong() != PNG_SIGNATURE) {
                throw new IOException("Not a PNG image");
            }
            checkPngChunks(input, length);
            input.seek(0);
            // 跳过压缩文本等不需要的元数据；读取首个图像的尺寸不解压 IDAT。
            reader.setInput(input, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE
                    || (long) width * height > MAX_PIXELS) {
                throw new IOException("PNG dimensions exceed limit: " + width + "x" + height);
            }
            if (layout != null && !layout.accepts(width, height)) {
                throw new IOException("PNG dimensions do not match atlas layout: " + width + "x" + height);
            }
            return new Png(width, height, layout == null ? null : reader.read(0));
        } catch (RuntimeException e) {
            throw new IOException("Invalid PNG structure", e);
        } finally {
            reader.dispose();
        }
    }

    /** 预扣声明长度，避免索引色 PNG 的辅助块让 ImageReader 先按伪造长度分配。 */
    private static void checkPngChunks(FileImageInputStream input, long length) throws IOException {
        long offset = 8;
        long auxiliaryBytes = 0;
        boolean imageData = false;
        for (int chunks = 0; chunks < MAX_PNG_CHUNKS && offset <= length - 12; chunks++) {
            input.seek(offset);
            long size = input.readUnsignedInt();
            int type = input.readInt();
            if (size > length - offset - 12 || (chunks == 0 && (type != PNG_IHDR || size != 13))) {
                throw new IOException("Incorrect PNG chunk length");
            }
            if (type == PNG_IDAT) {
                imageData = true;
            } else {
                auxiliaryBytes += size;
                if (auxiliaryBytes > MAX_PNG_AUX_BYTES) {
                    throw new IOException("PNG auxiliary chunks exceed size limit");
                }
            }
            offset += size + 12;
            if (type == PNG_IEND && size == 0 && imageData && offset == length) {
                return;
            }
        }
        throw new IOException("PNG missing complete IEND chunk or has too many chunks");
    }

    public static void writeNew(Path path, BufferedImage image) throws IOException {
        write(path, image, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    public static void writeNew(UpgradeWorkspace workspace, String relative, BufferedImage image) throws IOException {
        Path path = workspace.path(relative);
        workspace.beforeDirectWrite();
        writeNew(path, image);
    }

    public static void write(Path path, BufferedImage image) throws IOException {
        write(path, image, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    public static void write(UpgradeWorkspace workspace, String relative, BufferedImage image) throws IOException {
        Path path = workspace.path(relative);
        workspace.beforeDirectWrite();
        write(path, image);
    }

    private static void write(Path path, BufferedImage image, StandardOpenOption... options) throws IOException {
        Files.createDirectories(path.getParent());
        try (OutputStream bytes = Files.newOutputStream(path, options);
                MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(bytes)) {
            if (!ImageIO.write(image, "PNG", stream)) {
                throw new IOException("JDK does not provide a PNG writer");
            }
        }
    }

    @FunctionalInterface
    private interface PixelLayout {
        boolean accepts(int width, int height);
    }

    public static final class Png {
        public final int width;
        public final int height;
        public final BufferedImage image;

        Png(int width, int height, BufferedImage image) {
            this.width = width;
            this.height = height;
            this.image = image;
        }
    }
}
