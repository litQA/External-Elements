package net.litqa.externalelements;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Textures of the game itself, for the models of a mod that paint a face with a vanilla texture.
 *
 * <p>A mod jar only ships its own assets, so a model that points at {@code minecraft:block/oak_planks} has no texture
 * in the jar. The textures are read from the copy of the game that is installed next to MCreator: the client jar of
 * the newest version first, the asset index and its object store second. When no game is found, the textures that
 * MCreator itself ships are used, so a vanilla texture still renders instead of leaving a hole.
 */
public final class VanillaTextures {

    private static final Logger LOG = LogManager.getLogger("External Elements");

    private static final Map<String, BufferedImage> CACHE = new ConcurrentHashMap<>();
    private static final java.util.Set<String> MISSING = ConcurrentHashMap.newKeySet();

    private static volatile boolean located;
    private static File clientJar;
    private static boolean clientJarOpenable;
    private static File objectsDirectory;
    private static Map<String, String> assetIndex;

    /** Archive of MCreator itself, which carries the texture set of its texture maker and its sprite icons. */
    private static File mcreatorArchive;

    private VanillaTextures() {
    }

    /**
     * Texture of the game, {@code path} being the part behind the namespace such as {@code block/oak_planks}.
     */
    public static BufferedImage get(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        BufferedImage cached = CACHE.get(path);
        if (cached != null) {
            return cached;
        }
        if (MISSING.contains(path)) {
            return null;
        }
        BufferedImage image = readFromGame(path);
        if (image == null) {
            image = readFromMcreator(path);
        }
        if (image == null) {
            MISSING.add(path);
            return null;
        }
        CACHE.put(path, image);
        return image;
    }

    public static void clearCache() {
        CACHE.clear();
        MISSING.clear();
        located = false;
        clientJar = null;
        clientJarOpenable = false;
        objectsDirectory = null;
        assetIndex = null;
    }

    /**
     * The client jar of the newest installed version, read only when the game actually ships the texture.
     */
    private static BufferedImage readFromGame(String path) {
        locate();
        String entryName = "assets/minecraft/textures/" + path + ".png";
        if (clientJar != null) {
            BufferedImage image = readArchive(clientJar, entryName);
            if (image != null) {
                return image;
            }
        }
        return readFromObjects(entryName);
    }

    private static BufferedImage readFromObjects(String entryName) {
        if (objectsDirectory == null) {
            return null;
        }
        Map<String, String> index = assetIndex();
        if (index == null) {
            return null;
        }
        String hash = index.get("minecraft/textures/" + entryName.substring(entryName.indexOf("textures/") + 9));
        if (hash == null || hash.length() < 3) {
            return null;
        }
        File object = new File(objectsDirectory, hash.substring(0, 2) + File.separator + hash);
        if (!object.isFile()) {
            return null;
        }
        try (InputStream input = Files.newInputStream(object.toPath())) {
            return ImageIO.read(input);
        } catch (IOException | RuntimeException exception) {
            LOG.debug("Asset {} could not be read", object, exception);
            return null;
        }
    }

    /**
     * Textures that MCreator carries: the texture maker set, and the sprite of the data list entry as a last resort.
     */
    private static BufferedImage readFromMcreator(String path) {
        locateMcreator();
        if (mcreatorArchive == null || !mcreatorArchive.isFile()) {
            return null;
        }
        String fileName = path.substring(path.lastIndexOf('/') + 1);
        // Texture maker files are sometimes colourless masks that would paint plain grey faces,
        // so a grey one is kept aside and only used when no coloured sprite exists.
        BufferedImage mask = readArchive(mcreatorArchive, "templates/textures/texturemaker/" + fileName + ".png");
        if (mask != null && !isColourless(mask)) {
            return mask;
        }
        String sprite = fileName.toUpperCase(Locale.ROOT);
        BufferedImage image = readArchive(mcreatorArchive, "datalists/icons/" + sprite + ".png");
        if (image != null) {
            return image;
        }
        // A texture such as pumpkin_side belongs to the entry pumpkin.
        int underscore = fileName.indexOf('_');
        while (underscore > 0) {
            image = readArchive(mcreatorArchive, "datalists/icons/"
                    + fileName.substring(0, underscore).toUpperCase(Locale.ROOT) + ".png");
            if (image != null) {
                return image;
            }
            underscore = fileName.indexOf('_', underscore + 1);
        }
        return mask;
    }

    /**
     * @return whether every sampled pixel is a shade of grey, which is what the texture maker masks are
     */
    private static boolean isColourless(BufferedImage image) {
        int stepX = Math.max(1, image.getWidth() / 8);
        int stepY = Math.max(1, image.getHeight() / 8);
        for (int y = 0; y < image.getHeight(); y += stepY) {
            for (int x = 0; x < image.getWidth(); x += stepX) {
                int argb = image.getRGB(x, y);
                if ((argb >>> 24) < 8) {
                    continue;
                }
                int red = (argb >> 16) & 0xFF;
                int green = (argb >> 8) & 0xFF;
                int blue = argb & 0xFF;
                if (Math.max(red, Math.max(green, blue)) - Math.min(red, Math.min(green, blue)) > 24) {
                    return false;
                }
            }
        }
        return true;
    }

    private static BufferedImage readArchive(File archive, String entryName) {
        try (JarFile jar = new JarFile(archive)) {
            JarEntry entry = jar.getJarEntry(entryName);
            if (entry == null) {
                return null;
            }
            try (InputStream input = jar.getInputStream(entry)) {
                return ImageIO.read(input);
            }
        } catch (IOException | RuntimeException exception) {
            LOG.debug("{} could not be read from {}", entryName, archive, exception);
            return null;
        }
    }

