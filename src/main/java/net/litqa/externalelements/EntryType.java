package net.litqa.externalelements;

import java.util.Locale;

/**
 * Supported element kinds of the external element library.
 * <p>
 * Every kind carries the data list it is injected into, the mapping source whose table is extended, and the
 * translation keys used by the management window.
 */
public enum EntryType {
    BLOCK("block", "blocksitems", "block", "litqa_ext_block",
            "plugin.external_elements.menu.blocks", "plugin.external_elements.dialog.blocks"),
    ITEM("item", "blocksitems", "item", "litqa_ext_item",
            "plugin.external_elements.menu.items", "plugin.external_elements.dialog.items"),
    ENCHANTMENT("enchantment", "enchantments", null, "litqa_ext_enchantment",
            "plugin.external_elements.menu.enchantments", "plugin.external_elements.dialog.enchantments"),
    BIOME("biome", "biomes", null, "litqa_ext_biome",
            "plugin.external_elements.menu.biomes", "plugin.external_elements.dialog.biomes");

    private final String key;
    private final String dataListKey;
    private final String dataListType;
    private final String defaultIconKey;
    private final String menuTranslationKey;
    private final String titleTranslationKey;

    EntryType(String key, String dataListKey, String dataListType, String defaultIconKey, String menuTranslationKey,
              String titleTranslationKey) {
        this.key = key;
        this.dataListKey = dataListKey;
        this.dataListType = dataListType;
        this.defaultIconKey = defaultIconKey;
        this.menuTranslationKey = menuTranslationKey;
        this.titleTranslationKey = titleTranslationKey;
    }

    public String key() {
        return key;
    }

    public String dataListKey() {
        return dataListKey;
    }

    /**
     * Type stored on the data list entry, or {@code null} when the entry keeps the default of the data list.
     */
    public String dataListType() {
        return dataListType;
    }

    public String defaultIconKey() {
        return defaultIconKey;
    }

    public String menuTranslationKey() {
        return menuTranslationKey;
    }

    public String titleTranslationKey() {
        return titleTranslationKey;
    }

    /**
     * Name prefix shared by every entry this plugin injects into a given data list.
     */
    public String namePrefix() {
        return "LITQA:" + key + ":";
    }

    /**
     * Whether data list values of this kind are required to be {@code MCItem} instances by MCreator.
     */
    public boolean usesMCItem() {
        return this == BLOCK || this == ITEM;
    }

    public static EntryType byKey(String key) {
        if (key == null) {
            return null;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        for (EntryType type : values()) {
            if (type.key.equals(normalized)) {
                return type;
            }
        }
        return null;
    }
}
