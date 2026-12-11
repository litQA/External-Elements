package net.litqa.externalelements;

import com.formdev.flatlaf.util.SystemFileChooser;
import net.mcreator.ui.init.BlockItemIcons;
import net.mcreator.ui.init.L10N;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.AlphaComposite;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Icon handling of the external element library.
 * <p>
 * Icons are stored as base64 encoded 32x32 PNG images so that a library folder never needs an image
 * directory and every workspace sees exactly the same picture. Elements without a stored image fall back to
 * the default icon of their kind, which is never written to the library.
 */
public final class ElementIcons {

    /**
     * Everything the library stores or shows, in pixels.
     */
    public static final int SIZE = 32;

    /**
     * Source images larger than this are read with subsampling so a huge screenshot cannot exhaust the heap.
     */
    private static final int MAX_SOURCE = 4096;

    private static final String CUSTOM_PREFIX = "litqa_icon_";
    private static final int CACHE_LIMIT = 2048;

    /**
     * Offered in one filter of the file dialog; the dialog keeps the last filter of a list, so all of them have to
     * end up in the same entry.
     */
    private static final String[] IMAGE_EXTENSIONS = {"png", "jpg", "jpeg", "gif", "bmp"};

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private static final Map<EntryType, ImageIcon> DEFAULTS = new HashMap<>();
    private static final Map<String, ImageIcon> DECODED = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ImageIcon> eldest) {
            return size() > CACHE_LIMIT;
        }
    };

    private static Field iconCacheField;
    private static boolean registrationUnavailable;

    private ElementIcons() {
    }

    /**
     * Texture key the data list entry advertises. Default icons reuse the key MCreator already knows from the
     * {@code datalists/icons} resources, custom icons get a content derived key.
     */
    public static String textureKey(EntryType type, String icon) {
        if (icon == null || icon.isBlank()) {
            return type.defaultIconKey();
        }
        return CUSTOM_PREFIX + digest(icon);
    }

    /**
     * Icon shown for an entry: the stored image or the default of its kind.
     */
    public static ImageIcon forEntry(ExternalEntry entry) {
        return forIcon(entry.type(), entry.icon());
    }

    public static ImageIcon forIcon(EntryType type, String icon) {
        ImageIcon custom = decode(icon);
        return custom != null ? custom : defaultIcon(type);
    }

    /**
     * Default icon of a kind, never persisted. Returns a 32x32 icon.
     */
    public static ImageIcon defaultIcon(EntryType type) {
        synchronized (DEFAULTS) {
            ImageIcon cached = DEFAULTS.get(type);
            if (cached != null) {
                return cached;
            }
        }
        ImageIcon icon = null;
        String resource = "/datalists/icons/" + type.defaultIconKey() + ".png";
        try (InputStream stream = ElementIcons.class.getResourceAsStream(resource)) {
            if (stream != null) {
                BufferedImage image = ImageIO.read(stream);
                if (image != null) {
                    icon = new ImageIcon(scaleToSquare(image, Math.min(image.getWidth(), image.getHeight())));
                }
            }
        } catch (IOException | RuntimeException exception) {
            LOG.warn("Could not read the default icon {} of {}", resource, type.key(), exception);
        }
        if (icon == null) {
            icon = new ImageIcon(new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB));
        }
        synchronized (DEFAULTS) {
            DEFAULTS.put(type, icon);
        }
        return icon;
    }

    /**
     * Decodes a stored base64 icon, {@code null} when there is none or it cannot be read.
     */
    public static ImageIcon decode(String icon) {
        if (icon == null || icon.isBlank()) {
            return null;
        }
        String key = icon.trim();
        synchronized (DECODED) {
            ImageIcon cached = DECODED.get(key);
            if (cached != null) {
                return cached;
            }
        }
        ImageIcon decoded = null;
        try {
            byte[] bytes = Base64.getDecoder().decode(key);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image != null) {
                decoded = new ImageIcon(scaleToSquare(image, Math.min(image.getWidth(), image.getHeight())));
            }
        } catch (IOException | RuntimeException exception) {
            LOG.warn("Stored icon could not be decoded, falling back to the default icon", exception);
        }
        if (decoded != null) {
            synchronized (DECODED) {
                DECODED.put(key, decoded);
            }
        }
        return decoded;
    }

    /**
     * Reads the picked image, crops it to a square and stores it as a base64 32x32 PNG.
     *
     * @throws IOException when the file is not a readable image
     */
    public static String encode(File file) throws IOException {
        return encode(read(file));
    }

    /**
     * Same as {@link #encode(File)} for image bytes that are not a file, such as a texture read from a mod jar.
     */
    public static String encode(byte[] bytes) throws IOException {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
        if (source == null) {
            throw new IOException("Unsupported image format");
        }
        return encode(source);
    }

    public static String encode(BufferedImage source) throws IOException {
        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= 0 || height <= 0) {
            throw new IOException("Empty image");
        }
        int side;
        int left;
        int top;
        if (height >= width * 2 && height % width == 0) {
            // Animation strips stack frames vertically: the first frame is the top square
            side = width;
            left = 0;
            top = 0;
        } else {
            side = Math.min(width, height);
            left = (width - side) / 2;
            top = (height - side) / 2;
        }
        BufferedImage icon = scaleToSquare(source.getSubimage(left, top, side, side), side);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(icon, "png", output);
        return Base64.getEncoder().encodeToString(output.toByteArray());
    }

    /**
     * Lets the user pick an image file. The dialog is the one of the operating system, and it offers all image
     * extensions in a single filter: one filter per extension would leave the dialog on the last one only, so the
     * other formats could not be selected at all.
     */
    public static File chooseFile(Component parent) {
        try {
            SystemFileChooser chooser = new SystemFileChooser();
            chooser.setDialogType(SystemFileChooser.OPEN_DIALOG);
            chooser.setDialogTitle(L10N.t("plugin.external_elements.dialog.chooseIcon"));
            chooser.setAcceptAllFileFilterUsed(true);
            chooser.setFileFilter(new SystemFileChooser.FileNameExtensionFilter(
                    L10N.t("plugin.external_elements.icon.filter"), IMAGE_EXTENSIONS));
            return chooser.showOpenDialog(parent) == SystemFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
        } catch (LinkageError | RuntimeException exception) {
            LOG.warn("Native file dialog unavailable, using the Swing dialog", exception);
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(L10N.t("plugin.external_elements.dialog.chooseIcon"));
        chooser.setAcceptAllFileFilterUsed(true);
        chooser.setFileFilter(new FileNameExtensionFilter(
                L10N.t("plugin.external_elements.icon.filter"), IMAGE_EXTENSIONS));
        return chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
    }

    /**
     * Registers a custom icon in the MCreator icon cache so the selectors of MCreator render it too. When the
     * cache cannot be reached the selectors keep showing the default icon of the kind.
     */
    public static void register(String textureKey, Icon icon) {
        if (registrationUnavailable || !(icon instanceof ImageIcon imageIcon) || textureKey == null) {
            return;
        }
        try {
            if (iconCacheField == null) {
                Field field = BlockItemIcons.class.getDeclaredField("CACHE");
                field.setAccessible(true);
                iconCacheField = field;
            }
            Object cache = iconCacheField.get(null);
            if (cache instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<Object, Object> mutable = (Map<Object, Object>) map;
                mutable.put(textureKey, imageIcon);
            } else {
                registrationUnavailable = true;
                LOG.warn("MCreator icon cache is of an unexpected kind, custom icons stay invisible in selectors");
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            registrationUnavailable = true;
            LOG.warn("Could not register custom icons in the MCreator icon cache", exception);
        }
    }

    private static BufferedImage read(File file) throws IOException {
        try (ImageInputStream stream = ImageIO.createImageInputStream(file)) {
            if (stream == null) {
                throw new IOException("Unreadable file");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw new IOException("Unsupported image format");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new IOException("Empty image");
                }
                javax.imageio.ImageReadParam parameter = reader.getDefaultReadParam();
                int step = 1;
                while (Math.max(width, height) / step > MAX_SOURCE) {
                    step++;
                }
                if (step > 1) {
                    parameter.setSourceSubsampling(step, step, 0, 0);
                }
                BufferedImage raw = reader.read(0, parameter);
                if (raw == null) {
                    throw new IOException("No image data");
                }
                return toArgb(raw);
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage toArgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_ARGB) {
            return source;
        }
        BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return copy;
    }

    /**
     * Scales the square source to {@link #SIZE}. Pixel art is doubled with nearest neighbour, photographs and
     * large renders are halved step by step so they do not turn into noise.
     */
    private static BufferedImage scaleToSquare(BufferedImage source, int side) {
        if (source.getWidth() == SIZE && source.getHeight() == SIZE) {
            return toArgb(source);
        }
        BufferedImage prepared = toArgb(source);
        if (side > SIZE * 4) {
            while (prepared.getWidth() > SIZE * 4) {
                int half = Math.max(SIZE * 2, prepared.getWidth() / 2);
                prepared = draw(prepared, half, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            }
        }
        Object interpolation = side < SIZE || side % SIZE == 0
                ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                : RenderingHints.VALUE_INTERPOLATION_BILINEAR;
        return draw(prepared, SIZE, interpolation);
    }

    private static BufferedImage draw(BufferedImage source, int target, Object interpolation) {
        BufferedImage out = new BufferedImage(target, target, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = out.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, target, target, null);
        } finally {
            graphics.dispose();
        }
        return out;
    }

    private static String digest(String icon) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(icon.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(8);
            for (int i = 0; i < 4; i++) {
                builder.append(String.format(Locale.ROOT, "%02x", hash[i]));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            return Integer.toHexString(icon.hashCode());
        }
    }
}
