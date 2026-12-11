package net.litqa.externalelements;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the descriptors and assets of a mod jar and lists the elements it declares.
 *
 * <p>The scan is a heuristic: it looks at the standard asset and data paths of the four supported kinds and does not
 * try to understand the code of the mod. Every candidate is a guess the user confirms before it reaches the library,
 * so a missed or extra entry costs nothing but a click.
 */
public final class JarScanner {

    private static final Logger LOG = LogManager.getLogger("External Elements");
    private static final long MAX_ENTRY_BYTES = 4L * 1024 * 1024;

    private static final Pattern TOML_MODID = Pattern.compile("(?m)^\\s*modId\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern TOML_DISPLAY = Pattern.compile("(?m)^\\s*displayName\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern JSON_MODID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_NAME = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_PAIR = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)+)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern BLOCKSTATE = Pattern.compile("^assets/([^/]+)/blockstates/(.+)\\.json$");
    private static final Pattern ITEM_MODEL = Pattern.compile("^assets/([^/]+)/models/item/(.+)\\.json$");
    private static final Pattern ITEM_TEXTURE = Pattern.compile("^assets/([^/]+)/textures/item/(.+)\\.png$");
    private static final Pattern BLOCK_TEXTURE = Pattern.compile("^assets/([^/]+)/textures/block/(.+)\\.png$");
    private static final Pattern ENCHANTMENT = Pattern.compile("^data/([^/]+)/(?:enchantments?)/(.+)\\.json$");
    private static final Pattern BIOME = Pattern.compile("^data/([^/]+)/worldgen/biome/(.+)\\.json$");

    private JarScanner() {
    }

    /**
     * One element found in the jar.
     *
     * @param englishName the English name from the language file, may be empty when the jar has none
     * @param icon        base64 icon taken from the texture of the jar, null when there is none
     */
    public record Candidate(EntryType type, String registryName, String englishName, String icon) {
    }

    /**
     * @param modName    human readable mod name, falls back to the jar file name
     * @param candidates candidates ordered by kind
     */
    public record Result(String modId, String modName, List<Candidate> candidates) {
    }

    public static Result scan(File jar, Consumer<String> log) throws IOException {
        log.accept("Reading " + jar.getName());
        try (JarFile file = new JarFile(jar)) {
            Map<String, JarEntry> entries = new LinkedHashMap<>();
            file.stream().filter(entry -> !entry.isDirectory()).forEach(entry -> entries.put(entry.getName(), entry));

            String modId = readModId(file, entries);
            String modName = readModName(file, entries);
            if (modId == null) {
                modId = fallbackNamespace(entries, jar);
                log.accept("No mod descriptor found, using the namespace " + modId + " guessed from the jar");
            } else {
                log.accept("modId = " + modId);
            }
            if (modName == null || modName.isBlank()) {
                modName = jar.getName().replaceFirst("(?i)\\.jar$", "");
            }
            log.accept("Mod name = " + modName);

            Map<String, String> lang = readLanguage(file, entries, modId);
            log.accept(lang.isEmpty()
                    ? "No en_us.json found, names stay empty"
                    : "Read en_us.json: " + lang.size() + " keys");

            Map<EntryType, TreeSet<String>> paths = collectPaths(entries, modId);
            Map<String, BufferedImage> textures = new HashMap<>();
            List<Candidate> candidates = new ArrayList<>();
            for (EntryType type : EntryType.values()) {
                TreeSet<String> found = paths.getOrDefault(type, new TreeSet<>());
                List<Candidate> list = new ArrayList<>();
                for (String path : found) {
                    Candidate candidate = new Candidate(type, modId + ":" + path, englishName(lang, type, modId, path),
                            readIcon(file, entries, type, modId, path, textures));
                    list.add(candidate);
                    candidates.add(candidate);
                }
                log.accept("Found " + type.key() + ": " + list.size());
            }
            log.accept("Done: " + candidates.size() + " element(s)");
            return new Result(modId, modName, candidates);
        }
    }

    private static Map<EntryType, TreeSet<String>> collectPaths(Map<String, JarEntry> entries, String modId) {
        Map<EntryType, TreeSet<String>> paths = new EnumMap<>(EntryType.class);
        for (EntryType type : EntryType.values()) {
            paths.put(type, new TreeSet<>());
        }
        for (String name : entries.keySet()) {
            Matcher matcher = BLOCKSTATE.matcher(name);
            if (matcher.matches() && matcher.group(1).equals(modId)) {
                paths.get(EntryType.BLOCK).add(matcher.group(2));
                continue;
            }
            matcher = ITEM_MODEL.matcher(name);
            if (matcher.matches() && matcher.group(1).equals(modId)) {
                paths.get(EntryType.ITEM).add(matcher.group(2));
                continue;
            }
            matcher = ITEM_TEXTURE.matcher(name);
            if (matcher.matches() && matcher.group(1).equals(modId)) {
                paths.get(EntryType.ITEM).add(matcher.group(2));
                continue;
            }
            matcher = ENCHANTMENT.matcher(name);
            if (matcher.matches() && matcher.group(1).equals(modId)) {
                paths.get(EntryType.ENCHANTMENT).add(matcher.group(2));
                continue;
            }
            matcher = BIOME.matcher(name);
            if (matcher.matches() && matcher.group(1).equals(modId)) {
                paths.get(EntryType.BIOME).add(matcher.group(2));
            }
        }
        // A block texture without a blockstate still refers to a block of this mod, but such a block is usually
        // decorative or unused, so blocks stay limited to the ones the mod actually registers a state for.
        return paths;
    }

    /**
     * Looks the English name up in the language file.
     *
     * <p>Block items share the name of their block, so an item without its own key falls back to the block key.
     */
    private static String englishName(Map<String, String> lang, EntryType type, String modId, String path) {
        for (String prefix : prefixes(type)) {
            String name = lang.get(prefix + modId + "." + path);
            if (name != null && !name.isBlank()) {
                return name;
            }
        }
        return "";
    }

    private static List<String> prefixes(EntryType type) {
        return switch (type) {
            case BLOCK -> List.of("block.", "item.");
            case ITEM -> List.of("item.", "block.");
            case ENCHANTMENT -> List.of("enchantment.");
            case BIOME -> List.of("biome.");
        };
    }

    private static String readIcon(JarFile jar, Map<String, JarEntry> entries, EntryType type, String modId,
                                   String path, Map<String, BufferedImage> textures) {
        if (type == EntryType.BLOCK || type == EntryType.ITEM) {
            try {
                BufferedImage rendered = type == EntryType.BLOCK
                        ? ModelRenderer.renderBlock(jar, entries, modId, path, textures)
                        : ModelRenderer.renderItem(jar, entries, modId, path, textures);
                if (rendered != null) {
                    return ElementIcons.encode(rendered);
                }
            } catch (IOException | RuntimeException exception) {
                LOG.debug("The model of {} could not be rendered", path, exception);
            }
        }
        for (String texture : resolveTextures(jar, entries, type, modId, path)) {
            try {
                BufferedImage image = readTexture(jar, entries, texture, modId);
                if (image != null) {
                    return ElementIcons.encode(image);
                }
            } catch (IOException | RuntimeException exception) {
                LOG.debug("Texture {} of {} could not be turned into an icon", texture, modId, exception);
            }
        }
        return null;
    }

    /**
     * Reads one texture by its qualified id, taking the ones of the game from the installation instead of the jar.
     */
    private static BufferedImage readTexture(JarFile jar, Map<String, JarEntry> entries, String texture, String modId)
            throws IOException {
        int colon = texture.indexOf(':');
        String owner = colon < 0 ? modId : texture.substring(0, colon);
        String path = colon < 0 ? texture : texture.substring(colon + 1);
        if ("minecraft".equals(owner)) {
            return VanillaTextures.get(path);
        }
        JarEntry entry = entries.get("assets/" + owner + "/textures/" + path + ".png");
        if (entry == null) {
            return null;
        }
        return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(readEntry(jar, entry)));
    }

    /**
     * Follows blockstate -> model -> textures to find the texture files of one element, most specific first.
     *
     * <p>Files are not named after the element in most mods, so guessing {@code textures/block/<path>.png} misses more
     * often than it hits.
     */
    private static List<String> resolveTextures(JarFile jar, Map<String, JarEntry> entries, EntryType type,
                                                String modId, String path) {
        List<String> models = new ArrayList<>();
        if (type == EntryType.BLOCK) {
            String blockstate = readText(jar, entries.get("assets/" + modId + "/blockstates/" + path + ".json"));
            if (blockstate != null) {
                Matcher matcher = Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"").matcher(blockstate);
                while (matcher.find()) {
                    models.add(matcher.group(1).trim());
                }
            }
            models.add(modId + ":block/" + path);
        } else {
            models.add(modId + ":item/" + path);
        }

        List<String> textures = new ArrayList<>();
        List<String> visited = new ArrayList<>();
        for (int i = 0; i < models.size() && i < 12; i++) {
            String model = models.get(i);
            String key = stripNamespace(model, modId);
            if (!visited.add(key)) {
                continue;
            }
            String json = readText(jar, entries.get("assets/" + modId + "/models/" + key + ".json"));
            if (json == null) {
                continue;
            }
            Matcher parent = Pattern.compile("\"parent\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
            if (parent.find()) {
                String parentKey = stripNamespace(parent.group(1), modId);
                if (!parentKey.startsWith("item/generated") && !parentKey.startsWith("block/cube")
                        && !visited.contains(parentKey)) {
                    models.add(modId + ":" + parentKey);
                }
            }
            Matcher texturesInModel = Pattern.compile("\"([a-z0-9_.-]+)\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
            while (texturesInModel.find()) {
                String qualified = qualify(texturesInModel.group(2).trim(), modId);
                String texturePath = stripNamespace(qualified, modId);
                if (texturePath.startsWith("item/") || texturePath.startsWith("block/")) {
                    textures.add(qualified);
                }
            }
        }
        // A block item usually points at the block texture under textures/block, so fall back to it after the
        // item textures did not exist.
        if (type == EntryType.ITEM) {
            textures.add(modId + ":item/" + path);
            textures.add(modId + ":block/" + path);
        } else {
            textures.add(modId + ":block/" + path);
            textures.add(modId + ":block/" + path + "_top");
        }
        return textures;
    }

    /** Gives a texture reference without a namespace the namespace of the mod, as the game does. */
    private static String qualify(String value, String modId) {
        return value.indexOf(':') < 0 ? modId + ":" + value : value;
    }

    private static String stripNamespace(String value, String modId) {
        int colon = value.indexOf(':');
        if (colon < 0) {
            return value;
        }
        String namespace = value.substring(0, colon);
        return namespace.equals(modId) || namespace.equals("minecraft") ? value.substring(colon + 1) : value;
    }

    private static String readModId(JarFile jar, Map<String, JarEntry> entries) {
        for (String name : List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
            String text = readText(jar, entries.get(name));
            if (text != null) {
                Matcher matcher = TOML_MODID.matcher(text);
                if (matcher.find()) {
                    return unescape(matcher.group(1).trim());
                }
            }
        }
        String fabric = readText(jar, entries.get("fabric.mod.json"));
        if (fabric != null) {
            Matcher matcher = JSON_MODID.matcher(fabric);
            if (matcher.find()) {
                return unescape(matcher.group(1).trim());
            }
        }
        return null;
    }

    private static String readModName(JarFile jar, Map<String, JarEntry> entries) {
        for (String name : List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
            String text = readText(jar, entries.get(name));
            if (text != null) {
                Matcher matcher = TOML_DISPLAY.matcher(text);
                if (matcher.find()) {
                    return unescape(matcher.group(1).trim());
                }
            }
        }
        String fabric = readText(jar, entries.get("fabric.mod.json"));
        if (fabric != null) {
            Matcher matcher = JSON_NAME.matcher(fabric);
            if (matcher.find()) {
                return unescape(matcher.group(1).trim());
            }
        }
        return null;
    }

    private static Map<String, String> readLanguage(JarFile jar, Map<String, JarEntry> entries, String modId) {
        for (String name : List.of("assets/" + modId + "/lang/en_us.json", "assets/" + modId + "/lang/en_US.json")) {
            String text = readText(jar, entries.get(name));
            if (text == null) {
                continue;
            }
            Map<String, String> lang = new HashMap<>();
            Matcher matcher = JSON_PAIR.matcher(text);
            while (matcher.find()) {
                lang.put(matcher.group(1), unescape(matcher.group(2)));
            }
            return lang;
        }
        return Map.of();
    }

    /**
     * Guesses the namespace from the assets of the jar when the descriptor is missing or unreadable.
     */
    private static String fallbackNamespace(Map<String, JarEntry> entries, File jar) {
        for (String name : entries.keySet()) {
            Matcher matcher = BLOCKSTATE.matcher(name);
            if (matcher.matches()) {
                return matcher.group(1);
            }
            matcher = ITEM_TEXTURE.matcher(name);
            if (matcher.matches()) {
                return matcher.group(1);
            }
        }
        String fileName = jar.getName().toLowerCase(Locale.ROOT).replaceFirst("\\.jar$", "");
        int dash = fileName.indexOf('-');
        return dash > 0 ? fileName.substring(0, dash) : fileName;
    }

    /**
     * Resolves the escapes of TOML and JSON strings, including {@code \\uXXXX} code points.
     *
     * <p>Descriptors spell non Latin names with escapes, so a mod called {@code \u597D\u4E86} has to be decoded before
     * it reaches a label.
     */
    private static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder text = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current != '\\' || i + 1 >= value.length()) {
                text.append(current);
                continue;
            }
            char next = value.charAt(++i);
            switch (next) {
                case 'n' -> text.append('\n');
                case 't' -> text.append('\t');
                case 'r' -> text.append('\r');
                case 'b' -> text.append('\b');
                case 'f' -> text.append('\f');
                case '"' -> text.append('"');
                case '\'' -> text.append('\'');
                case '\\' -> text.append('\\');
                case '/' -> text.append('/');
                case 'u' -> {
                    if (i + 4 < value.length()) {
                        try {
                            text.append((char) Integer.parseInt(value.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException exception) {
                            text.append("\\u");
                        }
                    } else {
                        text.append("\\u");
                    }
                }
                default -> text.append(next);
            }
        }
        return text.toString();
    }

    private static String readText(JarFile jar, JarEntry entry) {
        if (entry == null || entry.getSize() > MAX_ENTRY_BYTES) {
            return null;
        }
        try {
            return new String(readEntry(jar, entry), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            LOG.debug("Could not read {}", entry.getName(), exception);
            return null;
        }
    }

    private static byte[] readEntry(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
                if (output.size() > MAX_ENTRY_BYTES) {
                    throw new IOException("Entry too large: " + entry.getName());
                }
            }
            return output.toByteArray();
        }
    }
}
