package net.litqa.externalelements;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * One element referenced from outside the workspace.
 * <p>
 * The identity of an entry is its {@code id}, a random string that never changes; the registry name is only the
 * value an entry takes in one particular loader version. Renaming the registry name therefore never breaks the
 * references of a workspace.
 *
 * @param id           internal variable name, unique within the library
 * @param type         element kind
 * @param registryName default registry name, {@code namespace:path}, used by versions without an own row
 * @param displayName  name shown in MCreator selectors
 * @param icon         base64 encoded 32x32 PNG chosen by the user, {@code null} to use the default of the kind
 * @param englishName  English name of the mod element, only used to recognise repeated imports
 * @param versions     per loader version overrides, empty for elements that keep one name everywhere
 */
public record ExternalEntry(String id, EntryType type, String registryName, String displayName, String icon,
                            String englishName, List<VersionRow> versions) {

    private static final Pattern REGISTRY_NAME = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern ID = Pattern.compile("[a-z0-9]{4,32}");

    /**
     * Generators that share their data with a data pack keep the same values, in this order of preference.
     */
    private static final List<String> DATAPACK_FALLBACK_LOADERS = List.of("neoforge", "forge", "fabric");

    private static final int MAX_VERSIONS = 64;

    public ExternalEntry {
        if (!isValidId(id)) {
            throw new IllegalArgumentException("invalid element id: " + id);
        }
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        if (!isValidRegistryName(registryName)) {
            throw new IllegalArgumentException("invalid registry name: " + registryName);
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("display name must not be blank");
        }
        if (icon != null) {
            icon = icon.replaceAll("\\s", "");
            if (icon.isEmpty()) {
                icon = null;
            }
        }
        englishName = englishName == null || englishName.isBlank() ? null : englishName.trim();
        versions = sanitize(versions);
    }

    /**
     * Drops unusable rows and keeps the last row of a duplicated generator key.
     */
    private static List<VersionRow> sanitize(List<VersionRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        Map<String, VersionRow> byKey = new LinkedHashMap<>();
        for (VersionRow row : rows) {
            if (row == null || !VersionRow.isValidKey(row.key()) || !isValidRegistryName(row.registryName())) {
                continue;
            }
            byKey.remove(row.key());
            byKey.put(row.key(), row);
            if (byKey.size() >= MAX_VERSIONS) {
                break;
            }
        }
        return List.copyOf(new ArrayList<>(byKey.values()));
    }

    public static boolean isValidId(String candidate) {
        return candidate != null && ID.matcher(candidate).matches();
    }

    public static boolean isValidRegistryName(String candidate) {
        return candidate != null && REGISTRY_NAME.matcher(candidate.trim()).matches();
    }

    /**
     * Name this element advertises to the MCreator data lists and mapping tables.
     */
    public String name() {
        return type.namePrefix() + id;
    }

    /**
     * Whether the element carries its own icon instead of the default of its kind.
     */
    public boolean hasCustomIcon() {
        return icon != null && !icon.isBlank();
    }

    /**
     * Texture key advertised to the MCreator data list, used by the selectors to look the icon up.
     */
    public String textureKey() {
        return ElementIcons.textureKey(type, icon);
    }

    /**
     * Row that covers the given generator exactly, or {@code null} when the generator uses the default name.
     */
    public VersionRow versionFor(String generatorName) {
        if (generatorName == null) {
            return null;
        }
        String normalized = VersionRow.normalizeKey(generatorName);
        for (VersionRow row : versions) {
            if (row.key().equals(normalized)) {
                return row;
            }
        }
        return null;
    }

    /**
     * Row that covers the given generator, matching the loader and Minecraft version when the generator name of
     * MCreator does not line up with the key the user typed.
     */
    public VersionRow versionFor(String generatorName, String loader, String minecraftVersion) {
        VersionRow exact = versionFor(generatorName);
        if (exact != null) {
            return exact;
        }
        return rowMatching(loader, minecraftVersion);
    }

    private VersionRow rowMatching(String loader, String minecraftVersion) {
        if (loader == null || minecraftVersion == null) {
            return null;
        }
        for (VersionRow row : versions) {
            if (row.matches(loader, minecraftVersion)) {
                return row;
            }
        }
        return null;
    }

    /**
     * Row that should serve the given generator. Data pack generators describe the same data as the mod loaders, so
     * they borrow the row of their Minecraft version instead of falling back to the default name.
     */
    public VersionRow resolve(String generatorName) {
        if (generatorName == null) {
            return null;
        }
        int separator = generatorName.indexOf('-');
        String loader = separator < 0 ? generatorName : generatorName.substring(0, separator);
        String minecraftVersion = separator < 0 ? "" : generatorName.substring(separator + 1);
        return resolve(generatorName, loader, minecraftVersion);
    }

    /**
     * Row that should serve a generator, identified by its name and by the loader and Minecraft version MCreator
     * reports for it.
     */
    public VersionRow resolve(String generatorName, String loader, String minecraftVersion) {
        VersionRow own = versionFor(generatorName, loader, minecraftVersion);
        if (own != null) {
            return own;
        }
        if (loader == null || !"datapack".equalsIgnoreCase(loader.trim())) {
            return null;
        }
        for (String fallback : DATAPACK_FALLBACK_LOADERS) {
            VersionRow candidate = rowMatching(fallback, minecraftVersion);
            if (candidate != null) {
                return candidate;
            }
        }
        return minecraftVersion == null || minecraftVersion.isBlank() ? null : rowMatchingAnyLoader(minecraftVersion);
    }

    private VersionRow rowMatchingAnyLoader(String minecraftVersion) {
        String target = minecraftVersion.trim();
        for (VersionRow row : versions) {
            String rowVersion = row.minecraftVersion();
            if (rowVersion.equalsIgnoreCase(target)) {
                return row;
            }
            if (rowVersion.endsWith(".x")) {
                String minor = rowVersion.substring(0, rowVersion.length() - 2);
                if (target.startsWith(minor + ".") && target.substring(minor.length() + 1).indexOf('.') < 0) {
                    return row;
                }
            }
        }
        return null;
    }

    /**
     * Registry name this element resolves to for the given generator.
     */
    public String resolvedRegistryName(String generatorName) {
        VersionRow row = resolve(generatorName);
        return row == null ? registryName : row.registryName();
    }

    /**
     * Registry name this element resolves to for a generator described by its name, loader and Minecraft version.
     */
    public String resolvedRegistryName(String generatorName, String loader, String minecraftVersion) {
        VersionRow row = resolve(generatorName, loader, minecraftVersion);
        return row == null ? registryName : row.registryName();
    }

    /**
     * Java expression of this element for the given generator, or {@code null} when it has to be generated.
     */
    public String resolvedJavaCode(String generatorName) {
        VersionRow row = resolve(generatorName);
        return row == null ? null : row.javaCode();
    }

    /**
     * Java expression of this element for a generator described by its name, loader and Minecraft version.
     */
    public String resolvedJavaCode(String generatorName, String loader, String minecraftVersion) {
        VersionRow row = resolve(generatorName, loader, minecraftVersion);
        return row == null ? null : row.javaCode();
    }

    /**
     * Whether the given registry name is already taken by this element, either as default or in one of its rows.
     */
    public boolean usesRegistryName(String candidate) {
        String normalized = normalizeRegistryName(candidate);
        if (registryName.equals(normalized)) {
            return true;
        }
        for (VersionRow row : versions) {
            if (row.registryName().equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasVersionKey(String key) {
        return versionFor(VersionRow.normalizeKey(key)) != null;
    }

    public String namespace() {
        return namespaceOf(registryName);
    }

    public String path() {
        return pathOf(registryName);
    }

    public static String namespaceOf(String registryName) {
        int separator = registryName.indexOf(':');
        return separator < 0 ? registryName : registryName.substring(0, separator);
    }

    public static String pathOf(String registryName) {
        int separator = registryName.indexOf(':');
        return separator < 0 ? registryName : registryName.substring(separator + 1);
    }

    /**
     * Normalizes user input: surrounding whitespace is dropped and the registry name is lower cased.
     */
    public static String normalizeRegistryName(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
