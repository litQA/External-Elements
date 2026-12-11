package net.litqa.externalelements;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Registry name override for one loader version, for example {@code neoforge-1.21.8}.
 *
 * @param key          loader and Minecraft version, mirroring the generator name of MCreator
 * @param registryName registry name that generator should resolve to
 * @param javaCode     java expression to use instead of the generated one, {@code null} to generate it
 */
public record VersionRow(String key, String registryName, String javaCode) {

    private static final Pattern KEY_PATTERN = Pattern.compile("[a-z0-9_]+-[0-9]+(?:\\.[0-9]+)*(?:\\.x)?");

    public VersionRow {
        key = normalizeKey(key);
        registryName = ExternalEntry.normalizeRegistryName(registryName);
        javaCode = javaCode == null || javaCode.isBlank() ? null : javaCode.trim();
    }

    public static String normalizeKey(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isValidKey(String candidate) {
        return candidate != null && KEY_PATTERN.matcher(candidate.trim().toLowerCase(Locale.ROOT)).matches();
    }

    /**
     * Loader part of the key, {@code neoforge} for {@code neoforge-1.21.8}.
     */
    public String loader() {
        int separator = key.indexOf('-');
        return separator < 0 ? key : key.substring(0, separator);
    }

    /**
     * Minecraft version part of the key, {@code 1.21.8} for {@code neoforge-1.21.8}.
     */
    public String minecraftVersion() {
        int separator = key.indexOf('-');
        return separator < 0 ? "" : key.substring(separator + 1);
    }

    public boolean usesDefaultJava() {
        return javaCode == null;
    }

    /**
     * Whether this row serves a generator of the given loader and Minecraft version.
     * <p>
     * MCreator names its generators {@code <loader>-<minecraft version>}, while some data pack generators use a
     * wildcard version such as {@code datapack-1.14.x}; a row keyed that way covers every patch release of it.
     */
    public boolean matches(String loader, String minecraftVersion) {
        if (loader == null || minecraftVersion == null || !loader().equalsIgnoreCase(loader.trim())) {
            return false;
        }
        String ownMinecraft = minecraftVersion();
        String otherMinecraft = minecraftVersion.trim();
        if (ownMinecraft.equalsIgnoreCase(otherMinecraft)) {
            return true;
        }
        if (!ownMinecraft.endsWith(".x")) {
            return false;
        }
        String minor = ownMinecraft.substring(0, ownMinecraft.length() - 2);
        if (!otherMinecraft.startsWith(minor + ".")) {
            return false;
        }
        return otherMinecraft.substring(minor.length() + 1).indexOf('.') < 0;
    }
}