    private static synchronized void locate() {
        if (located) {
            return;
        }
        located = true;
        for (File root : gameRoots()) {
            File versions = new File(root, "versions");
            File jar = newestClientJar(versions);
            if (jar != null) {
                clientJar = jar;
                clientJarOpenable = true;
                LOG.info("Reading vanilla textures from {}", jar.getAbsolutePath());
            }
            File assets = new File(root, "assets");
            File objects = new File(assets, "objects");
            if (objects.isDirectory()) {
                objectsDirectory = objects;
                File indexes = new File(assets, "indexes");
                if (indexesDirectoryUsable(indexes)) {
                    LOG.info("Reading vanilla textures from the asset index of {}", assets.getAbsolutePath());
                }
            }
            if (clientJar != null || objectsDirectory != null) {
                return;
            }
        }
        LOG.info("No Minecraft installation found, vanilla textures come from MCreator");
    }

    private static boolean indexesDirectoryUsable(File indexes) {
        File[] files = indexes.listFiles((directory, name) -> name.endsWith(".json"));
        return files != null && files.length > 0;
    }

    private static List<File> gameRoots() {
        List<File> roots = new ArrayList<>();
        String override = System.getProperty("litqa.minecraft.dir");
        if (override == null || override.isBlank()) {
            override = System.getenv("LITQA_MINECRAFT_DIR");
        }
        if (override != null && !override.isBlank()) {
            roots.add(new File(override));
        }
        String home = System.getProperty("user.home");
        if (home != null) {
            roots.add(new File(home, ".minecraft"));
        }
        String appData = System.getenv("APPDATA");
        if (appData != null) {
            roots.add(new File(appData, ".minecraft"));
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null) {
            roots.add(new File(localAppData, ".minecraft"));
        }
        List<File> existing = new ArrayList<>();
        for (File root : roots) {
            if (root.isDirectory() && !existing.contains(root)) {
                existing.add(root);
            }
        }
        return existing;
    }

    /**
     * Client jar of the newest version, which is the one a block model is most likely written for.
     */
    private static File newestClientJar(File versions) {
        File[] directories = versions.listFiles(File::isDirectory);
        if (directories == null || directories.length == 0) {
            return null;
        }
        List<File> jars = new ArrayList<>();
        for (File directory : directories) {
            File[] candidates = directory.listFiles((parent, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jar"));
            if (candidates == null) {
                continue;
            }
            for (File candidate : candidates) {
                if (candidate.length() > 1024 * 1024 && nameSortable(candidate)) {
                    jars.add(candidate);
                }
            }
        }
        jars.sort(Comparator.comparing(File::getName).reversed());
        return jars.isEmpty() ? null : jars.get(0);
    }

    private static boolean nameSortable(File jar) {
        // A version directory usually holds the client jar and a loader jar; prefer the one named like the version.
        String name = jar.getName();
        return !name.toLowerCase(Locale.ROOT).contains("natives");
    }

    private static synchronized Map<String, String> assetIndex() {
        if (assetIndex != null) {
            return assetIndex.isEmpty() ? null : assetIndex;
        }
        File assets = objectsDirectory == null ? null : objectsDirectory.getParentFile();
        File indexes = assets == null ? null : new File(assets, "indexes");
        File[] files = indexes == null ? null : indexes.listFiles((directory, name) -> name.endsWith(".json"));
        if (files == null || files.length == 0) {
            assetIndex = Map.of();
            return null;
        }
        java.util.Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        for (File file : files) {
            try {
                Object parsed = TinyJson.parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                Map<String, Object> root = TinyJson.object(parsed);
                Map<String, Object> objects = TinyJson.object(root.get("objects"));
                if (objects.isEmpty()) {
                    continue;
                }
                Map<String, String> hashes = new LinkedHashMap<>();
                for (Map.Entry<String, Object> entry : objects.entrySet()) {
                    Object hash = TinyJson.object(entry.getValue()).get("hash");
                    if (hash instanceof String value) {
                        hashes.put(entry.getKey(), value);
                    }
                }
                if (!hashes.isEmpty()) {
                    assetIndex = hashes;
                    return assetIndex;
                }
            } catch (IOException | RuntimeException exception) {
                LOG.debug("Asset index {} could not be read", file, exception);
            }
        }
        assetIndex = Map.of();
        return null;
    }

    /**
     * MCreator ships its own textures next to the plugin, inside the archive of the core plugin.
     */
    private static synchronized void locateMcreator() {
        if (mcreatorArchive != null) {
            return;
        }
        String override = System.getProperty("litqa.mcreator.core");
        if (override == null || override.isBlank()) {
            override = System.getenv("LITQA_CREATOR_CORE");
        }
        if (override != null && !override.isBlank()) {
            File configured = new File(override);
            if (configured.isFile()) {
                mcreatorArchive = configured;
                return;
            }
        }
        try {
            File self = new File(VanillaTextures.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File directory = self.isDirectory() ? self : self.getParentFile();
            if (directory == null) {
                return;
            }
            File core = new File(directory.getParentFile(), "mcreator-core.zip");
            if (!core.isFile()) {
                core = new File(directory, "mcreator-core.zip");
            }
            mcreatorArchive = core.isFile() ? core : new File("");
        } catch (Exception exception) {
            LOG.debug("The MCreator archive could not be located", exception);
            mcreatorArchive = new File("");
        }
    }
}
