package net.litqa.externalelements;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.mcreator.io.UserFolderManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Persistent storage of all external elements.
 * <p>
 * The library lives in the MCreator user folder so that every workspace of the installation sees the same
 * elements. Entries are identified by their {@code id}: saving an entry again replaces the stored one, while two
 * entries may well share a registry name.
 */
public final class Library {

    private static final Logger LOG = LogManager.getLogger("External Elements");
    private static final String FOLDER = ".litqa/external_elements";
    private static final String FILE_NAME = "library.json";
    private static final int FORMAT = 3;

    /**
     * Guard against a corrupted file that claims a gigantic image.
     */
    private static final int MAX_ICON_LENGTH = 1_000_000;

    private static volatile Library instance;

    private final File file;
    private final List<ExternalEntry> entries = new ArrayList<>();
    private final SecureRandom random = new SecureRandom();

    private Library(File file) {
        this.file = file;
        reload();
    }

    public static Library get() {
        Library local = instance;
        if (local == null) {
            synchronized (Library.class) {
                local = instance;
                if (local == null) {
                    File directory = UserFolderManager.getFileFromUserFolder(FOLDER);
                    if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
                        LOG.warn("Could not create the external element directory at {}", directory.getAbsolutePath());
                    }
                    local = new Library(new File(directory, FILE_NAME));
                    instance = local;
                }
            }
        }
        return local;
    }

    public synchronized List<ExternalEntry> all() {
        return List.copyOf(entries);
    }

    public synchronized List<ExternalEntry> entries(EntryType type) {
        List<ExternalEntry> result = new ArrayList<>();
        for (ExternalEntry entry : entries) {
            if (entry.type() == type) {
                result.add(entry);
            }
        }
        return result;
    }

    public synchronized ExternalEntry findById(String id) {
        for (ExternalEntry entry : entries) {
            if (entry.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * First element of the kind that already answers to the given registry name, as default or in one of its rows.
     */
    public synchronized ExternalEntry findByRegistryName(EntryType type, String registryName) {
        for (ExternalEntry entry : entries) {
            if (entry.type() == type && entry.usesRegistryName(registryName)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Element whose row for the given generator already points at the registry name.
     */
    public synchronized ExternalEntry findByResolvedName(EntryType type, String generatorName, String registryName) {
        for (ExternalEntry entry : entries) {
            if (entry.type() == type && entry.resolvedRegistryName(generatorName).equals(registryName)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Stores the entry, replacing the previous one with the same id.
     */
    public synchronized void upsert(ExternalEntry entry) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(entry.id())) {
                entries.set(i, entry);
                return;
            }
        }
        entries.add(entry);
    }

    public synchronized boolean removeById(String id) {
        return entries.removeIf(entry -> entry.id().equals(id));
    }

    public synchronized Set<String> displayNames(EntryType type, String exceptId) {
        Set<String> names = new LinkedHashSet<>();
        for (ExternalEntry entry : entries) {
            if (entry.type() == type && !entry.id().equals(exceptId)) {
                names.add(entry.displayName());
            }
        }
        return names;
    }

    /**
     * Fresh internal variable name, unique within the library.
     */
    public synchronized String newId() {
        Set<String> used = new HashSet<>();
        for (ExternalEntry entry : entries) {
            used.add(entry.id());
        }
        while (true) {
            byte[] bytes = new byte[4];
            random.nextBytes(bytes);
            StringBuilder builder = new StringBuilder(8);
            for (byte value : bytes) {
                builder.append(String.format(Locale.ROOT, "%02x", value));
            }
            String candidate = builder.toString();
            if (!used.contains(candidate)) {
                return candidate;
            }
        }
    }

    public File file() {
        return file;
    }

    /**
     * Loads the library from disk, ignoring entries that no longer validate.
     */
    public synchronized void reload() {
        entries.clear();
        if (!file.isFile()) {
            return;
        }
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            if (content.isBlank()) {
                return;
            }
            JsonElement parsed = JsonParser.parseString(content);
            if (!parsed.isJsonObject()) {
                LOG.warn("External element library is not a JSON object, starting empty");
                return;
            }
            JsonElement array = parsed.getAsJsonObject().get("entries");
            if (array == null || !array.isJsonArray()) {
                return;
            }
            Set<String> usedIds = new HashSet<>();
            for (JsonElement element : array.getAsJsonArray()) {
                ExternalEntry entry = readEntry(element, usedIds);
                if (entry != null) {
                    usedIds.add(entry.id());
                    upsert(entry);
                }
            }
            LOG.info("Loaded {} external element(s) from {}", entries.size(), file.getName());
        } catch (IOException | RuntimeException exception) {
            LOG.error("Failed to read the external element library", exception);
        }
    }

    /**
     * Writes the library to disk in a single atomic replacement.
     */
    public synchronized void save() throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        JsonArray array = new JsonArray();
        for (ExternalEntry entry : entries) {
            JsonObject object = new JsonObject();
            object.addProperty("id", entry.id());
            object.addProperty("type", entry.type().key());
            object.addProperty("registryName", entry.registryName());
            object.addProperty("displayName", entry.displayName());
            if (entry.hasCustomIcon()) {
                object.addProperty("icon", entry.icon());
            }
            if (entry.englishName() != null) {
                object.addProperty("englishName", entry.englishName());
            }
            if (!entry.versions().isEmpty()) {
                JsonArray versions = new JsonArray();
                for (VersionRow row : entry.versions()) {
                    JsonObject version = new JsonObject();
                    version.addProperty("key", row.key());
                    version.addProperty("registryName", row.registryName());
                    if (!row.usesDefaultJava()) {
                        version.addProperty("java", row.javaCode());
                    }
                    versions.add(version);
                }
                object.add("versions", versions);
            }
            array.add(object);
        }
        root.add("entries", array);

        Path target = file.toPath();
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temporary = target.resolveSibling(FILE_NAME + ".tmp");
        Files.writeString(temporary, root.toString(), StandardCharsets.UTF_8);
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicMoveFailure) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
        LOG.info("Saved {} external element(s) to {}", entries.size(), file.getName());
    }

    private ExternalEntry readEntry(JsonElement element, Set<String> usedIds) {
        if (!element.isJsonObject()) {
            return null;
        }
        JsonObject object = element.getAsJsonObject();
        try {
            EntryType type = EntryType.byKey(asString(object, "type"));
            String registryName = ExternalEntry.normalizeRegistryName(asString(object, "registryName"));
            if (type == null || !ExternalEntry.isValidRegistryName(registryName)) {
                LOG.warn("Skipping invalid external element entry: {}", object);
                return null;
            }
            String displayName = asString(object, "displayName");
            if (displayName == null || displayName.isBlank()) {
                displayName = registryName;
            }
            // Format 1 stored the key of a bundled icon here; those entries now use the default of their kind
            String icon = asString(object, "icon");
            if (icon != null && icon.length() > MAX_ICON_LENGTH) {
                LOG.warn("Dropping an oversized icon of {}", registryName);
                icon = null;
            }
            String id = asString(object, "id");
            if (!ExternalEntry.isValidId(id) || usedIds.contains(id)) {
                // Libraries written before format 3 have no id: derive it so references of older workspaces keep
                // pointing at the same element after the migration
                id = migratedId(type, registryName, usedIds);
            }
            return new ExternalEntry(id, type, registryName, displayName.trim(), icon,
                    asString(object, "englishName"), readVersions(object));
        } catch (RuntimeException exception) {
            LOG.warn("Skipping unreadable external element entry", exception);
            return null;
        }
    }

    private List<VersionRow> readVersions(JsonObject object) {
        JsonElement element = object.get("versions");
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<VersionRow> rows = new ArrayList<>();
        for (JsonElement version : element.getAsJsonArray()) {
            if (!version.isJsonObject()) {
                continue;
            }
            JsonObject row = version.getAsJsonObject();
            String key = VersionRow.normalizeKey(asString(row, "key"));
            String registryName = ExternalEntry.normalizeRegistryName(asString(row, "registryName"));
            if (!VersionRow.isValidKey(key) || !ExternalEntry.isValidRegistryName(registryName)) {
                LOG.warn("Skipping invalid version row {} of {}", key, row);
                continue;
            }
            rows.add(new VersionRow(key, registryName, asString(row, "java")));
        }
        return rows;
    }

    /**
     * Deterministic id for entries saved before the library knew about ids: the old internal name was
     * {@code LITQA:<kind>:<namespace>:<path>}, so hashing it keeps every existing workspace reference valid.
     */
    static String migratedId(EntryType type, String registryName, Set<String> usedIds) {
        String seed = type.namePrefix() + registryName;
        String digest = sha1(seed);
        String candidate = digest.substring(0, 8);
        int length = 8;
        while (usedIds.contains(candidate) && length < digest.length()) {
            length = Math.min(digest.length(), length + 1);
            candidate = digest.substring(0, length);
        }
        int suffix = 1;
        String unique = candidate;
        while (usedIds.contains(unique)) {
            unique = candidate + suffix++;
        }
        return unique;
    }

    private static String sha1(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(40);
            for (byte current : hash) {
                builder.append(String.format(Locale.ROOT, "%02x", current));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-1 is not available", exception);
        }
    }

    private static String asString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }
}
