package net.litqa.externalelements;

import java.util.Locale;

/**
 * Java expressions that make a generated workspace reference an external element.
 * <p>
 * The way MCreator itself builds those expressions changes with the Minecraft version: the resource location
 * factory moved to a static {@code parse} method, the registry lookup moved from {@code ForgeRegistries} to
 * {@code BuiltInRegistries}, and the lookup method was renamed from {@code get} to {@code getValue}. The rules
 * below mirror what the generators of MCreator 2026.1 to 2026.3 emit, including the null check that makes a missing
 * element resolve to {@code AIR} instead of throwing while the game runs.
 */
public final class JavaForms {

    private JavaForms() {
    }

    /**
     * Block expression for the given registry name, {@code null} when the Minecraft version is not understood.
     */
    static String block(String registryName, int[] version, boolean forgeFamily) {
        String lookup = registryLookup("BLOCK", registryName, version, forgeFamily);
        if (lookup == null) {
            return null;
        }
        return orDefault(lookup, air(version, true));
    }

    /**
     * Item expression for the given registry name, {@code null} when the Minecraft version is not understood.
     */
    static String item(String registryName, int[] version, boolean forgeFamily) {
        String lookup = registryLookup("ITEM", registryName, version, forgeFamily);
        if (lookup == null) {
            return null;
        }
        return orDefault(lookup, air(version, false));
    }

    /**
     * Enchantment expression for the given registry name, {@code null} when it cannot be expressed as a value.
     */
    static String enchantment(String registryName, int[] version, boolean forgeFamily) {
        String identifier = identifier(registryName, version);
        if (identifier == null) {
            return null;
        }
        if (before(version, 1, 20, 4) && forgeFamily) {
            return "net.minecraftforge.registries.ForgeRegistries.ENCHANTMENTS.getValue(" + identifier + ")";
        }
        if (before(version, 1, 20, 4)) {
            return "net.minecraft.core.registries.BuiltInRegistries.ENCHANTMENT.get(" + identifier + ")";
        }
        // From 1.20.4 on MCreator hands enchantments out as holders, so a bare registry name cannot be expressed
        // without the registry being available at generation time.
        return null;
    }

    /**
     * Registry lookup of a block or item, {@code null} when the version is unknown.
     */
    private static String registryLookup(String registry, String registryName, int[] version, boolean forgeFamily) {
        String identifier = identifier(registryName, version);
        if (identifier == null) {
            return null;
        }
        String holder;
        String method;
        if (before(version, 1, 13, 0)) {
            holder = "net.minecraftforge.fml.common.registry.ForgeRegistries." + registry + "S";
            method = "getValue";
        } else if (before(version, 1, 20, 4) && forgeFamily) {
            holder = "net.minecraftforge.registries.ForgeRegistries." + registry + "S";
            method = "getValue";
        } else {
            holder = "net.minecraft.core.registries.BuiltInRegistries." + registry;
            method = before(version, 1, 21, 4) ? "get" : "getValue";
        }
        return holder + "." + method + "(" + identifier + ")";
    }

    /**
     * {@code <lookup> == null ? AIR : <lookup>}; the lookup runs twice so the expression stays a single statement.
     */
    private static String orDefault(String lookup, String fallback) {
        return "(" + lookup + " == null ? " + fallback + " : " + lookup + ")";
    }

    private static String air(int[] version, boolean block) {
        if (before(version, 1, 13, 0)) {
            return block ? "net.minecraft.init.Blocks.AIR" : "net.minecraft.init.Items.AIR";
        }
        if (before(version, 1, 16, 0)) {
            return block ? "net.minecraft.block.Blocks.AIR" : "net.minecraft.item.Items.AIR";
        }
        return block ? "net.minecraft.world.level.block.Blocks.AIR" : "net.minecraft.world.item.Items.AIR";
    }

    /**
     * Resource location literal, {@code null} when the version is not understood.
     */
    static String identifier(String registryName, int[] version) {
        if (version == null) {
            return null;
        }
        String literal = "\"" + registryName + "\"";
        if (before(version, 1, 16, 0)) {
            return "new net.minecraft.util.ResourceLocation(" + literal + ")";
        }
        if (before(version, 1, 21, 0)) {
            return "new net.minecraft.resources.ResourceLocation(" + literal + ")";
        }
        if (before(version, 1, 21, 11)) {
            return "net.minecraft.resources.ResourceLocation.parse(" + literal + ")";
        }
        return "net.minecraft.resources.Identifier.parse(" + literal + ")";
    }

    /**
     * Parses the Minecraft version MCreator reports, {@code null} when it is not numeric.
     */
    static int[] parseVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = raw.trim().toLowerCase(Locale.ROOT).split("\\.");
        int[] version = new int[3];
        for (int index = 0; index < version.length && index < parts.length; index++) {
            String digits = parts[index].replaceAll("[^0-9]", "");
            if (digits.isEmpty()) {
                return null;
            }
            try {
                version[index] = Integer.parseInt(digits);
            } catch (NumberFormatException exception) {
                return null;
            }
        }
        return version;
    }

    /**
     * Whether the version is lower than the given one.
     */
    private static boolean before(int[] version, int major, int minor, int patch) {
        if (version[0] != major) {
            return version[0] < major;
        }
        if (version[1] != minor) {
            return version[1] < minor;
        }
        return version[2] < patch;
    }

    /**
     * Human readable form of a parsed version, used in log messages.
     */
    static String describe(int[] version) {
        return version == null ? "unknown" : version[0] + "." + version[1] + "." + version[2];
    }
}
